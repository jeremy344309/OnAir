package com.israeliradio.app.tv

import android.content.Context
import android.net.Uri
import com.israeliradio.app.Diag
import com.israeliradio.app.data.replaceWith
import com.israeliradio.app.data.saveText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Why a playlist couldn't be added (shown in plain words). */
class ListProblem(val kind: Kind) : IOException(kind.name) {
    enum class Kind { NOT_A_LIST, ONE_STREAM, NO_CHANNELS, NOT_REACHED, REFUSED, TOO_BIG, NOT_SHARED }
}

/** What came out of adding or updating a playlist. */
data class ListResult(val channels: Int, val backups: Int, val skipped: Int, val guides: Int, val updated: Boolean = false)

/** A list that was read but not saved yet: what it holds, and what it would change. */
class ListPreview(
    val name: String, val url: String?, val channels: List<TvChannel>, val guides: List<String>, val skipped: Int,
    /** The lists it takes the place of when used as an update; empty: there is none like it. */
    val replaces: List<TvList>, val change: ChannelLists.Difference?,
    /** The link is one broadcast, not a list: it can be added as a single channel. */
    val oneStream: Boolean = false,
    /** Lines of the file that couldn't be used. */
    val badLines: List<Int> = emptyList(),
    /** see [TvList.lock] and [TvList.print] */
    val lock: String? = null, val print: String? = null,
) {
    private val at: IntArray = Joined.repeats(channels.filter { it.backupOf == null })
    /** Channels, each once. */
    val main: Int = at.indices.count { at[it] == it }
    /** Channels that are in the list several times: the other entries become backups of the first. */
    val repeated: Int = at.filterIndexed { i, first -> first != i }.distinct().size
    val backups: Int get() = channels.size - at.size
    override fun toString() = "ListPreview($main)"
}

/**
 * Your TV channels: the playlists you added (from a file or a link) and what you chose for them.
 * The playlists hold private links, so they are kept where Android's own backup doesn't reach.
 */
