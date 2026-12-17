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
                com.israeliradio.app.Diag.log("stations", "using updated station links (list version ${online.version})")
                return StationCatalog(overlay(online, inApp))
            }
            return StationCatalog(inApp)
        }

        private fun validLink(u: String) = (u.startsWith("https://") || u.startsWith("http://")) &&
            runCatching { java.net.URI(u).host }.getOrNull().let { !it.isNullOrBlank() && it.contains('.') }

        /**
         * A downloaded list is used only if it's at least as new as the app's own, still has most
         * of the app's stations (4 in 5), has no duplicate IDs, and every station in it has real
         * web links: a broken or half-written file can never replace the working list. Nothing in
         * the file itself (such as a "built-in" mark) can skip these checks.
         */
        fun isUsable(online: StationCatalogFile, inApp: StationCatalogFile): Boolean {
            if (online.version < inApp.version) return false
            val ids = online.stations.map { it.id }
            if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) return false
            val known = inApp.stations.map { it.id }.toSet()
            if (ids.count { it in known } * 5 < known.size * 4) return false
            return online.stations.all { st ->
                st.name.isNotBlank() && st.streams.isNotEmpty() && st.streams.all(::validLink) && st.lowStreams.all(::validLink)
            }
        }

        /**
         * The app's own list with only the stream links updated from the downloaded one, for the
         * stations the app already has (names, logos, schedules and the station set stay the app's).
         */
        fun overlay(online: StationCatalogFile, inApp: StationCatalogFile): StationCatalogFile {
            val byId = online.stations.associateBy { it.id }
            return inApp.copy(stations = inApp.stations.map { st ->
                val o = byId[st.id] ?: return@map st
                st.copy(streams = o.streams, lowStreams = o.lowStreams.ifEmpty { st.lowStreams })
            })
        }

        /**
         * Once a day: downloads the station list published with the app's latest release (the one
         * whose stream links passed the release checks), so a station whose link changed can be
         * fixed without installing a new version. A valid list is used from the next start.
         */
        suspend fun refreshOnline(context: Context, http: okhttp3.OkHttpClient) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val prefs = context.getSharedPreferences("stations_online", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - prefs.getLong("checked", 0L) < 24 * 3600_000L) return@withContext
            val url = "https://github.com/${com.israeliradio.app.BuildConfig.GITHUB_REPO}/releases/latest/download/stations.json"
            val limit = 2_000_000L
            val text = runCatching {
                http.newBuilder().callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
                    .newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        val src = (r.body ?: throw java.io.IOException("empty")).source()
                        // Never more than the limit in memory, however the answer is sent.
                        if (src.request(limit + 1)) throw java.io.IOException("too big")
                        src.buffer.readUtf8()
                    }
            }.getOrElse { com.israeliradio.app.Diag.log("stations", "online list: couldn't check ($it)"); return@withContext }
            prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            val online = runCatching { json.decodeFromString(StationCatalogFile.serializer(), text) }.getOrNull()
            val inApp = bundled(context)
            val file = onlineFile(context)
            val lastAccepted = prefs.getInt("accepted_version", 0)
            when {
                online == null || !isUsable(online, inApp) -> com.israeliradio.app.Diag.log("stations", "online list: not usable, ignored")
                online.version < lastAccepted -> com.israeliradio.app.Diag.log("stations", "online list: older than the one already used, ignored")
                overlay(online, inApp) == inApp -> { file.delete(); com.israeliradio.app.Diag.log("stations", "online list: same links as the app's") }
                else -> runCatching {
                    val tmp = java.io.File(file.path + ".tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw java.io.IOException("couldn't save") }
                    prefs.edit().putInt("for_code", com.israeliradio.app.BuildConfig.VERSION_CODE).putInt("accepted_version", online.version).apply()
                    com.israeliradio.app.Diag.log("stations", "online list: updated links saved (list version ${online.version}), used from the next start")
                }.onFailure { com.israeliradio.app.Diag.log("stations", "online list: $it") }
            }
        }

        const val ONLINE_FILE = "stations_online.json"
    }
}
