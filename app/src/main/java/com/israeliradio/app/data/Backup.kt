package com.israeliradio.app.data

import android.content.Context
import android.net.Uri
import com.israeliradio.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException

/**
 * Backup file (Settings → Backup): favorites, your own stations, recently played, settings,
 * equalizer, saved songs (everything in the app's settings store) and podcasts (subscriptions
 * and progress), as one JSON file the user saves wherever they like (Drive, Downloads…).
 * Recordings, caches and logs are not included.
 */
class Backup(private val context: Context, private val user: UserRepository, private val podcasts: PodcastRepository) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    /** What a backup file holds, shown before restoring. */
    data class Contents(val createdAt: String, val appVersion: String, val settings: JsonArray, val podcasts: JsonObject?) {
        // Favorites, your stations and saved songs live in one saved item ("state_json").
        private val state: JsonObject? by lazy {
            val item = settings.firstOrNull { ((it as? JsonObject)?.get("k") as? JsonPrimitive)?.content == "state_json" } as? JsonObject
            (item?.get("v") as? JsonPrimitive)?.content?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        }
        val favorites: Int get() = (state?.get("favorites") as? JsonArray)?.size ?: 0
        val myStations: Int get() = (state?.get("myStreams") as? JsonArray)?.size ?: 0
        val savedSongs: Int get() = (state?.get("savedSongs") as? JsonArray)?.size ?: 0
        val podcastCount: Int get() = (podcasts?.get("subscriptions") as? JsonArray)?.size ?: 0
    }

    suspend fun write(uri: Uri) = withContext(Dispatchers.IO) {
        val doc = buildJsonObject {
            put("app", JsonPrimitive("OnAir"))
            put("format", JsonPrimitive(FORMAT))
            put("createdAt", JsonPrimitive(java.time.LocalDateTime.now().withNano(0).toString()))
            put("appVersion", JsonPrimitive(BuildConfig.VERSION_NAME))
            put("settings", user.exportSettings())
            put("podcasts", podcasts.exportState())
        }
        // Some storage apps (e.g. Drive) don't accept "wt"; the file was just created, so "w" is the same.
        val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("couldn't open the file")
        out.bufferedWriter().use { it.write(json.encodeToString(JsonObject.serializer(), doc)) }
        com.israeliradio.app.Diag.log("backup", "saved a backup")
    }

    /** Reads and checks a backup file (nothing is changed yet). */
    suspend fun read(uri: Uri): Contents = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(MAX_BYTES + 1)
            if (bytes.size > MAX_BYTES) throw IOException("this file is too big to be an OnAir backup")
            String(bytes, Charsets.UTF_8)
        } ?: throw IOException("couldn't open the file")
        parse(text)
    }

    /** Replaces the app's settings and podcasts with the backup's. */
    suspend fun restore(c: Contents) {
        // Read the podcasts part first: a damaged backup is refused before anything changes.
        val pods = c.podcasts?.let { podcasts.decodeState(it) }
        user.importSettings(c.settings)
        pods?.let { podcasts.replaceState(it) }
        com.israeliradio.app.Diag.log("backup", "restored a backup from ${c.createdAt}")
    }

    companion object {
        const val FORMAT = 1
        private const val MAX_BYTES = 20_000_000

        /** Checks the file is an OnAir backup this version understands. */
        fun parse(text: String): Contents {
            val o = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
                ?: throw IOException("not an OnAir backup file")
            if ((o["app"] as? JsonPrimitive)?.content != "OnAir") throw IOException("not an OnAir backup file")
            val format = (o["format"] as? JsonPrimitive)?.content?.toIntOrNull() ?: throw IOException("not an OnAir backup file")
            if (format > FORMAT) throw IOException("made by a newer version of OnAir: update the app first")
            val settings = o["settings"] as? JsonArray ?: throw IOException("the backup has no settings")
            // Every item must be complete, so a damaged file is refused before anything changes.
            settings.forEach { e ->
                val i = e as? JsonObject ?: throw IOException("damaged backup")
                if (i["k"] !is JsonPrimitive || i["t"] !is JsonPrimitive || i["v"] == null) throw IOException("damaged backup")
            }
            return Contents(
                createdAt = (o["createdAt"] as? JsonPrimitive)?.content.orEmpty(),
                appVersion = (o["appVersion"] as? JsonPrimitive)?.content.orEmpty(),
                settings = settings,
                podcasts = o["podcasts"] as? JsonObject,
            )
        }

        private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (out.size() < n) {
                val r = read(buf, 0, minOf(buf.size, n - out.size()))
                if (r < 0) break
                out.write(buf, 0, r)
            }
            return out.toByteArray()
        }
    }
}
