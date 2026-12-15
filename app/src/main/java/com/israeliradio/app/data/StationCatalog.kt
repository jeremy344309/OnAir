package com.israeliradio.app.data

import android.content.Context
import kotlinx.serialization.json.Json

/** The curated built-in station list: assets/stations.json, or a newer copy from the app's repository. */
class StationCatalog(private val file: StationCatalogFile) {
    val stations: List<Station> = file.stations
    private val byId = stations.associateBy { it.id }

    fun byId(id: String): Station? = byId[id]

    fun defaultFavorites(): List<Station> = file.defaultFavorites.mapNotNull { byId[it] }

    fun withSchedule(): List<Station> = stations.filter { it.schedule != null || it.live != null }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): StationCatalog =
            StationCatalog(json.decodeFromString(StationCatalogFile.serializer(), text))

        private fun bundled(context: Context): StationCatalogFile =
            json.decodeFromString(StationCatalogFile.serializer(), context.assets.open("stations.json").bufferedReader().use { it.readText() })

        private fun onlineFile(context: Context) = java.io.File(context.filesDir, ONLINE_FILE)

        /**
         * The station list: the copy inside the app, or a newer one downloaded from the app's
         * repository (see [refreshOnline]) when that one is valid.
         */
        fun load(context: Context): StationCatalog {
            val inApp = bundled(context)
            // A list downloaded for an older version of the app is dropped once the app is updated:
            // the new version's own list is at least as new.
            val forCode = context.getSharedPreferences("stations_online", Context.MODE_PRIVATE).getInt("for_code", -1)
            if (forCode != com.israeliradio.app.BuildConfig.VERSION_CODE) {
                runCatching { onlineFile(context).delete() }
                return StationCatalog(inApp)
            }
            val online = runCatching {
                onlineFile(context).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(StationCatalogFile.serializer(), it) }
            }.getOrNull()
            if (online != null && isUsable(online, inApp)) {
                com.israeliradio.app.Diag.log("stations", "using the online station list (version ${online.version}, ${online.stations.size} stations)")
                return StationCatalog(online)
            }
            return StationCatalog(inApp)
        }

        /**
         * A downloaded list is used only if it's at least as new as the app's own, still has most
         * of the app's stations, and every built-in station has a stream link: a broken or
         * half-written file can never replace the working list.
         */
        fun isUsable(online: StationCatalogFile, inApp: StationCatalogFile): Boolean {
            if (online.version < inApp.version) return false
            val ids = online.stations.map { it.id }
            if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) return false
            val known = inApp.stations.map { it.id }.toSet()
            if (ids.count { it in known } < (known.size * 0.8).toInt().coerceAtLeast(1)) return false
            return online.stations.filter { it.builtIn }.all { st ->
                st.name.isNotBlank() && st.streams.isNotEmpty() && st.streams.all { it.startsWith("https://") || it.startsWith("http://") }
            }
        }

        /**
         * Once a day: downloads the station list from the app's repository, so a station whose link
         * changed can be fixed without a new app version. A valid new list is used from the next
         * start; one identical to the app's own copy is simply not kept.
         */
        suspend fun refreshOnline(context: Context, http: okhttp3.OkHttpClient) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val prefs = context.getSharedPreferences("stations_online", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - prefs.getLong("checked", 0L) < 24 * 3600_000L) return@withContext
            val url = "https://raw.githubusercontent.com/${com.israeliradio.app.BuildConfig.GITHUB_REPO}/main/app/src/main/assets/stations.json"
            val text = runCatching {
                http.newBuilder().callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
                    .newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        val body = r.body ?: throw java.io.IOException("empty")
                        if (body.contentLength() > 2_000_000) throw java.io.IOException("too big")
                        body.string().also { if (it.length > 2_000_000) throw java.io.IOException("too big") }
                    }
            }.getOrElse { com.israeliradio.app.Diag.log("stations", "online list: couldn't check ($it)"); return@withContext }
            prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            val online = runCatching { json.decodeFromString(StationCatalogFile.serializer(), text) }.getOrNull()
            val inApp = bundled(context)
            val file = onlineFile(context)
            when {
                online == null || !isUsable(online, inApp) -> com.israeliradio.app.Diag.log("stations", "online list: not usable, ignored")
                online == inApp -> { file.delete(); com.israeliradio.app.Diag.log("stations", "online list: same as the app's") }
                else -> runCatching {
                    val tmp = java.io.File(file.path + ".tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                    prefs.edit().putInt("for_code", com.israeliradio.app.BuildConfig.VERSION_CODE).apply()
                    com.israeliradio.app.Diag.log("stations", "online list: newer list saved (${online.stations.size} stations), used from the next start")
                }
            }
        }

        const val ONLINE_FILE = "stations_online.json"
    }
}
