package com.israeliradio.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Station lists saved on the phone, so Home and Browse open with stations in them instead of empty rows. */
class ListStore(private val dir: File) {
    @Serializable
    data class Saved(val at: Long, val stations: List<Station>)

    private val json = Json { ignoreUnknownKeys = true }

    private fun file(key: String) = File(dir, key.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(80) + "_" + key.hashCode().toUInt().toString(16) + ".json")

    suspend fun read(key: String): Saved? = withContext(Dispatchers.IO) {
        runCatching {
            file(key).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(Saved.serializer(), it) }
        }.getOrNull()?.takeIf { it.stations.isNotEmpty() && it.at <= System.currentTimeMillis() + 60_000 }
    }

    suspend fun write(key: String, stations: List<Station>) = withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val f = file(key)
            val tmp = File(dir, f.name + "." + System.nanoTime() + ".tmp")
            tmp.writeText(json.encodeToString(Saved.serializer(), Saved(System.currentTimeMillis(), stations)))
            if (!tmp.renameTo(f)) tmp.delete()
            // "For you" lists change name with the favorites: keep the newest 40 files.
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(40)?.forEach { it.delete() }
        }
        Unit
    }
}
