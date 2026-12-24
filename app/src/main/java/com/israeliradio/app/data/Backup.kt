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
class Backup(private val context: Context, private val user: UserRepository, private val podcasts: PodcastRepository, private val tv: com.israeliradio.app.tv.TvRepository) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    /** What a backup file holds (already checked), shown before restoring. */
    class Contents(
        val createdAt: String,
        val appVersion: String,
        val settings: JsonArray,
        val podcasts: JsonObject?,
        internal val checked: List<UserRepository.SettingEntry>,
        internal val podcastState: PodcastState?,
        internal val tvPrefs: com.israeliradio.app.tv.TvPrefs? = null,
        internal val tvLists: com.israeliradio.app.tv.TvLists? = null,
    ) {
        /** TV channels the file holds (0 when its links were left out). */
        val tvChannels: Int get() = tvLists?.lists?.sumOf { l -> l.channels.count { it.backupOf == null } } ?: 0
        private val state: UserState? by lazy { UserRepository.backupState(checked) }
        /** Settings that will be restored (one this version doesn't know is kept if readable, left out if not). */
        val checkedCount: Int get() = checked.size
        val favorites: Int get() = state?.favorites?.size ?: 0
        val myStations: Int get() = state?.myStreams?.size ?: 0
        val savedSongs: Int get() = state?.savedSongs?.size ?: 0
        val podcastCount: Int get() = podcastState?.subscriptions?.size ?: 0
    }

    /** @param withTvLinks also the TV channel lists with their links (they can hold private keys: only when asked for) */
    suspend fun write(uri: Uri, withTvLinks: Boolean = false) = withContext(Dispatchers.IO) {
        val doc = document(withTvLinks)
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
        contentsOf(text)
    }

    /** Reads and checks the text of a backup file, podcasts included (nothing is changed yet). */
    fun contentsOf(text: String): Contents {
        val c = parse(text)
        // Everything is checked now, before the listener is asked to confirm.
        val pods = c.podcasts?.let { p -> runCatching { podcasts.decodeState(p) }.getOrElse { throw IOException("damaged backup (podcasts)") } }
        val root = Json.parseToJsonElement(text) as JsonObject
        val tvPrefs = root["tv"]?.let { runCatching { tv.readPrefs(it) }.getOrElse { throw IOException("damaged backup (TV)") } }
        val tvLists = root["tvLists"]?.let { runCatching { tv.readLists(it) }.getOrElse { throw IOException("damaged backup (TV channels)") } }
        return Contents(c.createdAt, c.appVersion, c.settings, c.podcasts, c.checked, pods, tvPrefs, tvLists)
    }

    /** The backup file's text for the current data (what [write] saves). */
    suspend fun text(withTvLinks: Boolean = false): String = json.encodeToString(JsonObject.serializer(), document(withTvLinks))

    private suspend fun document(withTvLinks: Boolean): JsonObject = buildJsonObject {
        put("app", JsonPrimitive("OnAir"))
        put("format", JsonPrimitive(FORMAT))
        put("createdAt", JsonPrimitive(java.time.LocalDateTime.now().withNano(0).toString()))
        put("appVersion", JsonPrimitive(BuildConfig.VERSION_NAME))
        put("settings", user.exportSettings())
        put("podcasts", podcasts.exportState())
        tv.awaitLoaded()
        put("tv", tv.exportPrefs())
        if (withTvLinks) put("tvLists", tv.exportLists())
    }

    private val journal get() = java.io.File(context.filesDir, "restore_journal.json")

    /**
     * Replaces the app's settings and podcasts with the backup's: both or neither. The current
     * data is kept in a journal until both are saved; if anything fails (or the app is closed
     * half-way) the old data is put back. Not cancelled by leaving the screen.
     */
    suspend fun restore(c: Contents) = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        val oldSettings = user.exportSettings()
        val oldPodcasts = podcasts.exportState()
        val j = buildJsonObject { put("settings", oldSettings); put("podcasts", oldPodcasts) }
        val tmp = java.io.File(journal.path + ".tmp")
        tmp.writeText(json.encodeToString(JsonObject.serializer(), j))
        if (!tmp.renameTo(journal)) throw IOException("couldn't prepare the restore")
        val oldTv = tv.exportPrefs() to tv.exportLists()
        try {
            user.importSettings(c.settings)
            c.podcastState?.let { podcasts.replaceState(it) }
            if (c.tvPrefs != null || c.tvLists != null) tv.replace(c.tvPrefs, c.tvLists)
        } catch (e: Throwable) {
            com.israeliradio.app.Diag.log("backup", "restore failed, putting the old data back: $e")
            if (c.tvPrefs != null || c.tvLists != null) runCatching { tv.replace(tv.readPrefs(oldTv.first), tv.readLists(oldTv.second)) }
            rollBack()
            throw IOException("couldn't restore: nothing was changed")
        }
        journal.delete()
        com.israeliradio.app.Diag.log("backup", "restored a backup from ${c.createdAt}")
    }

    /** After a restore that didn't finish (the app was closed): put the old data back. Call at startup. */
    suspend fun recoverIfInterrupted() = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
        if (!journal.exists()) return@withContext
        com.israeliradio.app.Diag.log("backup", "a restore didn't finish: putting the old data back")
        runCatching { rollBack() }.onFailure { com.israeliradio.app.Diag.log("backup", "couldn't roll back: $it") }
    }

    private suspend fun rollBack() {
        val j = Json.parseToJsonElement(journal.readText()) as JsonObject
        (j["settings"] as? JsonArray)?.let { user.importSettings(it, lenient = true) }
        (j["podcasts"] as? JsonObject)?.let { podcasts.replaceState(podcasts.decodeState(it)) }
        journal.delete()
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
            val checked = UserRepository.checkSettings(settings)
            val pods = o["podcasts"]
            if (pods != null && pods !is JsonObject && pods !is kotlinx.serialization.json.JsonNull) throw IOException("damaged backup (podcasts)")
            return Contents(
                createdAt = (o["createdAt"] as? JsonPrimitive)?.content.orEmpty(),
                appVersion = (o["appVersion"] as? JsonPrimitive)?.content.orEmpty(),
                settings = settings,
                podcasts = pods as? JsonObject,
                checked = checked,
                podcastState = null,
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
