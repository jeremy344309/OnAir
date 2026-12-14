package com.israeliradio.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.israeliradio.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Checks the app's public GitHub releases for a newer version, downloads it and opens Android's
 * installer. (Needs the repository to be public; a private one simply reports "couldn't check".)
 */
class Updates(private val context: Context, private val http: OkHttpClient) {

    data class Release(val versionName: String, val versionCode: Int, val apkUrl: String, val sizeBytes: Long, val notes: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val fraction: Float) : State
        data class Ready(val release: Release, val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir = File(context.cacheDir, "updates")

    /** Checks at most once a day on its own (call on app start). */
    suspend fun checkIfDue() {
        if (System.currentTimeMillis() - prefs.getLong("checked", 0L) < 24 * 3600_000L) return
        check()
    }

    suspend fun check(): State {
        _state.value = State.Checking
        val result = runCatching { latest() }.fold(
            onSuccess = { r -> if (r != null && r.versionCode > BuildConfig.VERSION_CODE) State.Available(r) else State.UpToDate },
            onFailure = { State.Failed(it.message ?: "error") },
        )
        if (result !is State.Failed) prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
        com.israeliradio.app.Diag.log("update", "check: $result")
        _state.value = result
        return result
    }

    private suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        val text = http.newCall(req).execute().use { r ->
            if (r.code == 404) throw IOException("no public releases")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.string() ?: throw IOException("empty")
        }
        val o = Json.parseToJsonElement(text) as JsonObject
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val name = tag.removePrefix("v")
        val code = versionCodeOf(name) ?: return@withContext null
        val asset = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == "OnAir.apk" }
            ?: (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true }
            ?: return@withContext null
        Release(
            versionName = name,
            versionCode = code,
            apkUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@withContext null,
            sizeBytes = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            notes = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /** Downloads the new version, then opens Android's installer. */
    suspend fun downloadAndInstall(r: Release) {
        val file = runCatching { download(r) }.getOrElse {
            _state.value = State.Failed(it.message ?: "download failed"); return
        }
        _state.value = State.Ready(r, file)
        install(file)
    }

    private suspend fun download(r: Release): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "OnAir-${r.versionName}.apk")
        val part = File(dir, out.name + ".part")
        http.newCall(Request.Builder().url(r.apkUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty")
            val total = body.contentLength().takeIf { it > 0 } ?: r.sizeBytes
            body.byteStream().use { input ->
                part.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastShown = 0f
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val f = (done.toFloat() / total).coerceIn(0f, 1f)
                            if (f - lastShown >= 0.02f) { lastShown = f; _state.value = State.Downloading(r, f) }
                        }
                    }
                }
            }
            if (r.sizeBytes > 0 && part.length() != r.sizeBytes) throw IOException("incomplete download")
        }
        if (!part.renameTo(out)) throw IOException("couldn't save")
        out
    }

    /** Opens Android's installer (first, if needed, the setting that lets this app install updates). */
    fun install(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".reports", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    companion object {
        /** "2.0.7" → 107 (matches the build's versionCode); older "1.0.N" → N. */
        fun versionCodeOf(name: String): Int? {
            val parts = name.split('.')
            val n = parts.getOrNull(2)?.toIntOrNull() ?: return null
            return when (parts[0]) { "2" -> n + 100; "1" -> n; else -> null }
        }
    }
}
