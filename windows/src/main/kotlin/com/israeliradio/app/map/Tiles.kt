package com.israeliradio.app.map

import com.israeliradio.app.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The map's tiles, from OpenFreeMap (free, made from OpenStreetMap), kept on the computer for the next time. [changed]: a tile arrived. */
class Tiles(http: OkHttpClient, folder: File, private val agent: String, private val language: String, private val changed: () -> Unit) {
    private val client = http.newBuilder().cache(Cache(folder, 150L shl 20)).build(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO); private val doors = Semaphore(8)
    private val ready = object : LinkedHashMap<Long, Tile>(256, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Tile>) = size > 220 }
    private val asked = ConcurrentHashMap<Long, Long>(); @Volatile private var link: String? = null; @Volatile private var linkAt = 0L; @Volatile private var wanted: Set<Long> = emptySet(); private var said = false
    companion object { const val DEEPEST = 14; fun key(z: Int, x: Int, y: Int): Long = (z.toLong() shl 48) or (x.toLong() shl 24) or y.toLong() }
    fun get(z: Int, x: Int, y: Int): Tile? = synchronized(ready) { ready[key(z, x, y)] }
    /** What the screen needs now; tiles that nobody waits for any more aren't fetched. */
    fun want(l: List<Triple<Int, Int, Int>>) {
        wanted = l.map { key(it.first, it.second, it.third) }.toSet()
        for ((z, x, y) in l) { val k = key(z, x, y); if (get(z, x, y) != null) continue; val now = System.currentTimeMillis(); val before = asked[k]; if (before != null && now - before < 20_000) continue; asked[k] = now
            scope.launch { doors.withPermit { if (k !in wanted) { asked.remove(k); return@withPermit }; runCatching { fetch(z, x, y) }.onSuccess { t -> if (t != null) { synchronized(ready) { ready[k] = t }; asked.remove(k); changed() } }.onFailure { if (!said) { said = true; Diag.log("map", "a tile didn't come: ${it.javaClass.simpleName} ${it.message?.take(80)}") } } } } }
    }
    private fun ask(url: String): ByteArray? = client.newCall(Request.Builder().url(url).header("User-Agent", agent).build()).execute().use { r -> if (r.code == 204 || r.code == 404) ByteArray(0) else if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}") else r.body?.bytes() }
    @Synchronized private fun address(): String { link?.let { return it }; if (System.currentTimeMillis() - linkAt < 10_000) throw java.io.IOException("no map address"); linkAt = System.currentTimeMillis(); val t = ask("https://tiles.openfreemap.org/planet")!!.decodeToString(); return Json.parseToJsonElement(t).jsonObject["tiles"]!!.jsonArray[0].jsonPrimitive.content.also { require(it.startsWith("https://tiles.openfreemap.org/")); link = it } }
    private fun fetch(z: Int, x: Int, y: Int): Tile? { val b = ask(address().replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")) ?: return null; return VectorTile.read(b, z, x, y, language) }
    fun close() { scope.cancel(); runCatching { client.cache?.close() } }
}
