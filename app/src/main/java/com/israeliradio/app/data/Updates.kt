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
import kotlinx.coroutines.sync.Mutex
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
    /** One download at a time (a second tap while downloading does nothing). */
    private val busy = Mutex()
    /** The installer is waiting for "allow installing updates" to be switched on. */
    @Volatile private var waitingForPermission = false

    init {
        // A newer version already downloaded or found earlier (e.g. before the app was closed).
        val code = prefs.getInt("found_code", 0)
        if (code > BuildConfig.VERSION_CODE) {
            val r = Release(
                prefs.getString("found_name", "") ?: "", code, prefs.getString("found_url", "") ?: "",
                prefs.getLong("found_size", 0L), "",
            )
            val file = File(dir, "OnAir-${r.versionName}.apk")
            _state.value = if (file.exists() && file.length() > 0) State.Ready(r, file) else if (r.apkUrl.isNotEmpty()) State.Available(r) else State.Idle
        }
    }

    /** Checks at most once a day on its own (call on app start). */
    suspend fun checkIfDue() {
        if (System.currentTimeMillis() - prefs.getLong("checked", 0L) < 24 * 3600_000L) return
        if (_state.value is State.Downloading) return
        check()
    }

    suspend fun check(): State {
        if (_state.value is State.Downloading) return _state.value
        val ready = _state.value as? State.Ready
        _state.value = State.Checking
        val result = runCatching { latest() }.fold(
            onSuccess = { r -> if (r != null && r.versionCode > BuildConfig.VERSION_CODE) State.Available(r) else State.UpToDate },
            onFailure = { State.Failed(it.message ?: "error") },
        )
        if (result !is State.Failed) prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
        if (result is State.Available) prefs.edit()
            .putInt("found_code", result.release.versionCode).putString("found_name", result.release.versionName)
            .putString("found_url", result.release.apkUrl).putLong("found_size", result.release.sizeBytes).apply()
        com.israeliradio.app.Diag.log("update", "check: $result")
        // An update already downloaded stays ready unless a newer one appeared meanwhile.
        if (ready != null && !(result is State.Available && result.release.versionCode > ready.release.versionCode)) {
            _state.value = ready
            return ready
        }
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
        val notes = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        // The build writes the exact versionCode into the release notes; older releases are read from their name.
        val code = codeFromNotes(notes) ?: versionCodeOf(name) ?: return@withContext null
        val asset = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == "OnAir.apk" }
            ?: return@withContext null
        Release(
            versionName = name,
            versionCode = code,
            apkUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@withContext null,
            sizeBytes = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            notes = notes,
        )
    }

    /** Downloads the new version, then opens Android's installer. */
    suspend fun downloadAndInstall(r: Release) {
        if (!busy.tryLock()) return
        try {
            (_state.value as? State.Ready)?.takeIf { it.release.versionCode == r.versionCode && it.file.exists() }?.let {
                install(it.file); return
            }
            _state.value = State.Downloading(r, 0f)
            val file = runCatching { download(r).also { checkApk(it, r) } }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                com.israeliradio.app.Diag.log("update", "download failed: ${it.message}")
                runCatching { dir.listFiles()?.forEach { f -> f.delete() } }
                _state.value = State.Failed(it.message ?: "download failed"); return
            }
            _state.value = State.Ready(r, file)
            install(file)
        } finally {
            busy.unlock()
        }
    }

    /**
     * Makes sure the download really is the next OnAir: same app, the version the release
     * promised, and signed with the same key as the installed app (Android would refuse it
     * anyway, but this gives a clear message instead of a failed install).
     */
    private fun checkApk(file: File, r: Release) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.path, flags) ?: throw IOException("not an app file")
        if (info.packageName != context.packageName) throw IOException("a different app")
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code <= BuildConfig.VERSION_CODE) throw IOException("not newer than this version")
        if (code != r.versionCode.toLong()) throw IOException("unexpected version $code")
        if (Build.VERSION.SDK_INT >= 28) {
            val mine = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }?.toSet()
            val theirs = info.signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }?.toSet()
            if (mine != null && theirs != null && mine != theirs) throw IOException("signed with a different key")
        }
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
        if (!file.exists()) { _state.value = State.Failed("the download is gone; check again"); return }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                // Coming back from that setting continues the install (see [resumeIfWaiting]).
                waitingForPermission = true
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
        } catch (e: Exception) {
            com.israeliradio.app.Diag.log("update", "installer: ${e.message}")
            _state.value = State.Failed(e.message ?: "couldn't open the installer")
        }
    }

    /** Called when the app comes back to the screen: continue an install that waited for permission. */
    fun resumeIfWaiting() {
        if (!waitingForPermission) return
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) return
        waitingForPermission = false
        (_state.value as? State.Ready)?.let { install(it.file) }
    }

    companion object {
        /** "2.0.7" → 107 (matches the build's versionCode); older "1.0.N" → N; anything else → null. */
        fun versionCodeOf(name: String): Int? {
            val m = Regex("^([12])\\.0\\.(\\d{1,6})$").matchEntire(name.trim()) ?: return null
            val n = m.groupValues[2].toInt()
            return if (m.groupValues[1] == "2") n + 100 else n
        }

        /** The "versionCode: 123" line the build writes into each release's notes. */
        fun codeFromNotes(notes: String): Int? =
            // The build writes its line last (a commit message above it can't override it).
            Regex("(?im)^versionCode:\\s*(\\d{1,9})\\s*$").findAll(notes).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
    }
}
