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
    enum class Kind { NOT_A_LIST, NO_CHANNELS, NOT_REACHED, REFUSED, TOO_BIG }
}

/** What came out of adding or updating a playlist. */
data class ListResult(val channels: Int, val backups: Int, val skipped: Int, val guides: Int)

/**
 * Your TV channels: the playlists you added (from a file or a link) and what you chose for them.
 * The playlists hold private links, so they are kept where Android's own backup doesn't reach.
 */
class TvRepository(private val context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val dir = File(context.noBackupFilesDir, "tv").apply { mkdirs() }
    private val listFile = File(dir, "lists.json")
    private val prefsFile = File(context.filesDir, "tv_prefs.json")
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()

    private val _lists = MutableStateFlow<List<TvList>>(emptyList())
    val lists: StateFlow<List<TvList>> = _lists.asStateFlow()
    private val _prefs = MutableStateFlow(TvPrefs())
    val prefs: StateFlow<TvPrefs> = _prefs.asStateFlow()

    /** Every channel of every list, backups included, in the lists' order. */
    val all: StateFlow<List<TvChannel>> = MutableStateFlow<List<TvChannel>>(emptyList()).also { f ->
        scope.launch { _lists.collect { l -> f.value = merge(l) } }
    }

    /** The channels to show, in your order. */
    val channels: StateFlow<List<TvChannel>> = combine(all, _prefs) { a, p -> visible(a, p) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Set when the playlists changed: the guide is matched again. */
    var onChannelsChanged: (() -> Unit)? = null

    init {
        scope.launch(Dispatchers.IO) {
            read(listFile, TvLists.serializer())?.let { _lists.value = it.lists }
            read(prefsFile, TvPrefs.serializer())?.let { _prefs.value = it }
            ready.complete(Unit)
        }
    }

    suspend fun awaitLoaded() = ready.await()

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
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    // ---------------------------------------------------------------- playlists

    /** Adds a playlist file you picked. */
    suspend fun addFile(uri: Uri): ListResult {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifEmpty { null }
        val text = withContext(Dispatchers.IO) {
            val s = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: throw ListProblem(ListProblem.Kind.NOT_REACHED)
            s.use { readText(it) }
        }
        return add(text, name ?: "TV", null)
    }

    /** Adds the playlist behind [link], or brings the one added from it up to date. */
    suspend fun addLink(link: String): ListResult {
        val url = link.trim().let { if ("://" in it) it else "https://$it" }
        return add(download(url), nameOf(url), url)
    }

    /** Downloads a playlist added from a link again. The old one stays when that fails. */
    suspend fun update(id: String): ListResult? {
        val l = _lists.value.firstOrNull { it.id == id } ?: return null
        return add(download(l.url ?: return null), l.name, l.url)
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

    /** The one way in for a playlist's text, wherever it came from. Changes nothing when the text is no use. */
    suspend fun add(text: String, name: String, url: String?): ListResult {
        ready.await()
        val raw = withContext(Dispatchers.Default) { M3uReader.parse(text) }
        if (raw.channels.isEmpty()) throw ListProblem(if (text.contains("#EXTINF", true) || text.contains("#EXTM3U", true)) ListProblem.Kind.NO_CHANNELS else ListProblem.Kind.NOT_A_LIST)
        // A web page can hold lines that look like links; a playlist has more than that.
        if (!text.contains("#EXTINF", true) && text.contains("<html", true)) throw ListProblem(ListProblem.Kind.NOT_A_LIST)
        val channels = withContext(Dispatchers.Default) { M3uReader.channels(raw.channels) }
        lock.withLock {
            // The same link, or a file of the same name: the new one takes the old one's place.
            val old = _lists.value.indexOfFirst { if (url != null) it.url == url else it.url == null && it.name == name }
            val list = TvList(if (old >= 0) _lists.value[old].id else "l" + System.currentTimeMillis().toString(36), name, url, System.currentTimeMillis(), channels, raw.guides)
            val next = _lists.value.toMutableList().apply { if (old >= 0) set(old, list) else add(list) }
            write(listFile, TvLists.serializer(), TvLists(next))
            _lists.value = next
        }
        val backups = channels.count { it.backupOf != null }
        Diag.log("tv", "channel list ${if (url != null) "from a link" else "from a file"}: ${channels.size - backups} channels, $backups backups, ${raw.skipped} lines not usable, ${raw.guides.size} guides")
        onChannelsChanged?.invoke()
        return ListResult(channels.size - backups, backups, raw.skipped, raw.guides.size)
    }

    suspend fun remove(id: String) {
        ready.await()
        lock.withLock { val next = _lists.value.filterNot { it.id == id }; write(listFile, TvLists.serializer(), TvLists(next)); _lists.value = next }
        onChannelsChanged?.invoke()
    }

    /** For a backup file, and only when its box was ticked: the playlists with their links. */
    fun exportLists(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvLists.serializer(), TvLists(_lists.value))
    fun exportPrefs(): kotlinx.serialization.json.JsonElement = json.encodeToJsonElement(TvPrefs.serializer(), _prefs.value)
    fun readLists(e: kotlinx.serialization.json.JsonElement): TvLists = json.decodeFromJsonElement(TvLists.serializer(), e)
    fun readPrefs(e: kotlinx.serialization.json.JsonElement): TvPrefs = json.decodeFromJsonElement(TvPrefs.serializer(), e)

    /** Puts back what a backup held; playlists only when it had them. */
    suspend fun replace(p: TvPrefs?, l: TvLists?) {
        ready.await()
        lock.withLock {
            if (l != null) { write(listFile, TvLists.serializer(), l); _lists.value = l.lists }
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
    fun renameGroup(group: String, name: String) = edit { p -> p.copy(groupNames = if (name.isBlank() || name.trim() == group) p.groupNames - group else p.groupNames + (group to name.trim())) }
    fun memory(id: String): ChannelMemory = _prefs.value.channels[id] ?: ChannelMemory()
    fun remember(id: String, block: (ChannelMemory) -> ChannelMemory) = edit { p -> p.copy(channels = p.channels + (id to block(p.channels[id] ?: ChannelMemory()))) }
    fun watched(id: String) = edit { p -> p.copy(last = id, recent = (listOf(id) + (p.recent - id)).take(20)) }

    /** Moves a channel up (-1) or down (+1) among the channels of its group, of your favorites, or of the whole list. */
    fun move(id: String, delta: Int, favorites: Boolean, wholeList: Boolean = false) = edit { p ->
        if (favorites) p.copy(favorites = moved(p.favorites, p.favorites, id, delta))
        else {
            val every = visible(all.value, p.copy(hidden = emptySet()))
            val group = every.firstOrNull { it.id == id }?.group ?: return@edit p
            val among = if (wholeList) every else every.filter { it.group == group && (it.id == id || it.id !in p.hidden) }
            p.copy(order = moved(every.map { it.id }, among.map { it.id }, id, delta))
        }
    }

    companion object {
        private const val MAX_LIST_BYTES = 20 * 1024 * 1024

        /** Channels of all lists together; a channel that is in two lists keeps both, under its own id. */
        fun merge(lists: List<TvList>): List<TvChannel> {
            val seen = HashSet<String>()
            return lists.flatMap { l -> l.channels.map { c -> if (seen.add(c.id)) c else c.copy(id = c.id + "@" + l.id).also { seen.add(it.id) } } }
        }

        fun visible(all: List<TvChannel>, p: TvPrefs): List<TvChannel> {
            val shown = all.filter { it.id !in p.hidden && (it.backupOf == null || p.showBackups) }
            if (p.order.isEmpty()) return shown
            // Channels you never moved stay where the list has them, after the one before them.
            val place = p.order.withIndex().associate { it.value to it.index }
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
