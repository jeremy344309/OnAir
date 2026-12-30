package com.israeliradio.app.tv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.israeliradio.app.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** How one guide is doing, for Settings. */
data class GuideStatus(val key: String, val host: String, val updatedAt: Long, val until: Long, val channels: Int, val programs: Int, val problem: String?)

/**
 * The TV guide: downloads the guides your channel list names, keeps only your channels'
 * programmes in a small database, and answers "what's on" from there.
 */
@kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TvGuide(private val context: Context, private val repo: TvRepository, private val http: OkHttpClient, private val scope: CoroutineScope) {
    private val db = Db(context)
    private val one = Mutex()
    private var job: Job? = null
    private val _version = MutableStateFlow(0)
    /** Goes up whenever programmes changed. */
    val version: StateFlow<Int> = _version.asStateFlow()
    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    private val _waiting = MutableStateFlow(false)
    /** A guide has never been downloaded and waits: this is mobile data, and updating there is off. */
    val waiting: StateFlow<Boolean> = _waiting.asStateFlow()

    private class Db(c: Context) : SQLiteOpenHelper(c, File(c.noBackupFilesDir, "tv_guide.db").path, null, 2) {
        override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE program(g TEXT NOT NULL, gen INTEGER NOT NULL, ch TEXT NOT NULL, s INTEGER NOT NULL, e INTEGER NOT NULL, t TEXT NOT NULL, d TEXT, k TEXT)")
            db.execSQL("CREATE INDEX program_time ON program(g, ch, s)")
            db.execSQL("CREATE TABLE link(c TEXT NOT NULL, g TEXT NOT NULL, gid TEXT NOT NULL, rank INTEGER NOT NULL, PRIMARY KEY(c, g))")
            db.execSQL("CREATE TABLE guide(g TEXT PRIMARY KEY, host TEXT, at INTEGER, until INTEGER, gen INTEGER, chans INTEGER, n INTEGER, shift INTEGER, problem TEXT)")
            db.execSQL("CREATE TABLE names(g TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL)")
            db.execSQL("CREATE INDEX names_g ON names(g)")
        }
        // ("?": a programme from before 2.9, nobody has looked yet what sport it is about: [TvGuide.readSports].)
        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
            if (from == 1) { db.execSQL("ALTER TABLE program ADD COLUMN k TEXT"); db.execSQL("UPDATE program SET k = '?'"); return }
            for (t in listOf("program", "link", "guide", "names")) db.execSQL("DROP TABLE IF EXISTS $t")
            onCreate(db)
        }
    }

    /** Keeps the guide fresh while the app runs. */
    fun start() {
        if (job?.isActive == true) return
        repo.onChannelsChanged = { refreshNow(force = true, byHand = false) }
        job = scope.launch {
            repo.awaitLoaded()
            delay(4_000)
            runCatching { readSports() }
            while (isActive) { runCatching { refresh(false) }; delay(30 * 60_000L) }
        }
    }

    // (A moment later: the channels of a list just added are being put together.)
    fun refreshNow(force: Boolean = true, byHand: Boolean = true) { scope.launch { delay(400); runCatching { refresh(force, byHand) } } }
    /** Asked for while a download was running: once more afterwards ([againByHand]: you asked for it yourself). */
    @Volatile private var again = false
    @Volatile private var againByHand = false

    private fun links(): List<String> = repo.lists.value.flatMap { it.guides + it.kept }.distinct()

    /** Downloads what is due: every 12 hours, or sooner when a guide is running out. */
    suspend fun refresh(force: Boolean, byHand: Boolean = false, only: Set<String>? = null) = withContext(Dispatchers.IO) {
        if (!one.tryLock()) { if (force) { againByHand = againByHand || byHand; again = true }; return@withContext }
        try {
            repo.awaitLoaded()
            val links = links()
            val keys = links.map(::keyOf).toSet()
            forgetOthers(keys)
            if (links.isEmpty()) { _waiting.value = false; return@withContext }
            var waits = false
            val now = System.currentTimeMillis()
            val status = status().associateBy { it.key }
            for (link in links) {
                if (only != null && keyOf(link) !in only) continue
                val s = status[keyOf(link)]
                val age = now - (s?.updatedAt ?: 0)
                val due = force || s == null || age > 12 * 3600_000L || (s.until - now < 24 * 3600_000L && age > 3 * 3600_000L) || (s.problem != null && age > 3600_000L)
                if (!due) continue
                if (!mayDownload(byHand)) { if ((s?.programs ?: 0) == 0 && connected()) waits = true; continue }
                _updating.value = true
                val problem = try { load(link, s); null } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { reason(e) }
                if (problem != null) {
                    Diag.log("tv", "guide from ${hostOf(link)} not updated: $problem")
                    noteProblem(link, problem)
                }
                _version.value++
            }
            if (only == null) _waiting.value = waits
        } finally { _updating.value = false; one.unlock(); if (again) { val hand = againByHand; again = false; againByHand = false; refreshNow(true, hand) } }
    }

    private fun reason(e: Throwable): String = when (e) {
        is GuideKept -> e.message ?: "kept"
        is org.xml.sax.SAXException -> "unreadable"
        is XmltvReader.TooBig -> "too big"
        is java.io.IOException -> e.message?.takeIf { it.startsWith("HTTP ") } ?: "not reached"
        else -> e.javaClass.simpleName
    }

    private fun connected() = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    /** On mobile data only when allowed in Settings, or when you ask for it yourself. */
    private fun mayDownload(byHand: Boolean): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return byHand || repo.prefs.value.guideOnMobile || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private class GuideKept(why: String) : Exception(why)

    private suspend fun load(link: String, old: GuideStatus?) {
        val key = keyOf(link); val now = System.currentTimeMillis()
        val shift = repo.prefs.value.guideShift[key] ?: 0
        val gen = now
        // Every entry of every list is matched by itself: a channel that is in two lists may be known to the guide by either.
        val channels = repo.stored(); val joined = repo.joined.value
        val picks = channels.mapNotNull { c -> repo.memory(c.id).guideId?.let { c.id to it } }.toMap()
        val matches = HashMap<String, Pair<String, Int>>() // channel → (guide's id, how sure)
        val sporty = HashSet<String>() // (The guide's ids of channels about sports: only there a description is looked through as well.)
        val d = db.writableDatabase
        val job = kotlin.coroutines.coroutineContext[Job]
        val call = http.newCall(Request.Builder().url(link).build())
        val names = try {
            call.execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                val batch = ArrayList<TvProgram>(400)
                fun flush() {
                    if (batch.isEmpty()) return
                    d.beginTransactionNonExclusive()
                    try {
                        val st = d.compileStatement("INSERT INTO program(g, gen, ch, s, e, t, d, k) VALUES(?, ?, ?, ?, ?, ?, ?, ?)")
                        for (p in batch) {
                            st.bindString(1, key); st.bindLong(2, gen); st.bindString(3, p.channel); st.bindLong(4, p.start); st.bindLong(5, p.end); st.bindString(6, p.title)
                            if (p.text != null) st.bindString(7, p.text) else st.bindNull(7)
                            val k = Sports.read(p.title, p.text?.takeIf { p.channel in sporty }, p.tags); if (k != null) st.bindString(8, k) else st.bindNull(8)
                            st.executeInsert()
                        }
                        d.setTransactionSuccessful()
                    } finally { d.endTransaction() }
                    batch.clear()
                }
                XmltvReader.read(
                    r.body?.byteStream() ?: throw java.io.IOException("empty"), now - 6 * 3600_000L, now + 9 * 24 * 3600_000L, shift * 3600_000L,
                    stop = { job?.isActive == false },
                    wanted = { guide ->
                        val byName = M3uReader.guideNames(guide); val byId = M3uReader.guideIds(guide)
                        for (c in channels) {
                            val picked = picks[c.id]?.takeIf { it.isEmpty() || it in guide }
                            val gid = M3uReader.matchGuide(c, picked, guide, byName, byId) ?: continue
                            if (c.category == TvBrowse.SPORTS) sporty += gid
                            matches[c.id] = gid to when { picked != null -> 0; gid.equals(c.guideId, true) -> 1; else -> 2 }
                        }
                        matches.values.map { it.first }.toSet()
                    },
                ) { p -> batch += p; if (batch.size >= 400) flush() }.also { flush() }
            }
        } catch (e: Throwable) {
            d.delete("program", "g = ? AND gen = ?", arrayOf(key, gen.toString()))
            throw e
        }
        // Programmes without an end last until the next one begins.
        d.execSQL("UPDATE program SET e = COALESCE((SELECT MIN(n.s) FROM program n WHERE n.g = program.g AND n.gen = program.gen AND n.ch = program.ch AND n.s > program.s), s + 3600000) WHERE g = ? AND gen = ? AND e = 0", arrayOf<Any>(key, gen))
        fun count(sql: String, vararg a: String) = d.rawQuery(sql, a).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        val fresh = count("SELECT COUNT(*) FROM program WHERE g = ? AND gen = ? AND e > ?", key, gen.toString(), now.toString())
        // What the old copy still had to say about the same channels.
        val had = if (old == null) 0 else count("SELECT COUNT(*) FROM program WHERE g = ? AND gen <> ? AND e > ? AND ch IN (SELECT DISTINCT ch FROM program WHERE g = ? AND gen = ?)", key, gen.toString(), now.toString(), key, gen.toString())
        val hadAny = if (old == null) 0 else count("SELECT COUNT(*) FROM program WHERE g = ? AND gen <> ? AND e > ?", key, gen.toString(), now.toString())
        // Channels of yours this guide used to know (not those you gave another schedule by hand).
        val mine = channels.map { it.id }.toSet()
        val knew = if (old == null) 0 else d.rawQuery("SELECT c FROM link WHERE g = ?", arrayOf(key)).use { c -> var k = 0; while (c.moveToNext()) c.getString(0).let { if (it in mine && it !in picks) k++ }; k }
        val lostMany = hadAny > 0 && knew >= 4 && matches.keys.count { it !in picks } * 2 < knew
        if (lostMany || ((fresh == 0L && hadAny > 0) || (had > 50 && fresh * 10 < had * 4))) {
            d.delete("program", "g = ? AND gen = ?", arrayOf(key, gen.toString()))
            throw GuideKept("came back nearly empty, kept the last one")
        }
        d.beginTransactionNonExclusive()
        try {
            d.delete("program", "g = ? AND gen <> ?", arrayOf(key, gen.toString()))
            d.delete("link", "g = ?", arrayOf(key))
            d.delete("names", "g = ?", arrayOf(key))
            for ((c, m) in matches) d.insertWithOnConflict("link", null, ContentValues().apply { put("c", c); put("g", key); put("gid", m.first); put("rank", m.second) }, SQLiteDatabase.CONFLICT_REPLACE)
            val st = d.compileStatement("INSERT INTO names(g, id, name) VALUES(?, ?, ?)")
            for ((id, n) in names) { st.bindString(1, key); st.bindString(2, id); st.bindString(3, n.distinct().joinToString(" | ").ifEmpty { id }); st.executeInsert() }
            val until = count("SELECT MAX(e) FROM program WHERE g = ? AND gen = ?", key, gen.toString())
            d.insertWithOnConflict("guide", null, ContentValues().apply {
                put("g", key); put("host", hostOf(link)); put("at", now); put("until", until); put("gen", gen); put("chans", matches.keys.distinctBy(joined::shown).size); put("n", fresh); put("shift", shift); putNull("problem")
            }, SQLiteDatabase.CONFLICT_REPLACE)
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        Diag.log("tv", "guide from ${hostOf(link)}: ${names.size} channels, ${matches.keys.distinctBy(joined::shown).size} of yours, $fresh programmes, took ${(System.currentTimeMillis() - now) / 1000} s")
    }

    private fun noteProblem(link: String, why: String) {
        val d = db.writableDatabase
        d.execSQL("INSERT OR IGNORE INTO guide(g, host, at, until, gen, chans, n, shift) VALUES(?, ?, 0, 0, 0, 0, 0, 0)", arrayOf(keyOf(link), hostOf(link)))
        d.update("guide", ContentValues().apply { put("problem", why); put("at", System.currentTimeMillis()) }, "g = ?", arrayOf(keyOf(link)))
    }

    private fun forgetOthers(keep: Set<String>) {
        val d = db.writableDatabase
        for (s in status()) if (s.key !in keep) for (t in listOf("program", "link", "names", "guide")) d.delete(t, "g = ?", arrayOf(s.key))
    }

    fun status(): List<GuideStatus> = db.readableDatabase.rawQuery("SELECT g, host, at, until, chans, n, problem FROM guide", null).use { c ->
        buildList { while (c.moveToNext()) add(GuideStatus(c.getString(0), c.getString(1) ?: "", c.getLong(2), c.getLong(3), c.getInt(4), c.getInt(5), c.getString(6))) }
    }

    // ---------------------------------------------------------------- questions

    /**
     * Programmes between two times, for these channels (channel id → its programmes, in order).
     * Which guide speaks for a channel is decided in one place ([chooseGuide]): the one that has
     * something on now (or at the beginning of the time asked about) comes before a surer one that hasn't.
     */
    suspend fun programs(from: Long, to: Long, ids: Collection<String>? = null, /** false: without the descriptions, which nobody reads in a list */ texts: Boolean = true): Map<String, List<TvProgram>> = withContext(Dispatchers.IO) {
        val at = System.currentTimeMillis().coerceIn(from, maxOf(from, to - 1))
        if (ids != null && ids.isEmpty()) return@withContext emptyMap()
        val joined = repo.joined.value
        // (Few channels are asked for by name; for many, everything is read and the rest left out: a query takes only so many names.)
        // The guide knows a channel by each of its entries in your lists; the answer goes by the one that is shown.
        val every = ids?.flatMap(joined::copies)
        val few = every?.takeIf { it.size <= 400 }; val many = if (ids != null && few == null) every!!.toHashSet() else null
        val filter = few?.let { l -> " AND l.c IN (" + l.joinToString(",") { "?" } + ")" }.orEmpty()
        val rows = HashMap<String, ArrayList<GuideRows>>()
        db.readableDatabase.rawQuery(
            "SELECT l.c, l.g, l.rank, p.s, p.e, p.t, ${if (texts) "p.d" else "NULL"} FROM link l JOIN program p ON p.g = l.g AND p.ch = l.gid JOIN guide u ON u.g = p.g AND u.gen = p.gen WHERE p.e > ? AND p.s < ?$filter ORDER BY l.c, l.rank, l.g, p.s",
            arrayOf(minOf(from, at).toString(), to.toString()) + few.orEmpty(),
        ).use { c ->
            var id = ""; var g = ""; var list = ArrayList<TvProgram>()
            while (c.moveToNext()) {
                val i = c.getString(0); val k = c.getString(1)
                if (many != null && i !in many) continue
                if (i != id || k != g) { id = i; g = k; list = ArrayList(); rows.getOrPut(joined.shown(i)) { ArrayList(1) } += GuideRows(k, c.getInt(2), list) }
                val s = c.getLong(3); val last = list.lastOrNull()
                if (last != null && s < last.end) { if (s <= last.start) continue; list[list.lastIndex] = last.copy(end = s) }
                list += TvProgram(joined.shown(i), s, c.getLong(4), c.getString(5), c.getString(6))
            }
        }
        rows.mapNotNull { (id, l) -> chooseGuide(l, at)?.let { id to it.programs } }.toMap()
    }

    /** Looks once through the programmes that were here before the guide kept their sport. */
    private suspend fun readSports() = withContext(Dispatchers.IO) {
        val d = db.writableDatabase; val found = ArrayList<Pair<Long, String>>(); var any = false
        val sporty = repo.stored().filterTo(HashSet()) { it.category == TvBrowse.SPORTS }.mapTo(HashSet()) { it.id }
        val about = d.rawQuery("SELECT c, g, gid FROM link", null).use { c -> buildSet { while (c.moveToNext()) if (c.getString(0) in sporty) add(c.getString(1) to c.getString(2)) } }
        d.rawQuery("SELECT rowid, t, d, g, ch FROM program WHERE k = '?'", null).use { c -> while (c.moveToNext()) { any = true; Sports.read(c.getString(1), c.getString(2)?.takeIf { (c.getString(3) to c.getString(4)) in about })?.let { found += c.getLong(0) to it } } }
        if (!any) return@withContext
        for (part in found.chunked(400)) {
            d.beginTransactionNonExclusive()
            try { val st = d.compileStatement("UPDATE program SET k = ? WHERE rowid = ?"); for ((id, k) in part) { st.bindString(1, k); st.bindLong(2, id); st.executeUpdateDelete() }; d.setTransactionSuccessful() } finally { d.endTransaction() }
        }
        d.execSQL("UPDATE program SET k = NULL WHERE k = '?'"); _version.value++
    }

    /** The programmes about sports in the next day, by channel. */
    suspend fun sportShows(now: Long): SportShows = withContext(Dispatchers.IO) {
        val until = now + SportShows.HOURS * 3600_000L; val joined = repo.joined.value; val byId = repo.channels.value.associateBy { it.id }
        byId.values.forEach { Sports.ofChannel(it) } // (Once for each name; every page finds them ready.)
        val kept = HashMap<String, HashMap<Pair<Long, String>, String>>()
        db.readableDatabase.rawQuery("SELECT l.c, p.s, p.t, p.k FROM program p JOIN guide u ON u.g = p.g AND u.gen = p.gen JOIN link l ON l.g = p.g AND l.gid = p.ch WHERE p.k IS NOT NULL AND p.e > ? AND p.s < ?", arrayOf(now.toString(), until.toString()))
            .use { c -> while (c.moveToNext()) { val id = joined.shown(c.getString(0)); if (id in byId) kept.getOrPut(id) { HashMap() }[c.getLong(1) to c.getString(2)] = c.getString(3) } }
        // (The same guide speaks here as on every other page.)
        val shows = programs(now, until, kept.keys, texts = false).mapNotNull { (id, l) ->
            val ch = byId[id] ?: return@mapNotNull null
            l.mapNotNull { p -> kept.getValue(id)[p.start to p.title]?.let { k -> Sports.of(k, ch) }?.takeIf { it.isNotEmpty() }?.let { SportShow(it, p) } }.takeIf { it.isNotEmpty() }?.let { id to it }
        }.toMap()
        SportShows(now, shows)
    }

    /** [sportShows], kept fresh while a page shows it. */
    val sports: StateFlow<SportShows> = combine(version, repo.channels) { _, _ -> }.transformLatest { while (true) { runCatching { sportShows(System.currentTimeMillis()) }.onSuccess { emit(it) }; delay(120_000) } }
        .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.WhileSubscribed(5_000), SportShows.NONE)

    /** What is on now and what comes next on every channel. */
    suspend fun nowNext(now: Long): Map<String, Pair<TvProgram?, TvProgram?>> = programs(now, now + 8 * 3600_000L, texts = false).mapValues { (_, l) ->
        val on = l.firstOrNull { it.on(now) }
        on to l.firstOrNull { it.start > now }
    }

    /** [nowNext], kept fresh once for every page that shows it, and only while one does. */
    val current: StateFlow<Map<String, Pair<TvProgram?, TvProgram?>>> = combine(version, repo.joined) { _, _ -> }.transformLatest { while (true) { runCatching { nowNext(System.currentTimeMillis()) }.onSuccess { emit(it) }; delay(30_000) } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Channels that any guide has programmes for in the next day. */
    val covered: StateFlow<Set<String>> = combine(version, repo.joined) { _, j -> j }.mapLatest { joined -> withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        runCatching {
            db.readableDatabase.rawQuery("SELECT DISTINCT l.c FROM link l JOIN program p ON p.g = l.g AND p.ch = l.gid JOIN guide u ON u.g = p.g AND u.gen = p.gen WHERE p.e > ? AND p.s < ?", arrayOf(now.toString(), (now + 24 * 3600_000L).toString()))
                .use { c -> buildSet { while (c.moveToNext()) add(joined.shown(c.getString(0))) } }
        }.getOrDefault(emptySet())
    } }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The channels as the TV pages show them, put in order away from the screen's own work (a list can hold thousands). */
    val browse: StateFlow<TvBrowse> by lazy { browsed(repo.prefs.map { it.filter }.distinctUntilChanged()) }
    /** The same without the filter. */
    val browseAll: StateFlow<TvBrowse> by lazy { browsed(kotlinx.coroutines.flow.flowOf(TvFilter())) }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun browsed(filter: kotlinx.coroutines.flow.Flow<TvFilter>): StateFlow<TvBrowse> = filter.flatMapLatest { f ->
        val none = kotlinx.coroutines.flow.flowOf(emptySet<String>())
        combine(repo.channels, repo.order, if (f.scheduled) covered else none, if (f.answering) repo.prefs.map { it.silent }.distinctUntilChanged() else none, if (f.picture > 0) repo.picture else kotlinx.coroutines.flow.flowOf(emptyMap())) { ch, o, guide, silent, picture -> TvBrowse(ch, f, guide, silent, picture, o) }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, TvBrowse(emptyList()))

    /** Which guide a channel's schedule comes from and how it was found (0 picked by hand, 1 by its id, 2 by its name); null: none. */
    suspend fun sourceOf(id: String): Pair<String, Int>? = withContext(Dispatchers.IO) {
        val all = repo.joined.value.copies(id)
        runCatching { db.readableDatabase.rawQuery("SELECT u.host, l.rank FROM link l JOIN guide u ON u.g = l.g WHERE l.c IN (${all.joinToString(",") { "?" }}) ORDER BY l.rank, l.g LIMIT 1", all.toTypedArray()).use { if (it.moveToFirst()) (it.getString(0) ?: "?") to it.getInt(1) else null } }.getOrNull()
    }

    /** Programmes whose title has [q] in it, from now on, on channels that aren't hidden. */
    suspend fun search(q: String, limit: Int = 60): List<TvProgram> = withContext(Dispatchers.IO) {
        val like = "%" + q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val shown = repo.channels.value.mapTo(HashSet()) { it.id }; val joined = repo.joined.value
        db.readableDatabase.rawQuery(
            "SELECT l.c, p.s, p.e, p.t, p.d FROM program p JOIN guide u ON u.g = p.g AND u.gen = p.gen JOIN link l ON l.g = p.g AND l.gid = p.ch WHERE p.t LIKE ? ESCAPE '\\' AND p.e > ? ORDER BY p.s",
            arrayOf(like, System.currentTimeMillis().toString()),
        ).use { c -> takeShown(shown, limit) { if (c.moveToNext()) TvProgram(joined.shown(c.getString(0)), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4)) else null } }
    }

    /** What answers a search in the guide: what is on at this moment, and what comes in the next [HOURS_SOON] hours. */
    class NowFound(val live: List<TvProgram>, val soon: List<TvProgram>)

    /**
     * Looks for [q] in titles and descriptions; [names]: what it is called in other languages (titles only).
     * On the air first: a title before a description, then what still lasts longest.
     */
    suspend fun onNow(q: String, names: List<String> = emptyList(), now: Long = System.currentTimeMillis()): NowFound = withContext(Dispatchers.IO) {
        val words = com.israeliradio.app.data.WordMatch.words(q).filter { it.length >= 2 }.take(6); if (words.isEmpty()) return@withContext NowFound(emptyList(), emptyList())
        fun like(w: String) = "%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val args = ArrayList<String>(); val or = ArrayList<String>()
        for (f in listOf("p.t", "p.d")) { or += words.joinToString(" AND ", "(", ")") { "$f LIKE ? ESCAPE '\\'" }; args += words.map(::like) }
        for (n in names.take(24)) { or += "p.t LIKE ? ESCAPE '\\'"; args += like(n) }
        val shown = repo.channels.value.mapTo(HashSet()) { it.id }; val joined = repo.joined.value; val until = now + HOURS_SOON * 3600_000L
        val found = HashMap<Pair<String, Long>, TvProgram>()
        db.readableDatabase.rawQuery("SELECT l.c, p.s, p.e, p.t, p.d FROM program p JOIN guide u ON u.g = p.g AND u.gen = p.gen JOIN link l ON l.g = p.g AND l.gid = p.ch WHERE p.e > ? AND p.s < ? AND (${or.joinToString(" OR ")}) ORDER BY l.rank, p.s LIMIT 4000", (listOf(now.toString(), until.toString()) + args).toTypedArray()).use { c ->
            while (c.moveToNext()) { val id = joined.shown(c.getString(0)); if (id in shown) found.putIfAbsent(id to c.getLong(1), TvProgram(id, c.getLong(1), c.getLong(2), c.getString(3), c.getString(4))) }
        }
        // Typing mistakes and accents: looked for among the titles that are on now.
        for ((id, l) in programs(now, now + 1, null, texts = false)) if (id in shown) for (p in l) if (p.on(now) && (id to p.start) !in found && com.israeliradio.app.data.WordMatch.score(q, p.title) > 0) found[id to p.start] = p
        fun rank(p: TvProgram): Int { val t = maxOf(com.israeliradio.app.data.WordMatch.score(q, p.title), names.maxOfOrNull { n -> com.israeliradio.app.data.WordMatch.score(n, p.title, typos = false).let { if (it >= com.israeliradio.app.data.WordMatch.PHRASE) it else 0 } } ?: 0); return if (t > 0) 10 + t else com.israeliradio.app.data.WordMatch.score(q, p.text.orEmpty(), typos = false) }
        val good = found.values.map { it to rank(it) }.filter { it.second > 0 }
        NowFound(good.filter { it.first.on(now) }.sortedWith(compareByDescending<Pair<TvProgram, Int>> { it.second }.thenByDescending { it.first.end }).map { it.first }.take(200), good.filter { it.first.start > now }.sortedWith(compareBy<Pair<TvProgram, Int>> { it.first.start }.thenByDescending { it.second }).map { it.first }.take(100))
    }

    /** Guide channels to pick from by hand: (id, name). */
    suspend fun guideChannels(q: String, limit: Int = 80): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery("SELECT DISTINCT id, name FROM names WHERE name LIKE ? OR id LIKE ? ORDER BY name LIMIT $limit", arrayOf("%${q.trim()}%", "%${q.trim()}%"))
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
    }

    fun setShift(key: String, hours: Int) {
        repo.edit { p -> p.copy(guideShift = if (hours == 0) p.guideShift - key else p.guideShift + (key to hours.coerceIn(-12, 12))) }
        // The programmes are here already: only their times move.
        scope.launch(Dispatchers.IO) {
            one.lock()
            try {
                val d = db.writableDatabase
                val had = d.rawQuery("SELECT shift FROM guide WHERE g = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getInt(0) else return@launch }
                val by = (hours.coerceIn(-12, 12) - had) * 3600_000L
                if (by == 0L) return@launch
                d.beginTransactionNonExclusive()
                try {
                    d.execSQL("UPDATE program SET s = s + ?, e = e + ? WHERE g = ?", arrayOf<Any>(by, by, key))
                    d.execSQL("UPDATE guide SET shift = shift + ?, until = until + ? WHERE g = ?", arrayOf<Any>(by / 3600_000L, by, key))
                    d.setTransactionSuccessful()
                } finally { d.endTransaction() }
                _version.value++
            } finally { one.unlock() }
        }
    }

    /** Uses [guideId] for a channel ("" = no schedule, null = decide by itself), and fetches its programmes. */
    fun pick(channel: String, guideId: String?) {
        repo.remember(channel) { it.copy(guideId = guideId) }
        scope.launch(Dispatchers.IO) {
            val all = repo.joined.value.copies(channel)
            fun forget(where: String = "", vararg a: String) = runCatching { db.writableDatabase.delete("link", "c IN (${all.joinToString(",") { "?" }})$where", (all + a).toTypedArray()) }
            // "No schedule" counts at once. Otherwise the schedule that is there stays until the new one is.
            if (guideId == "") { forget(); _version.value++; return@launch }
            // Only the guide that has it (all of them when the app decides again).
            val g = if (guideId == null) null else db.readableDatabase.rawQuery("SELECT DISTINCT g FROM names WHERE id = ?", arrayOf(guideId)).use { c -> buildSet<String> { while (c.moveToNext()) add(c.getString(0)) } }
            delay(400); runCatching { refresh(true, byHand = true, only = g) }
            if (guideId != null && !g.isNullOrEmpty()) {
                // Found by hand: what other guides had guessed for this channel goes.
                val got = runCatching { db.readableDatabase.rawQuery("SELECT 1 FROM link WHERE gid = ? AND rank = 0 AND c IN (${all.joinToString(",") { "?" }}) LIMIT 1", (listOf(guideId) + all).toTypedArray()).use { it.moveToFirst() } }.getOrDefault(false)
                if (got) { forget(" AND rank <> 0"); _version.value++ }
            }
        }
    }

    companion object {
        /** The first [limit] programmes on the [shown] channels: what is on hidden ones takes no one's place. */
        fun takeShown(shown: Set<String>, limit: Int, next: () -> TvProgram?): List<TvProgram> {
            val out = ArrayList<TvProgram>(); val seen = HashSet<Pair<String, Long>>()
            while (out.size < limit) { val p = next() ?: break; if (p.channel in shown && seen.add(p.channel to p.start)) out += p }
            return out
        }
        fun keyOf(link: String): String = M3uReader.hash(link)
        /** The website a link belongs to, whatever machine of it answers: "a.b.example.co.il" → "example.co.il". */
        fun siteOf(link: String): String = siteOfHost(hostOf(link))
        fun siteOfHost(host: String): String {
            val p = host.lowercase().removePrefix("www.").split('.')
            if (p.size <= 2 || p.all { x -> x.all { it.isDigit() } } || ':' in host) return host.lowercase()
            return p.takeLast(if (p.last().length == 2 && p[p.size - 2] in SECOND) 3 else 2).joinToString(".")
        }
        const val HOURS_SOON = 12
        private val SECOND = setOf("co", "com", "org", "net", "ac", "gov", "edu", "muni", "k12")
        fun hostOf(link: String): String = (runCatching { java.net.URI(link).host }.getOrNull() ?: runCatching { okhttp3.HttpUrl.Companion.run { link.toHttpUrlOrNull() }?.host }.getOrNull())?.removePrefix("www.") ?: "?"
    }
}