class TvRepository(private val context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = false }
    private val dir = File(context.noBackupFilesDir, "tv").apply { mkdirs() }
    private val listFile = File(dir, "lists.json")
    /** The lists as they were before the last change, for one step back. */
    private val beforeFile = File(dir, "before.json")
    /** The same while a change is being saved: it counts only once the lists themselves are saved. */
    private val nextBefore = File(dir, "before.next")
    private val prefsFile = File(context.filesDir, "tv_prefs.json")
    /** A copy of the lists where Android's backup finds it; only when you said so ([TvPrefs.keepLists]). */
    private val copyFile = File(context.filesDir, "tv_lists_copy.gz")
    private val _lost = MutableStateFlow(false)
    /** The app was installed again: your choices came back with Android's backup, your lists didn't. */
    val lost: StateFlow<Boolean> = _lost.asStateFlow()
    /** What the last check found out about each link. */
    val links = LinkBook(File(dir, "checked.json"))
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private val _loaded = MutableStateFlow(false)
    /** The lists were read (right after an update that takes a moment): only now "no channels" means none. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _lists = MutableStateFlow<List<TvList>>(emptyList())
    val lists: StateFlow<List<TvList>> = _lists.asStateFlow()
    /** What you chose, under the ids it was stored with. Only this class and the backup see it: everything else reads [prefs]. */
    private val _prefs = MutableStateFlow(TvPrefs())

    /** Which entries of the lists are the same channel. */
    private val _joined = MutableStateFlow(Joined.NONE)
    val joined: StateFlow<Joined> = _joined.asStateFlow()

    private val hebrew = MutableStateFlow(false)
    /** The order of countries and names, in the app's language. */
    val order: StateFlow<TvOrder> = hebrew.map(::orderIn).stateIn(scope, SharingStarted.Eagerly, orderIn(false))
    private fun orderIn(he: Boolean) = TvOrder(runCatching { android.content.res.Resources.getSystem().configuration.locales[0].country }.getOrNull()?.uppercase(), he)
    /** The language the app is shown in: names are put in order by it. */
    fun shownIn(hebrew: Boolean) { this.hebrew.value = hebrew }

    private val settled = combine(combine(_joined, _prefs) { j, p -> j to j.view(p).channels.filterValues { it.placed } }.distinctUntilChanged(), links.data.map { it.pages }.distinctUntilChanged()) { (j, own), pages -> j to asPages(corrected(videosApart(j.channels), own), pages, links::key) }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, Joined.NONE to emptyList())
    /** Every channel once, backups included, in the lists' order. */
    val all: StateFlow<List<TvChannel>> = settled.map { it.second }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init { scope.launch(Dispatchers.Default) { all.collect { a ->
        // (Web channels stay out of every report: their websites, and the names of those that are nothing else.)
        val web = a.filter { c -> c.sources.any { it.web != null } }; if (web.isNotEmpty()) Diag.webWords = (web.flatMap { c -> c.sources.mapNotNull { s -> s.web?.let { TvGuide.hostOf(s.url) } } } + web.filter { it.isWeb }.flatMap { it.names }.filter { it.length > 3 }).distinct().sortedByDescending { it.length }.take(1_000)
    } } }

    /** What the check says about the channels: when, how many were tried on every link, and which of them never answered. */
    private data class Checked(val at: Long = 0, val count: Int = 0, val silent: Set<String> = emptySet())
    private val checked = combine(all, links.data.map { it.links }.distinctUntilChanged()) { a, l ->
        if (l.isEmpty()) Checked() else Checked(l.values.maxOf { it.at }, a.count { c -> c.backupOf == null && c.sources.any { it.web == null } && c.sources.all { it.web != null || links.key(it) in l } }, LinkBook.silent(a, l, links::key))
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, Checked())

    /** What you chose, each channel under the id it is shown with. */
    val prefs: StateFlow<TvPrefs> = combine(_joined, _prefs, checked) { j, p, x -> j.view(p).let { v -> if (x.at > 0) v.copy(silent = x.silent, checkedAt = x.at, checkedCount = x.count) else v } }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, TvPrefs())

    /** Channel id → the height of its picture, as far as anyone knows: of the link that opens by itself. */
    val picture: StateFlow<Map<String, Int>> = combine(all, links.data.map { it.links }.distinctUntilChanged(), prefs.map { it.channels }.distinctUntilChanged()) { a, l, m ->
        val now = System.currentTimeMillis(); val out = HashMap<String, Int>()
        for (c in a) { val s = c.sources.getOrNull(opens(c, m[c.id], now)) ?: continue; val k = links.key(s); val mem = m[c.id]; if (s.web != null) { s.quality?.let { out[c.id] = it }; continue }
            TvQuality.of(s, c.name, l[k]?.height, mem?.seenBy?.get(k) ?: mem?.seenHeight?.takeIf { mem.seenBy.isEmpty() })?.let { out[c.id] = it } }
        out as Map<String, Int>
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private fun opens(c: TvChannel, m: ChannelMemory?, now: Long): Int = m?.link?.let { k -> c.sources.indexOfFirst { links.key(it) == k }.takeIf { it >= 0 } } ?: best(c, m, now)
    private fun best(c: TvChannel, m: ChannelMemory?, now: Long): Int = LinkBook.first(c, now, { height(c, it, m) }) { links[it] }
    /** How tall a link's picture is, as far as anyone knows. */
    private fun height(c: TvChannel, s: TvSource, m: ChannelMemory?): Int? = TvQuality.of(s, if (c.sources.size == 1) c.name else "", links[s]?.height, m?.seenBy?.get(links.key(s)))
    fun height(c: TvChannel, i: Int): Int? = c.sources.getOrNull(i)?.let { height(c, it, memory(c.id)) }
    /** The link a channel opens with when none was picked by hand: the best that is known to answer. */
    fun best(c: TvChannel): Int = best(c, memory(c.id), System.currentTimeMillis())
    /** The link a channel opens with: the one you picked for it, else the first that isn't known to be dead. */
    fun opens(c: TvChannel): Int = opens(c, memory(c.id), System.currentTimeMillis())
    fun isDead(s: TvSource): Boolean = LinkBook.dead(links[s], System.currentTimeMillis())

    /** The channels to show, in your order. */
    val channels: StateFlow<List<TvChannel>> = combine(all, prefs.map { Shown(it.hidden, it.order, it.showBackups, it.sorting) }.distinctUntilChanged(), order) { a, p, by -> visible(a, p.hidden, p.order, p.backups, p.sort, by) }
        .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())
    private data class Shown(val hidden: Set<String>, val order: List<String>, val backups: Boolean, val sort: TvSort)

    /** Any channel by its id, hidden ones too. */
    val byId: StateFlow<Map<String, TvChannel>> = all.map { l -> l.associateBy { it.id } }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())
    fun find(id: String?): TvChannel? = id?.let { _joined.value.shown(it) }?.let { byId.value[it] ?: all.value.firstOrNull { c -> c.id == it } }
    /** [find], once the channels of the lists as they are now have been put together. Null: there is no such channel. */
    suspend fun findWhenReady(id: String?): TvChannel? {
        ready.await(); if (id == null) return null
        val (j, l) = settled.first { (j, _) -> _lists.value.let { l -> j.of === l || j.of == l } }
        return j.shown(id).let { s -> l.firstOrNull { it.id == s } }
    }
    /** "Start on the last channel": which one, when that is wanted. */
    suspend fun lastToStart(): TvChannel? { ready.await(); if (com.israeliradio.app.data.Quiet.on) return null; return _prefs.value.let { p -> if (p.startOnLast) findWhenReady(p.last) else null } }
    /** Every entry of every list, each with its own id (the guide knows them all by these). */
    fun stored(): List<TvChannel> = _lists.value.flatMap { it.channels }.distinctBy { it.id }
    /** Told after each change of the lists: what an id of before is called now (for what is playing). */
    class Moved(private val to: Map<String, String>, private val joined: Joined) { fun now(id: String): String = joined.shown(to[id] ?: id) }
    val moved = MutableStateFlow<Moved?>(null)

    private val _before = MutableStateFlow<Long?>(null)
    /** When the lists were last changed, while that can still be undone. */
    val undoable: StateFlow<Long?> = _before.asStateFlow()

    /** Set when the playlists changed: the guide is matched again. */
    var onChannelsChanged: (() -> Unit)? = null

    init {
        scope.launch(Dispatchers.IO) {
            links.load()
            read(prefsFile, TvPrefs.serializer())?.let { _prefs.value = it }
            // (Not there, or damaged. An empty list that was saved is no reason to look for the copy.)
            val saved = read(listFile, TvLists.serializer()); val fresh = saved == null
            (saved ?: readCopy())?.let { was ->
                val now = if (was.version >= TvLists.NOW) was else runCatching { modern(was) }.onSuccess { runCatching { write(listFile, TvLists.serializer(), it) } }.getOrElse { Diag.log("tv", "couldn't bring the channel lists up to date: ${it.javaClass.simpleName}"); was }
                setLists(now.lists)
                if (fresh) runCatching { write(listFile, TvLists.serializer(), now) }.onSuccess { Diag.log("tv", "channel lists came back from Android's backup: ${now.lists.size}") }
            }
            if (_lists.value.isEmpty() && fresh && _prefs.value.listCount > 0) { _lost.value = true; Diag.log("tv", "installed again: ${_prefs.value.listCount} channel lists aren't here (they weren't in Android's backup)") }
            // (Closed in the middle of a change: the way back leads to the lists as they were, whichever are there now.)
            if (nextBefore.exists()) runCatching { beforeFile.replaceWith(nextBefore) }
            if (beforeFile.exists()) _before.value = beforeFile.lastModified()
            _loaded.value = true
            ready.complete(Unit)
            if (_lists.value.isNotEmpty()) edit { it.copy(listCount = _lists.value.size) }
            // The copy follows the lists, and goes when it isn't wanted.
            combine(_lists, _prefs.map { it.keepLists == true }.distinctUntilChanged()) { l, on -> if (on) l else emptyList() }.distinctUntilChanged().let { f -> scope.launch(Dispatchers.IO) { f.collect(::saveCopy) } }
            _prefs.value.let { p -> if (p.withoutBadCheck(_joined.value.view(p).silent.size) != p) { Diag.log("tv", "the last channel check said nothing (most links failed): forgotten"); edit { x -> x.withoutBadCheck(_joined.value.view(x).silent.size) } } }
        }
    }

    suspend fun awaitLoaded() = ready.await()

    /** A list that was read and waits for your word, by the place that asked for it: turning the phone doesn't lose it. */
    val looked = MutableStateFlow<Pair<String, ListPreview>?>(null)
    /** A locked list that waits for its password, and where it was asked for. */
    val asking = MutableStateFlow<Pair<String, LockedList>?>(null)

    private fun saveCopy(l: List<TvList>) {
        runCatching {
            if (l.isEmpty()) { copyFile.delete(); return }
            // (Written where no backup looks: half a file is never found there.)
            val text = json.encodeToString(TvLists.serializer(), TvLists(l, TvLists.NOW)); val tmp = File(dir, "copy.tmp")
            java.util.zip.GZIPOutputStream(tmp.outputStream()).use { it.write(text.toByteArray()) }
            // (Android's backup takes 25 MB in all; beyond that it would leave out everything else as well.)
            if (tmp.length() > 8_000_000) { tmp.delete(); copyFile.delete() } else copyFile.replaceWith(tmp)
        }.onFailure { Diag.log("tv", "copy of the lists not saved: ${it.javaClass.simpleName}") }
    }
    private fun readCopy(): TvLists? = if (!copyFile.exists()) null else runCatching { json.decodeFromString(TvLists.serializer(), java.util.zip.GZIPInputStream(copyFile.inputStream()).use { it.readBytes().decodeToString() }) }.onFailure { Diag.log("tv", "copy of the lists unreadable: ${it.javaClass.simpleName}") }.getOrNull()

    private fun <T> read(f: File, s: KSerializer<T>): T? {
        if (!f.exists()) return null
        return runCatching { json.decodeFromString(s, f.readText()) }.onFailure {
            Diag.log("tv", "${f.name} unreadable (${it.javaClass.simpleName}); set aside")
            runCatching { f.renameTo(File(f.path + ".bad")) }
        }.getOrNull()
    }

    private suspend fun <T> write(f: File, s: KSerializer<T>, value: T) = withContext(Dispatchers.IO) {
        f.saveText(json.encodeToString(s, value))
    }

    /** The lists and what belongs together in them change in one go. */
    private suspend fun setLists(l: List<TvList>, j: Joined? = null) { val x = j ?: join(l); _lists.value = l; _joined.value = x }
    private suspend fun join(l: List<TvList>) = withContext(Dispatchers.Default) { Joined.of(l, _prefs.value.channels) }

    /**
     * Saves lists and choices that belong together, all or nothing. The choices go first: an id a
     * choice moves to is nearly always in the old lists as well, so being closed in between costs nothing.
     */
    private suspend fun store(l: List<TvList>, choices: TvPrefs, j: Joined? = null) {
        val was = _prefs.value; val p = choices.copy(listCount = l.size)
        if (p != was) write(prefsFile, TvPrefs.serializer(), p)
        try { write(listFile, TvLists.serializer(), TvLists(l, TvLists.NOW)) }
        catch (e: Throwable) { if (p != was) withContext(kotlinx.coroutines.NonCancellable) { runCatching { write(prefsFile, TvPrefs.serializer(), was) } }; throw e }
        _prefs.value = p; setLists(l, j); _lost.value = false
    }

    /** Lists from before 2.2: ids that stay, and where each channel belongs. */
    private fun modern(was: TvLists): TvLists = TvLists(ChannelLists.withLastingIds(was.lists).map { l -> l.copy(channels = placed(l.channels) { TvFacts.RawPlace(null, null) }) }, TvLists.NOW)

    /** Reads the table of known channels once, for all of [channels]. Without it the list's own words are enough. */
    private fun placed(channels: List<TvChannel>, raw: (TvChannel) -> TvFacts.RawPlace): List<TvChannel> = runCatching {
        TvFacts.open(context.assets.open(TvFacts.ASSET)).use { r -> TvFacts.placed(channels, raw, r.lineSequence()) }
    }.getOrElse { Diag.log("tv", "table of channels unreadable: ${it.javaClass.simpleName}"); TvFacts.placed(channels, raw, emptySequence()) }

    // ---------------------------------------------------------------- playlists

    /** Reads a playlist file you picked. Nothing is saved yet. */
    suspend fun previewFile(uri: Uri): ListPreview { val (text, name) = readFile(uri); return preview(text, name, null) }

    /** The text of a file you picked, and what it is called. */
    suspend fun readFile(uri: Uri): Pair<String, String> {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifEmpty { null }
        val text = withContext(Dispatchers.IO) {
            val s = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED)
            s.use { readText(it) }
        }
        return text to (name ?: "TV")
    }

    /** Reads the playlist behind [link]. Nothing is saved yet. */
    suspend fun previewLink(link: String): ListPreview {
        val url = link.trim().let { if ("://" in it) it else "https://$it" }
        val text = download(url); return preview(text, nameOf(url), url)
    }

    /** Downloads a playlist added from a link again, to see what changed. */
    suspend fun previewUpdate(id: String): ListPreview? {
        val l = _lists.value.firstOrNull { it.id == id } ?: return null
        return preview(download(l.url ?: return null), l.name, l.url, l.id)
    }

    /** Opens a locked list with the password you typed. */
    suspend fun unlock(l: LockedList, password: String): ListPreview = preview(l.text, l.name, l.url, l.of, withContext(Dispatchers.Default) { ListLock.keyOf(password) })

    /** A list whose new copy has another password. It stays as it was until you type that. */
    val newLock = MutableStateFlow<LockedList?>(null)
    /** A locked copy on its way into a file you choose. */
    @Volatile var toSave: String? = null
    private val looking = Mutex()
    /** Once a day, when the app opens: newer copies of lists that came from a link. */
    suspend fun updateIfDue(busy: () -> Boolean, now: Long = System.currentTimeMillis()) {
        ready.await(); val p = _prefs.value
        if (!p.listsByThemselves || now - p.listsLookedAt in 0 until LOOK_EVERY_MS || busy() || com.israeliradio.app.data.Quiet.on || !looking.tryLock()) return
        try {
            var looked = true
            for (l in _lists.value) {
                if (l.url == null || l.channels.singleOrNull()?.sources?.firstOrNull()?.url == l.url) continue
                try {
                    val n = previewUpdate(l.id) ?: continue; newLock.value = newLock.value?.takeIf { it.of != l.id }
                    if (n.print == l.print) continue
                    if (busy()) { looked = false; break }
                    // (Another list by mistake, half a file, or one that isn't locked any more: nothing is thrown away without you.)
                    val main = l.channels.count { it.backupOf == null }; val kept = n.change?.kept ?: 0
                    if (n.replaces.none { it.id == l.id } || n.oneStream || kept * 2 < main || l.lock != null && n.lock == null) { Diag.log("tv", "a newer copy of a list looks too different ($kept of $main channels in it${if (l.lock != null && n.lock == null) ", not locked" else ""}): left for you"); continue }
                    apply(n, true, byItself = true)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: LockedList) { newLock.value = e; Diag.log("tv", "a newer copy of a list has another password") }
                catch (e: Exception) { val k = (e as? ListProblem)?.kind; if (k == null || k == ListProblem.Kind.NOT_REACHED) looked = false; Diag.log("tv", "a list couldn't be looked at again: ${k ?: e.javaClass.simpleName}") }
            }
            if (looked) edit { it.copy(listsLookedAt = now) }
        } finally { looking.unlock() }
    }

    private fun nameOf(url: String) = named?.takeIf { it.first == url }?.second ?: ShareLinks.service(url) ?: runCatching { java.net.URI(url) }.getOrNull()?.let { u ->
        u.path?.substringAfterLast('/')?.substringBeforeLast('.')?.replace('_', ' ')?.takeIf { it.length in 2..40 && !it.contains("get", true) } ?: u.host?.removePrefix("www.")
    } ?: "TV"

    /** What the file is called where it came from (a shared link itself doesn't say). */
    @Volatile private var named: Pair<String, String>? = null
    private suspend fun download(link: String): String = withContext(Dispatchers.IO) {
        // (A link to share a file leads to a page about it; the file itself is at another address.)
        val url = ShareLinks.direct(link); val req = runCatching { Request.Builder().url(url).header("Cache-Control", "no-cache").build() }.getOrNull() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED)
        try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw ListProblem(if (r.code in 400..499) (if (ShareLinks.isShared(link)) ListProblem.Kind.NOT_SHARED else ListProblem.Kind.REFUSED) else ListProblem.Kind.NOT_REACHED)
                named = r.header("Content-Disposition")?.let { d -> Regex("filename\\*=UTF-8''([^;]+)").find(d)?.groupValues?.get(1)?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() } ?: Regex("filename=\"?([^\";]+)").find(d)?.groupValues?.get(1) }
                    ?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.take(40)?.takeIf { it.length >= 2 }?.let { link to it }
                val text = readText(r.body?.byteStream() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED))
                // (Drive, Dropbox and the like answer with a page to sign in when a file isn't shared with everyone.)
                if (ShareLinks.isShared(link) && HlsText.isWebPage(text, null)) throw ListProblem(ListProblem.Kind.NOT_SHARED)
                text
            }
        } catch (e: ListProblem) { throw e } catch (e: IOException) { throw ListProblem(ListProblem.Kind.NOT_REACHED) }
    }

    private fun readText(s: InputStream): String {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MAX_LIST_BYTES) throw ListProblem(ListProblem.Kind.TOO_BIG) }
        return out.toString("UTF-8")
    }

    /** The one way in for a playlist's text, wherever it came from: what it holds and what it would change. Throws when it is no use. */
    suspend fun preview(text: String, name: String, url: String?, of: String? = null, key: String? = null): ListPreview {
        ready.await()
        if (ListLock.isLocked(text)) {
            // The key you typed, else the ones this device has (a new copy usually has the same).
            val keys = if (key != null) listOf(key) else _lists.value.sortedBy { it.id != of }.mapNotNull { it.lock }.distinct()
            val open = withContext(Dispatchers.Default) { keys.firstNotNullOfOrNull { k -> try { k to ListLock.open(text, k, MAX_LIST_BYTES) } catch (_: ListLock.Wrong) { null } } } ?: throw LockedList(text, name, url, of, wrong = key != null || of != null)
            if (ListLock.isLocked(open.second)) throw ListProblem(ListProblem.Kind.NOT_A_LIST)
            return read(open.second, name.replace(Regex("(?i)[ _-]*locked$"), "").ifBlank { "TV" }, url, of, open.first)
        }
        return read(text, name, url, of, null)
    }

    private suspend fun read(text: String, name: String, url: String?, of: String?, lock: String?): ListPreview {
        return withContext(Dispatchers.Default) {
            if (M3uReader.isOneStream(text)) {
                if (url == null) throw ListProblem(ListProblem.Kind.ONE_STREAM)
                // (Named after its website: the end of such a link is often a private key.)
                val site = TvGuide.hostOf(url).takeIf { it != "?" } ?: "TV"
                return@withContext ListPreview(site, url, M3uReader.channels(listOf(RawChannel(site, url, null, null, null, null))), emptyList(), 0, emptyList(), null, oneStream = true)
            }
            val raw = M3uReader.parse(text)
            if (raw.channels.isEmpty()) throw ListProblem(if (text.contains("#EXTINF", true) || text.contains("#EXTM3U", true)) ListProblem.Kind.NO_CHANNELS else ListProblem.Kind.NOT_A_LIST)
            // A web page can hold lines that look like links; a playlist has more than that.
            if (!text.contains("#EXTINF", true) && text.contains("<html", true)) throw ListProblem(ListProblem.Kind.NOT_A_LIST)
            val said = HashMap<String, TvFacts.RawPlace>()
            val plain = M3uReader.channels(raw.channels) { id, e -> said[id] = TvFacts.RawPlace(e.country, e.language) }
            val channels = placed(plain) { said[it.id] ?: TvFacts.RawPlace(null, null) }
            val same = _lists.value.filter { it.id == of }.ifEmpty { ChannelLists.replacedBy(_lists.value, channels, name, url) }
            val change = if (same.isEmpty()) null else ChannelLists.carry(same.map { it.channels }, channels, emptySet(), same[0].id).let { ChannelLists.difference(same.flatMap { l -> l.channels }, it.channels, it.renamed.keys) }
            ListPreview(name, url, channels, raw.guides, raw.skipped, same, change, badLines = raw.badLines, lock = lock, print = M3uReader.hash(text))
        }
    }

    /** One broadcast under the name you gave it. */
    fun named(p: ListPreview, name: String): ListPreview {
        if (!p.oneStream || name.isBlank()) return p
        val c = M3uReader.channels(listOf(RawChannel(name.trim(), p.url!!, null, null, null, null)))
        return ListPreview(name.trim(), p.url, c, p.guides, p.skipped, p.replaces, p.change, true)
    }

    /** Saves a list that was looked at: in the place of the ones it is a new copy of ([update]), or beside them. */
    suspend fun apply(p: ListPreview, update: Boolean, byItself: Boolean = false): ListResult {
        ready.await()
        var renamed = emptyMap<String, String>()
        lock.withLock {
            val lists = _lists.value
            // (The lists may have changed since it was looked at.)
            val old = if (update) p.replaces.mapNotNull { r -> lists.firstOrNull { it.id == r.id } } else emptyList()
            val stay = lists.filter { l -> old.none { it.id == l.id } }
            val taken = stay.flatMap { l -> l.channels.map { it.id } }.toSet()
            val id = old.firstOrNull()?.id ?: ("l" + System.currentTimeMillis().toString(36))
            val channels = withContext(Dispatchers.Default) {
                if (old.isEmpty()) ChannelLists.unique(p.channels, taken, id)
                else ChannelLists.carry(old.map { it.channels }, p.channels, taken, id).also { renamed = it.renamed }.channels
            }
            val list = TvList(id, if (p.url == null && old.isNotEmpty()) old[0].name else p.name, p.url, System.currentTimeMillis(), channels, p.guides, (old.flatMap { it.kept } - p.guides.toSet()).distinct(), p.lock, p.print)
            val at = old.firstOrNull()?.let { o -> lists.indexOfFirst { it.id == o.id } } ?: lists.size
            val next = lists.take(at).filter { it in stay } + list + lists.drop(at).filter { it in stay }
            change(next, renamed, added = if (old.isEmpty()) list else null, byItself = byItself)
        }
        newLock.value = newLock.value?.takeIf { n -> !update || p.replaces.none { it.id == n.of } }
        Diag.log("tv", "channel list ${if (p.url != null) "from a link" else "from a file"} ${if (update && p.replaces.isNotEmpty()) "updated (${p.replaces.size} replaced: ${p.change?.kept} kept, ${p.change?.added?.size} new, ${p.change?.gone?.size} gone)" else "added"}: ${p.main} channels, ${p.backups} backups, ${p.skipped} lines not usable, ${p.guides.size} guides")
        onChannelsChanged?.invoke()
        return ListResult(p.main, p.backups, p.skipped, p.guides.size, update && p.replaces.isNotEmpty())
    }

    /** Reads and saves at once: as an update when there is a list like it. */
    suspend fun add(text: String, name: String, url: String?): ListResult = preview(text, name, url).let { apply(it, it.replaces.isNotEmpty() && ChannelLists.sure(it.replaces, url)) }

    /**
     * Saves new lists, keeping what was there for one step back. Choices stored under an entry that is
     * gone go over to another copy of the channel, if there is one. Inside the lock.
     * @param added a list that wasn't there: choices left over from an earlier copy of it are its own again
     */
    private suspend fun change(next: List<TvList>, renamed: Map<String, String> = emptyMap(), added: TvList? = null, /** a daily update: the step back stays the one to before your own last change */ byItself: Boolean = false) {
        val was = _joined.value; val j = join(next); val to = Joined.moves(was, j, renamed); val before = _prefs.value
        val prefs = withContext(Dispatchers.Default) {
            val p = Joined.hideNewCopies(ChannelLists.renamed(was.tidy(before), to), was, j)
            if (added != null) j.adopt(p, added.channels.mapTo(HashSet()) { it.id }) else p
        }
        try {
            if (!byItself) write(nextBefore, Before.serializer(), if (prefs == before) Before(_lists.value) else Before(_lists.value, before, prefs, to))
            store(next, prefs, j)
        } catch (e: Throwable) { nextBefore.delete(); throw e }
        if (!byItself) { withContext(Dispatchers.IO) { runCatching { beforeFile.replaceWith(nextBefore) } }; _before.value = System.currentTimeMillis() }; moved.value = Moved(to, j)
    }

    @kotlinx.serialization.Serializable
    private class Before(
        val lists: List<TvList>, /** your choices before the change; only when it touched them */ val prefs: TvPrefs? = null,
        /** and as the change left them, with what it renamed (null: written by 2.2.0) */ val after: TvPrefs? = null, val to: Map<String, String> = emptyMap(),
    )

    /** Puts the lists back as they were before the last change. False when there is nothing to go back to. */
    suspend fun undo(): Boolean {
        ready.await()
        val done = lock.withLock {
            val b = withContext(Dispatchers.IO) { read(beforeFile, Before.serializer()) } ?: return@withLock false
            val now = _joined.value; val then = join(b.lists)
            val p = withContext(Dispatchers.Default) { Joined.undone(then, now, _prefs.value, b.prefs, b.after, b.to) }
            store(b.lists, p, then); moved.value = Moved(Joined.moves(now, then, emptyMap()), then)
            withContext(Dispatchers.IO) { beforeFile.delete() }; _before.value = null
            true
        }
        if (done) { Diag.log("tv", "last change of the channel lists undone"); onChannelsChanged?.invoke() }
        return done
    }

    suspend fun remove(id: String) = remove(setOf(id))

    /**
     * Removes lists in one step (which can be undone in one step). Guide links that no list left
     * names go over to the newest one: schedules don't disappear with the list.
     */
    suspend fun remove(ids: Set<String>, keepGuides: Boolean = false) {
        ready.await(); newLock.value = newLock.value?.takeIf { it.of !in ids }
        lock.withLock {
            val (gone, stay) = _lists.value.partition { it.id in ids }
            if (gone.isEmpty()) return@withLock
            val newest = stay.maxByOrNull { it.updatedAt }?.id
            val guides = if (keepGuides) gone.flatMap { it.guides + it.kept } - stay.flatMap { it.guides + it.kept }.toSet() else emptyList()
            change(stay.map { if (it.id == newest && guides.isNotEmpty()) it.copy(kept = it.kept + guides.distinct()) else it })
        }
        onChannelsChanged?.invoke()
    }

    /** For a backup file, and only when its box was ticked: the playlists with their links. */
    fun exportLists(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvLists.serializer(), TvLists(_lists.value, TvLists.NOW))
    fun exportPrefs(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvPrefs.serializer(), _joined.value.tidy(_prefs.value))
    fun readLists(e: kotlinx.serialization.json.JsonElement): TvLists = json.decodeFromJsonElement(TvLists.serializer(), e)
    fun readPrefs(e: kotlinx.serialization.json.JsonElement): TvPrefs = json.decodeFromJsonElement(TvPrefs.serializer(), e)

    /** A backup was put back completely: there is no step back to before it. */
    suspend fun forgetBefore() = lock.withLock { withContext(Dispatchers.IO) { beforeFile.delete() }; _before.value = null }

    /** Puts back what a backup held; playlists only when it had them. (Call [forgetBefore] once everything is saved.) */
    suspend fun replace(p: TvPrefs?, l: TvLists?) {
        ready.await()
        lock.withLock {
            // (Whether the lists may leave this device is answered on this device, not by a file.)
            val choices = p?.withoutBadCheck()?.copy(keepLists = _prefs.value.keepLists, listCount = _prefs.value.listCount) ?: _prefs.value
            if (l != null) {
                val now = if (l.version >= TvLists.NOW) l else withContext(Dispatchers.Default) { modern(l) }
                val j = withContext(Dispatchers.Default) { Joined.of(now.lists, choices.channels) }
                store(now.lists, if (p != null) j.tidy(choices) else j.adopt(choices), j)
            } else { val fits = withContext(Dispatchers.Default) { _joined.value.adopt(choices) }; if (fits != _prefs.value) { write(prefsFile, TvPrefs.serializer(), fits); _prefs.value = fits } }
        }
        if (l != null) onChannelsChanged?.invoke()
    }

    // ---------------------------------------------------------------- your choices

    fun edit(block: (TvPrefs) -> TvPrefs) {
        if (com.israeliradio.app.data.Quiet.on) return
        scope.launch {
            ready.await()
            lock.withLock {
                val next = block(_prefs.value)
                if (next == _prefs.value) return@withLock
                _prefs.value = next
                runCatching { write(prefsFile, TvPrefs.serializer(), next) }.onFailure { com.israeliradio.app.data.SaveTrouble.say(context, "TV settings", it) }
            }
        }
    }

    // Every one of these goes through [joined]: a choice may be stored under any copy of the channel.
    fun toggleFavorite(id: String) = edit { _joined.value.toggleFavorite(it, id) }
    fun setHidden(id: String, on: Boolean) = edit { _joined.value.hide(it, id, on) }
    /** Hides (or shows) several channels in one go. */
    fun setHidden(ids: Collection<String>, on: Boolean) = edit { p -> val j = _joined.value; ids.fold(p) { q, id -> j.hide(q, id, on) } }
    fun showAllHidden() = edit { it.copy(hidden = emptySet()) }
    /** Your own word on where a channel belongs (null: the list's). */
    fun place(id: String, country: String?, category: String?, language: String?) = remember(id) { it.copy(country = country, category = category, language = language) }
    fun renameGroup(group: String, name: String) = edit { p -> p.copy(groupNames = if (name.isBlank() || name.trim() == group) p.groupNames - group else p.groupNames + (group to name.trim())) }
    fun memory(id: String): ChannelMemory = _joined.value.memory(_prefs.value, id)
    fun remember(id: String, block: (ChannelMemory) -> ChannelMemory) = edit { _joined.value.remember(it, id, block) }
    fun watched(id: String) = edit { _joined.value.watched(it, id) }
    /** A check gave its first results: what 2.4 had written down doesn't count any more. */
    fun forgetOldCheck() = edit { if (it.checkedAt == 0L && it.silent.isEmpty()) it else it.copy(silent = emptySet(), checkedAt = 0, checkedCount = 0) }
    /** The links of every list, by [linkKey]: results about others are thrown away. (Not those of the lists that "Undo the last change" would bring back.) */
    suspend fun pruneLinks() = withContext(Dispatchers.Default) {
        val back = if (_before.value == null) null else withContext(Dispatchers.IO) { read(beforeFile, Before.serializer()) }?.lists
        if (links.keep((_lists.value + back.orEmpty()).flatMapTo(HashSet()) { l -> l.channels.flatMap { c -> c.sources.map(links::key) } })) links.save()
    }
    /** The link plays: it isn't dead, whatever the check said. */
    fun linkPlayed(s: TvSource) { if (links.played(s)) scope.launch { links.save() } }

    /** Another order of the channels. "Your own" begins with the order there was when it is chosen for the first time. */
    fun sortBy(s: TvSort) = edit { p -> if (s == TvSort.OWN && p.order.isEmpty()) p.copy(sort = s, order = every(p).map { it.id }) else p.copy(sort = s) }
    /** Your own order starts again from the channel numbers. */
    fun orderByNumbers() = edit { p -> p.copy(sort = TvSort.OWN, order = every(p, TvSort.NUMBER).map { it.id }) }
    fun putOrder(sort: TvSort?, ids: List<String>) = edit { it.copy(sort = sort, order = ids) }
    /** Every channel in the order in use, hidden ones too. */
    private fun every(stored: TvPrefs = _prefs.value, by: TvSort? = null): List<TvChannel> = _joined.value.view(stored).let { p -> visible(all.value, emptySet(), p.order, p.showBackups, by ?: p.sorting, order.value) }
    /** Puts a channel at a place of the whole list (0: first). */
    fun moveTo(id: String, place: Int) = edit { stored -> val ids = every(stored).map { it.id }; if (id !in ids) stored else stored.copy(sort = TvSort.OWN, order = (ids - id).toMutableList().apply { add(place.coerceIn(0, size), id) }) }

    /** Moves a channel up (-1) or down (+1) among the channels of its country and category, of your favorites, or of the whole list. */
    /** The first channel after (or before) one that isn't shown any more. */
    fun beside(id: String?, delta: Int): TvChannel? {
        val shown = channels.value.mapTo(HashSet()) { it.id }; val every = every(); val i = every.indexOfFirst { it.id == id }
        return if (i < 0) null else (1..every.size).firstNotNullOfOrNull { n -> every[(i + delta * n).mod(every.size)].takeIf { it.id in shown } }
    }

    fun move(id: String, delta: Int, favorites: Boolean, wholeList: Boolean = false) = edit { stored ->
        val p = _joined.value.view(stored)
        if (favorites) stored.copy(favorites = moved(p.favorites, p.favorites, id, delta))
        else {
            val every = every(stored)
            val me = every.firstOrNull { it.id == id } ?: return@edit stored
            val among = if (wholeList) every else every.filter { it.country == me.country && it.category == me.category && (it.id == id || it.id !in p.hidden) }
            stored.copy(sort = TvSort.OWN, order = moved(every.map { it.id }, among.map { it.id }, id, delta))
        }
    }

    companion object {
        private const val LOOK_EVERY_MS = 20 * 3600_000L
        private const val MAX_LIST_BYTES = 20 * 1024 * 1024

        /** Channels of all lists together. Ids are given once, when a list is added: never here. */
        fun merge(lists: List<TvList>): List<TvChannel> = lists.flatMap { it.channels }.distinctBy { it.id }

        private val ChannelMemory.placed get() = country != null || category != null || language != null

        /** Links that turned out to be web pages are opened as pages. */
        fun asPages(all: List<TvChannel>, pages: Set<String>, key: (TvSource) -> String = ::linkKey): List<TvChannel> = if (pages.isEmpty()) all else all.map { c -> if (c.sources.none { it.web == null && key(it) in pages }) c else c.copy(sources = c.sources.map { s -> if (s.web == null && key(s) in pages) com.israeliradio.app.web.WebRules.tidy(s.url)?.let { s.copy(url = it, web = com.israeliradio.app.web.WebPage(guessed = true), listed = s.url) } ?: s else s }) }

        /**
         * Links to YouTube are never opened as a broadcast or as a web channel: its page is not OnAir's to change. A channel
         * that has other links plays those; one that has nothing else opens in YouTube.
         */
        fun videosApart(all: List<TvChannel>): List<TvChannel> = all.map { c ->
            val on = c.sources.map { com.israeliradio.app.web.YouTubeLink.of(it.url) != null }
            if (on.none { it }) c else if (on.all { it }) c.copy(sources = c.sources.map { s -> if (s.web != null) s else s.copy(web = com.israeliradio.app.web.WebPage()) }) else c.copy(sources = c.sources.filterIndexed { i, _ -> !on[i] })
        }

        /** The channels with your own words on where they belong. */
        fun corrected(all: List<TvChannel>, own: Map<String, ChannelMemory>): List<TvChannel> = if (own.isEmpty()) all else all.map { c ->
            val m = own[c.id] ?: return@map c
            c.copy(country = if (m.country != null) m.country.ifEmpty { null } else c.country, category = if (m.category != null) m.category.ifEmpty { null } else c.category, sub = if (m.category != null) null else c.sub, languages = m.language?.let { listOf(it) } ?: c.languages)
        }

        fun visible(all: List<TvChannel>, p: TvPrefs, by: TvOrder = TvOrder()): List<TvChannel> = visible(all, p.hidden, p.order, p.showBackups, p.sorting, by)

        fun visible(all: List<TvChannel>, hidden: Set<String>, order: List<String>, backups: Boolean, sort: TvSort = TvSort.OWN, by: TvOrder = TvOrder()): List<TvChannel> {
            val shown = all.filter { it.id !in hidden && (it.backupOf == null || backups) }
            if (sort != TvSort.OWN) return by.sorted(shown, sort)
            if (order.isEmpty()) return shown
            // Channels you never moved stay where the list has them, after the one before them.
            val place = order.withIndex().associate { it.value to it.index }
            var last = -1.0
            return shown.mapIndexed { i, c -> val k = place[c.id]?.toDouble()?.also { last = it } ?: (last + (i + 1) / 1_000_000.0); c to k }.sortedBy { it.second }.map { it.first }
        }

        /** [ids] with [id] moved by [delta] places among [among] (a part of [ids] in the same order). */
        fun moved(ids: List<String>, among: List<String>, id: String, delta: Int): List<String> {
            val i = among.indexOf(id); val j = i + delta
            if (i < 0 || j !in among.indices) return ids
            val out = ids.toMutableList(); out.remove(id)
            val at = out.indexOf(among[j]) + (if (delta > 0) 1 else 0)
            out.add(at.coerceIn(0, out.size), id)
            return out
        }

        /** The channel a typed number means: that number, else the only one beginning with it. */
        fun byNumber(channels: List<TvChannel>, n: Int): TvChannel? = channels.firstOrNull { it.number == n } ?: channels.filter { it.number?.toString()?.startsWith(n.toString()) == true }.singleOrNull()
    }
}
