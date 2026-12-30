package com.israeliradio.app.web

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Your lists of web pages: only on this device. They are in no backup, no problem report, and not among
 * the ordinary TV channels. ([dir] is a folder that Android's own backup leaves out.)
 */
class WebStore(private val dir: File, scope: CoroutineScope) {
    @Serializable private data class Saved(val lists: List<WebList> = emptyList(), val version: Int = 1)

    private val json = Json { ignoreUnknownKeys = true }
    private val file = File(dir, "web_channels.json")
    private val lock = Mutex()
    private val _lists = MutableStateFlow<List<WebList>?>(null)
    /** Null until they were read. */
    val lists: StateFlow<List<WebList>?> = _lists
    /** The file was damaged: its lists are gone (it is kept beside the new one). */
    val lost = MutableStateFlow(false)
    /** It couldn't be read just now: nothing is written over it. */
    @Volatile private var unread = false
    private val ready = scope.launch(Dispatchers.IO) { _lists.value = load() }

    private fun load(): List<WebList> {
        if (!file.exists()) return emptyList()
        val text = runCatching { file.readText() }.getOrElse { unread = true; return emptyList() }
        return runCatching { json.decodeFromString(Saved.serializer(), text).lists }.getOrElse { runCatching { file.renameTo(File(dir, "web_channels.bad")) }; lost.value = true; emptyList() }
    }

    private suspend fun change(block: (List<WebList>) -> List<WebList>) = lock.withLock {
        ready.join(); if (unread) throw java.io.IOException("lists unread")
        withContext(Dispatchers.IO) {
            val next = block(_lists.value.orEmpty())
            // Written beside it first: a full or failing disk leaves the old lists as they are.
            val part = File(dir, "web_channels.part")
            part.outputStream().use { o -> o.write(json.encodeToString(Saved.serializer(), Saved(next)).toByteArray()); o.fd.sync() }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            _lists.value = next; lost.value = false
        }
    }

    /** The list and the channel with this id. */
    fun find(id: String?): Pair<WebList, WebChannel>? = _lists.value.orEmpty().firstNotNullOfOrNull { l -> l.channels.firstOrNull { it.id == id }?.let { l to it } }

    /** Saves a file that was read: in the place of the list [replace], or as a new one. Pages that were there keep their id. */
    suspend fun save(f: WebFile, name: String, replace: String?) = change { all ->
        val old = all.firstOrNull { it.id == replace }
        val ids = old?.channels.orEmpty().associate { it.url to it.id }
        // (What you allowed for the old list goes: the new file may lead elsewhere, and is asked about again.)
        val next = WebList(old?.id ?: newId(), if (old != null) old.name else free(name, all), f.sites, f.channels.map { it.copy(id = ids[it.url] ?: it.id) })
        if (old != null) all.map { if (it.id == old.id) next else it } else all + next
    }

    /** One more page; into [list], or a new list called [name] when it is null. False: it is there already, or the list is full. */
    suspend fun add(title: String, url: String, list: String?, name: String): Boolean {
        var done = false
        change { all ->
            val c = WebChannel(newId(), title, url); val to = all.firstOrNull { it.id == list }
            if (to == null) { done = true; all + WebList(newId(), free(name, all), emptyList(), listOf(c)) }
            else if (to.channels.any { it.url == url } || to.channels.size >= WebRules.MAX_CHANNELS) all
            else { done = true; all.map { if (it.id == to.id) it.copy(channels = it.channels + c) else it } }
        }
        return done
    }

    /** [site] may be used by this list from now on. */
    suspend fun allow(list: String, site: String) = change { all -> all.map { if (it.id != list || site in it.players || it.players.size >= WebRules.MAX_PLAYERS || WebRules.site(site) == null) it else it.copy(players = it.players + site) } }
    suspend fun disallow(list: String, site: String) = change { all -> all.map { if (it.id == list) it.copy(players = it.players - site) else it } }
    suspend fun removeChannel(id: String) = change { all -> all.map { l -> l.copy(channels = l.channels.filter { it.id != id }) }.filter { it.channels.isNotEmpty() } }
    suspend fun removeList(id: String) = change { all -> all.filter { it.id != id } }

    private fun free(name: String, all: List<WebList>): String { val n = name.trim().take(60).ifEmpty { "Web" }; if (all.none { it.name == n }) return n; var i = 2; while (all.any { it.name == "$n $i" }) i++; return "$n $i" }

    companion object {
        fun newId(): String = "web:" + UUID.randomUUID().toString().take(13)

        /** Reads no more than a list may hold. */
        fun read(s: InputStream): WebFile {
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
            while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > WebRules.MAX_BYTES) throw WebProblem(WebProblem.Kind.TOO_BIG) }
            return WebRules.read(WebRules.text(out.toByteArray()), ::newId)
        }
    }
}
