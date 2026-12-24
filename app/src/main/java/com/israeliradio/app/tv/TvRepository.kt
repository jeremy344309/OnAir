package com.israeliradio.app.tv

import android.content.Context
import android.net.Uri
import com.israeliradio.app.Diag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    enum class Kind { NOT_A_LIST, ONE_STREAM, NO_CHANNELS, NOT_REACHED, REFUSED, TOO_BIG }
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
) {
    val main: Int = channels.count { it.backupOf == null }
    val backups: Int get() = channels.size - main
    override fun toString() = "ListPreview($main)"
}

/**
 * Your TV channels: the playlists you added (from a file or a link) and what you chose for them.
 * The playlists hold private links, so they are kept where Android's own backup doesn't reach.
 */
class TvRepository(private val context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val dir = File(context.noBackupFilesDir, "tv").apply { mkdirs() }
    private val listFile = File(dir, "lists.json")
    /** The lists as they were before the last change, for one step back. */
    private val beforeFile = File(dir, "before.json")
    private val prefsFile = File(context.filesDir, "tv_prefs.json")
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private val _loaded = MutableStateFlow(false)
    /** The lists were read (right after an update that takes a moment): only now "no channels" means none. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _lists = MutableStateFlow<List<TvList>>(emptyList())
    val lists: StateFlow<List<TvList>> = _lists.asStateFlow()
    private val _prefs = MutableStateFlow(TvPrefs())
    val prefs: StateFlow<TvPrefs> = _prefs.asStateFlow()

    /** Every channel of every list as the lists have it, backups included, in the lists' order. */
    val all: StateFlow<List<TvChannel>> = combine(_lists, _prefs) { l, p -> l to p.channels.filterValues { it.placed } }.distinctUntilChanged()
        .map { (l, own) -> corrected(merge(l), own) }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The channels to show, in your order. */
    val channels: StateFlow<List<TvChannel>> = combine(all, _prefs.map { Shown(it.hidden, it.order, it.showBackups) }.distinctUntilChanged()) { a, p -> visible(a, p.hidden, p.order, p.backups) }
        .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())
    private data class Shown(val hidden: Set<String>, val order: List<String>, val backups: Boolean)

    /** Any channel by its id, hidden ones too. */
    val byId: StateFlow<Map<String, TvChannel>> = all.map { l -> l.associateBy { it.id } }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())
    fun find(id: String?): TvChannel? = id?.let { byId.value[it] ?: all.value.firstOrNull { c -> c.id == it } }

    private val _before = MutableStateFlow<Long?>(null)
    /** When the lists were last changed, while that can still be undone. */
    val undoable: StateFlow<Long?> = _before.asStateFlow()

    /** Set when the playlists changed: the guide is matched again. */
    var onChannelsChanged: (() -> Unit)? = null

    init {
        scope.launch(Dispatchers.IO) {
            read(prefsFile, TvPrefs.serializer())?.let { _prefs.value = it }
            read(listFile, TvLists.serializer())?.let { was ->
                val now = if (was.version >= TvLists.NOW) was else runCatching { modern(was) }.onSuccess { runCatching { write(listFile, TvLists.serializer(), it) } }.getOrElse { Diag.log("tv", "couldn't bring the channel lists up to date: ${it.javaClass.simpleName}"); was }
                _lists.value = now.lists
            }
            if (beforeFile.exists()) _before.value = beforeFile.lastModified()
            _loaded.value = true
            ready.complete(Unit)
        }
    }

    suspend fun awaitLoaded() = ready.await()

    /** A list that was read and waits for your word, by the place that asked for it: turning the phone doesn't lose it. */
    val looked = MutableStateFlow<Pair<String, ListPreview>?>(null)

    private fun <T> read(f: File, s: KSerializer<T>): T? {
        if (!f.exists()) return null
        return runCatching { json.decodeFromString(s, f.readText()) }.onFailure {
            Diag.log("tv", "${f.name} unreadable (${it.javaClass.simpleName}); set aside")
            runCatching { f.renameTo(File(f.path + ".bad")) }
        }.getOrNull()
    }

    private suspend fun <T> write(f: File, s: KSerializer<T>, value: T) = withContext(Dispatchers.IO) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(json.encodeToString(s, value))
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw IOException("couldn't replace ${f.name}") }
    }

    /** Lists from before 2.2: ids that stay, and where each channel belongs. */
    private fun modern(was: TvLists): TvLists = TvLists(ChannelLists.withLastingIds(was.lists).map { l -> l.copy(channels = placed(l.channels) { TvFacts.RawPlace(null, null) }) }, TvLists.NOW)

    /** Reads the table of known channels once, for all of [channels]. Without it the list's own words are enough. */
    private fun placed(channels: List<TvChannel>, raw: (TvChannel) -> TvFacts.RawPlace): List<TvChannel> = runCatching {
        TvFacts.open(context.assets.open(TvFacts.ASSET)).use { r -> TvFacts.placed(channels, raw, r.lineSequence()) }
    }.getOrElse { Diag.log("tv", "table of channels unreadable: ${it.javaClass.simpleName}"); TvFacts.placed(channels, raw, emptySequence()) }

    // ---------------------------------------------------------------- playlists

    /** Reads a playlist file you picked. Nothing is saved yet. */
    suspend fun previewFile(uri: Uri): ListPreview {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifEmpty { null }
        val text = withContext(Dispatchers.IO) {
            val s = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED)
            s.use { readText(it) }
        }
        return preview(text, name ?: "TV", null)
    }

    /** Reads the playlist behind [link]. Nothing is saved yet. */
    suspend fun previewLink(link: String): ListPreview {
        val url = link.trim().let { if ("://" in it) it else "https://$it" }
        return preview(download(url), nameOf(url), url)
    }

    /** Downloads a playlist added from a link again, to see what changed. */
    suspend fun previewUpdate(id: String): ListPreview? {
        val l = _lists.value.firstOrNull { it.id == id } ?: return null
        return preview(download(l.url ?: return null), l.name, l.url, l.id)
    }

    private fun nameOf(url: String) = runCatching { java.net.URI(url) }.getOrNull()?.let { u ->
        u.path?.substringAfterLast('/')?.substringBeforeLast('.')?.replace('_', ' ')?.takeIf { it.length in 2..40 && !it.contains("get", true) } ?: u.host?.removePrefix("www.")
    } ?: "TV"

    private suspend fun download(url: String): String = withContext(Dispatchers.IO) {
        val req = runCatching { Request.Builder().url(url).build() }.getOrNull() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED)
        try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw ListProblem(if (r.code in 400..499) ListProblem.Kind.REFUSED else ListProblem.Kind.NOT_REACHED)
                readText(r.body?.byteStream() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED))
            }
        } catch (e: ListProblem) { throw e } catch (e: IOException) { throw ListProblem(ListProblem.Kind.NOT_REACHED) }
    }

    private fun readText(s: InputStream): String {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MAX_LIST_BYTES) throw ListProblem(ListProblem.Kind.TOO_BIG) }
        return out.toString("UTF-8")
    }

    /** The one way in for a playlist's text, wherever it came from: what it holds and what it would change. Throws when it is no use. */
    suspend fun preview(text: String, name: String, url: String?, of: String? = null): ListPreview {
        ready.await()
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
            ListPreview(name, url, channels, raw.guides, raw.skipped, same, change)
        }
    }

    /** One broadcast under the name you gave it. */
    fun named(p: ListPreview, name: String): ListPreview {
        if (!p.oneStream || name.isBlank()) return p
        val c = M3uReader.channels(listOf(RawChannel(name.trim(), p.url!!, null, null, null, null)))
        return ListPreview(name.trim(), p.url, c, p.guides, p.skipped, p.replaces, p.change, true)
    }

    /** Saves a list that was looked at: in the place of the ones it is a new copy of ([update]), or beside them. */
    suspend fun apply(p: ListPreview, update: Boolean): ListResult {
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
            val list = TvList(id, if (p.url == null && old.isNotEmpty()) old[0].name else p.name, p.url, System.currentTimeMillis(), channels, p.guides)
            val at = old.firstOrNull()?.let { o -> lists.indexOfFirst { it.id == o.id } } ?: lists.size
            val next = lists.take(at).filter { it in stay } + list + lists.drop(at).filter { it in stay }
            change(next, ChannelLists.renamed(_prefs.value, renamed))
        }
        Diag.log("tv", "channel list ${if (p.url != null) "from a link" else "from a file"} ${if (update && p.replaces.isNotEmpty()) "updated (${p.replaces.size} replaced: ${p.change?.kept} kept, ${p.change?.added?.size} new, ${p.change?.gone?.size} gone)" else "added"}: ${p.main} channels, ${p.backups} backups, ${p.skipped} lines not usable, ${p.guides.size} guides")
        onChannelsChanged?.invoke()
        return ListResult(p.main, p.backups, p.skipped, p.guides.size, update && p.replaces.isNotEmpty())
    }

    /** Reads and saves at once: as an update when there is a list like it. */
    suspend fun add(text: String, name: String, url: String?): ListResult = preview(text, name, url).let { apply(it, it.replaces.isNotEmpty() && ChannelLists.sure(it.replaces, url)) }

    /** Saves new lists (and choices, when ids moved), keeping what was there for one step back. Inside the lock. */
    private suspend fun change(next: List<TvList>, prefs: TvPrefs) {
        write(beforeFile, Before.serializer(), Before(_lists.value, _prefs.value.takeIf { it != prefs }))
        _before.value = System.currentTimeMillis()
        write(listFile, TvLists.serializer(), TvLists(next, TvLists.NOW)); _lists.value = next
        if (prefs != _prefs.value) { write(prefsFile, TvPrefs.serializer(), prefs); _prefs.value = prefs }
    }

    @kotlinx.serialization.Serializable
    private class Before(val lists: List<TvList>, /** only when ids moved */ val prefs: TvPrefs? = null)

    /** Puts the lists back as they were before the last change. False when there is nothing to go back to. */
    suspend fun undo(): Boolean {
        ready.await()
        val done = lock.withLock {
            val b = withContext(Dispatchers.IO) { read(beforeFile, Before.serializer()) } ?: return@withLock false
            write(listFile, TvLists.serializer(), TvLists(b.lists, TvLists.NOW)); _lists.value = b.lists
            b.prefs?.let { was ->
                // Favorites and the rest as they were; how TV plays stays as it is now.
                val p = _prefs.value.copy(favorites = was.favorites, recent = was.recent, hidden = was.hidden, order = was.order, channels = was.channels, last = was.last)
                write(prefsFile, TvPrefs.serializer(), p); _prefs.value = p
            }
            withContext(Dispatchers.IO) { beforeFile.delete() }; _before.value = null
            true
        }
        if (done) { Diag.log("tv", "last change of the channel lists undone"); onChannelsChanged?.invoke() }
        return done
    }

    suspend fun remove(id: String) {
        ready.await()
        lock.withLock { change(_lists.value.filterNot { it.id == id }, _prefs.value) }
        onChannelsChanged?.invoke()
    }

    /** For a backup file, and only when its box was ticked: the playlists with their links. */
    fun exportLists(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvLists.serializer(), TvLists(_lists.value, TvLists.NOW))
    fun exportPrefs(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvPrefs.serializer(), _prefs.value)
    fun readLists(e: kotlinx.serialization.json.JsonElement): TvLists = json.decodeFromJsonElement(TvLists.serializer(), e)
    fun readPrefs(e: kotlinx.serialization.json.JsonElement): TvPrefs = json.decodeFromJsonElement(TvPrefs.serializer(), e)

    /** Puts back what a backup held; playlists only when it had them. */
    suspend fun replace(p: TvPrefs?, l: TvLists?) {
        ready.await()
        lock.withLock {
            if (l != null) { val now = if (l.version >= TvLists.NOW) l else withContext(Dispatchers.Default) { modern(l) }; write(listFile, TvLists.serializer(), now); _lists.value = now.lists; withContext(Dispatchers.IO) { beforeFile.delete() }; _before.value = null }
            if (p != null) { write(prefsFile, TvPrefs.serializer(), p); _prefs.value = p }
        }
        if (l != null) onChannelsChanged?.invoke()
    }

    // ---------------------------------------------------------------- your choices

    fun edit(block: (TvPrefs) -> TvPrefs) {
        scope.launch {
            ready.await()
            lock.withLock {
                val next = block(_prefs.value)
                if (next == _prefs.value) return@withLock
                _prefs.value = next
                runCatching { write(prefsFile, TvPrefs.serializer(), next) }.onFailure { Diag.log("tv", "couldn't save TV settings: ${it.javaClass.simpleName}") }
            }
        }
    }

    fun toggleFavorite(id: String) = edit { p -> p.copy(favorites = if (id in p.favorites) p.favorites - id else p.favorites + id) }
    fun setHidden(id: String, on: Boolean) = edit { p -> p.copy(hidden = if (on) p.hidden + id else p.hidden - id) }
    fun showAllHidden() = edit { it.copy(hidden = emptySet()) }
    /** Your own word on where a channel belongs (null: the list's). */
    fun place(id: String, country: String?, category: String?, language: String?) = remember(id) { it.copy(country = country, category = category, language = language) }
    fun renameGroup(group: String, name: String) = edit { p -> p.copy(groupNames = if (name.isBlank() || name.trim() == group) p.groupNames - group else p.groupNames + (group to name.trim())) }
    fun memory(id: String): ChannelMemory = _prefs.value.channels[id] ?: ChannelMemory()
    fun remember(id: String, block: (ChannelMemory) -> ChannelMemory) = edit { p -> p.copy(channels = p.channels + (id to block(p.channels[id] ?: ChannelMemory()))) }
    fun watched(id: String) = edit { p -> p.copy(last = id, recent = (listOf(id) + (p.recent - id)).take(20)) }

    /** Moves a channel up (-1) or down (+1) among the channels of its country and category, of your favorites, or of the whole list. */
    fun move(id: String, delta: Int, favorites: Boolean, wholeList: Boolean = false) = edit { p ->
        if (favorites) p.copy(favorites = moved(p.favorites, p.favorites, id, delta))
        else {
            val every = visible(all.value, p.copy(hidden = emptySet()))
            val me = every.firstOrNull { it.id == id } ?: return@edit p
            val among = if (wholeList) every else every.filter { it.country == me.country && it.category == me.category && (it.id == id || it.id !in p.hidden) }
            p.copy(order = moved(every.map { it.id }, among.map { it.id }, id, delta))
        }
    }

    companion object {
        private const val MAX_LIST_BYTES = 20 * 1024 * 1024

        /** Channels of all lists together. Ids are given once, when a list is added: never here. */
        fun merge(lists: List<TvList>): List<TvChannel> = lists.flatMap { it.channels }.distinctBy { it.id }

        private val ChannelMemory.placed get() = country != null || category != null || language != null

        /** The channels with your own words on where they belong. */
        fun corrected(all: List<TvChannel>, own: Map<String, ChannelMemory>): List<TvChannel> = if (own.isEmpty()) all else all.map { c ->
            val m = own[c.id] ?: return@map c
            c.copy(country = if (m.country != null) m.country.ifEmpty { null } else c.country, category = if (m.category != null) m.category.ifEmpty { null } else c.category, sub = if (m.category != null) null else c.sub, languages = m.language?.let { listOf(it) } ?: c.languages)
        }

        fun visible(all: List<TvChannel>, p: TvPrefs): List<TvChannel> = visible(all, p.hidden, p.order, p.showBackups)

        fun visible(all: List<TvChannel>, hidden: Set<String>, order: List<String>, backups: Boolean): List<TvChannel> {
            val shown = all.filter { it.id !in hidden && (it.backupOf == null || backups) }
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
