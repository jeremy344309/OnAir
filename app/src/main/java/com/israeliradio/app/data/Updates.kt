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
import kotlinx.coroutines.launch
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

    data class Release(val versionName: String, val versionCode: Int, val apkUrl: String, val sizeBytes: Long, /** what changed, for [News.inLanguage] */ val notes: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val fraction: Float) : State
        data class Ready(val release: Release, val file: File) : State
        data class Failed(val message: String, /** looking for a new version, not fetching it */ val checking: Boolean = false, /** what couldn't be fetched: it is still there */ val release: Release? = null) : State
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
        // (A downloaded file is checked again before it is used: see [downloadAndInstall].)
        val code = prefs.getInt("found_code", 0)
        if (code > BuildConfig.VERSION_CODE) {
            val r = Release(
                prefs.getString("found_name", "") ?: "", code, prefs.getString("found_url", "") ?: "",
                prefs.getLong("found_size", 0L), prefs.getString("found_notes", "") ?: "",
            )
            if (r.apkUrl.isNotEmpty()) _state.value = State.Available(r)
        } else {
            // This version is installed (or newer): the downloaded file is no longer needed.
            if (code != 0) prefs.edit().remove("found_code").remove("found_name").remove("found_url").remove("found_size").remove("found_notes").apply()
            runCatching { dir.listFiles()?.forEach { it.delete() } }
        }
    }

    /** Called whenever the app comes to the screen: a newer version should be known before the app is used. (Not more often than every half hour.) */
    suspend fun checkIfDue() {
        if (BuildConfig.TRIAL || System.currentTimeMillis() - prefs.getLong("checked", 0L) in 0 until EVERY_MS) return
        if (_state.value is State.Downloading || _state.value is State.Checking || _state.value is State.Ready) return
        check(byItself = true)
    }

    suspend fun check(/** nobody asked: what is known already stays in sight meanwhile */ byItself: Boolean = false): State {
        if (_state.value is State.Downloading) return _state.value
        if (!asking.compareAndSet(false, true)) return _state.value
        try { return look(byItself) } finally { asking.set(false) }
    }
    /** One look at a time. */
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)

    private suspend fun look(byItself: Boolean): State {
        // (The test app is another app to Android: a release can't replace it.)
        if (BuildConfig.TRIAL) return State.Failed(context.getString(com.israeliradio.app.R.string.trial_no_updates), checking = true).also { _state.value = it }
        val known = _state.value as? State.Available
        if (!byItself) _state.value = State.Checking
        val result = runCatching { latest() }.fold(
            onSuccess = { r -> if (r != null && r.versionCode > BuildConfig.VERSION_CODE) State.Available(r) else State.UpToDate },
            onFailure = { State.Failed(it.message ?: "error", checking = true) },
        )
        if (result !is State.Failed) prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
        if (result is State.Available) prefs.edit()
            .putInt("found_code", result.release.versionCode).putString("found_name", result.release.versionName)
            .putString("found_url", result.release.apkUrl).putLong("found_size", result.release.sizeBytes).putString("found_notes", result.release.notes).apply()
        com.israeliradio.app.Diag.log("update", "check: ${if (result is State.Available) "version ${result.release.versionName}" else result}")
        // (Meanwhile the update may have been started: that isn't disturbed.)
        if (_state.value is State.Downloading) return _state.value
        val ready = _state.value as? State.Ready
        // An update already downloaded stays ready unless a newer one appeared meanwhile.
        if (ready != null && !(result is State.Available && result.release.versionCode > ready.release.versionCode)) {
            _state.value = ready
            return ready
        }
        // (No internet, or a busy service: no reason to forget what was found, nor to say so unasked.)
        if (result is State.Failed && known != null) { _state.value = known; return result }
        if (byItself && result is State.Failed) return result
        if (known == null || result != known) _state.value = result
        return result
    }

    /** Tests only: as if this had been found. */
    internal fun pretend(s: State) { _state.value = s }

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
        val code = codeFromNotes(notes) ?: versionCodeOf(name) ?: throw IOException("the latest release has no version number")
        val asset = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == apkName(Build.SUPPORTED_ABIS.orEmpty().toList()) }
            ?: if (code > BuildConfig.VERSION_CODE) throw IOException("the new version's app file isn't ready yet; try later") else return@withContext null
        Release(
            versionName = name,
            versionCode = code,
            apkUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@withContext null,
            sizeBytes = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            notes = if (code > BuildConfig.VERSION_CODE) News.of(http, BuildConfig.GITHUB_REPO, name, notes) else "",
        )
    }

    private fun fileFor(r: Release) = File(dir, "OnAir-${r.versionCode}.apk")

    /**
     * Downloads the new version (or reuses one already downloaded and checked again), then opens
     * Android's installer. Keeps going if the screen is left; never stays "downloading" after
     * stopping.
     */
    suspend fun downloadAndInstall(r: Release) = withContext(kotlinx.coroutines.NonCancellable) {
        if (!busy.tryLock()) return@withContext
        try {
            val existing = fileFor(r).takeIf { it.exists() && it.length() > 0 }
            if (existing != null && withContext(Dispatchers.IO) { runCatching { checkApk(existing, r) }.isSuccess }) {
                _state.value = State.Ready(r, existing)
                install(existing, r)
                return@withContext
            }
            _state.value = State.Downloading(r, 0f)
            val file = runCatching { download(r) }.getOrElse {
                com.israeliradio.app.Diag.log("update", "download failed: ${it.message}")
                runCatching { dir.listFiles()?.forEach { f -> f.delete() } }
                _state.value = State.Failed(it.message ?: "download failed", release = r); return@withContext
            }
            _state.value = State.Ready(r, file)
            install(file, r)
        } finally {
            if (_state.value is State.Downloading) _state.value = State.Available(r)
            busy.unlock()
        }
    }

    /** SHA-256 of each signing certificate (the app's own, or a downloaded file's). */
    private fun signers(info: android.content.pm.PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        @Suppress("DEPRECATION")
        val certs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return certs.orEmpty().map { c -> md.digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private val signFlags: Int get() = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES

    /** The signing certificates of this installed app and of an app file (for tests and checks). */
    fun signersOfInstalled(): Set<String> = signers(context.packageManager.getPackageInfo(context.packageName, signFlags))
    @Suppress("DEPRECATION")
    fun signersOfFile(file: File): Set<String> = signers(context.packageManager.getPackageArchiveInfo(file.path, signFlags))

    /**
     * Makes sure the file really is the next OnAir: same app, the version the release promised,
     * newer than this one, and signed with exactly the same key as the installed app. Android
     * would refuse a wrong key anyway; this gives a clear message and never offers a bad file.
     */
    private fun checkApk(file: File, r: Release) {
        if (file.length() !in 1..MAX_APK_BYTES) throw IOException("not an app file")
        if (r.sizeBytes > 0 && file.length() != r.sizeBytes) throw IOException("incomplete download")
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.path, signFlags) ?: throw IOException("not an app file")
        if (info.packageName != context.packageName) throw IOException("a different app")
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code <= BuildConfig.VERSION_CODE) throw IOException("not newer than this version")
        if (code != r.versionCode.toLong()) throw IOException("unexpected version $code")
        val mine = signersOfInstalled()
        val theirs = signers(info)
        if (mine.isEmpty() || theirs.isEmpty()) {
            // The certificates couldn't be read here; Android's installer still refuses a different key.
            com.israeliradio.app.Diag.log("update", "signature not readable here; the installer checks it")
            return
        }
        if (mine != theirs) throw IOException("signed with a different key")
    }

    private suspend fun download(r: Release): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val out = fileFor(r)
        val part = File(dir, "download.part")
        http.newCall(Request.Builder().url(r.apkUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty")
            val total = body.contentLength().takeIf { it > 0 } ?: r.sizeBytes
            if (total > MAX_APK_BYTES) throw IOException("file too big")
            body.byteStream().use { input ->
                part.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastShown = 0f
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > MAX_APK_BYTES) throw IOException("file too big")
                        o.write(buf, 0, n)
                        if (total > 0) {
                            val f = (done.toFloat() / total).coerceIn(0f, 1f)
                            if (f - lastShown >= 0.02f) { lastShown = f; _state.value = State.Downloading(r, f) }
                        }
                    }
                }
            }
        }
        // Checked under a staging name; only a file that passes gets the final name.
        val staged = File(dir, "staged-${r.versionCode}.apk")
        if (!part.renameTo(staged)) throw IOException("couldn't save")
        checkApk(staged, r)
        if (!staged.renameTo(out)) throw IOException("couldn't save")
        out
    }

    private val ui = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    /** Opens Android's installer (first, if needed, the setting that lets this app install updates). */
    fun install(file: File, r: Release) {
        ui.launch {
            if (!file.exists()) { _state.value = State.Failed("the download is gone; check again", release = r); return@launch }
            // Every way into the installer checks the file again (off the screen's thread).
            val bad = withContext(Dispatchers.IO) { runCatching { checkApk(file, r) }.exceptionOrNull() }
            if (bad != null) {
                runCatching { file.delete() }
                _state.value = State.Failed(bad.message ?: "the downloaded file isn't valid", release = r)
                return@launch
            }
            openInstaller(file)
        }
    }

    /** Set by the screen: Android only lets the app open the installer while it is on screen. */
    @Volatile var foreground = false

    /**
     * Whether the setting "install other apps" has to be opened first. Not from Android 17 on: there the
     * installer asks by itself ("only this time" or "always"), and somebody who chose "ask every time"
     * would be sent back to that setting for ever.
     */
    private fun settingFirst() = Build.VERSION.SDK_INT in 26..36 && !context.packageManager.canRequestPackageInstalls()

    internal fun openInstaller(file: File) {
        if (!foreground) {
            // Finished in the background: open the installer when the app comes back.
            waitingForPermission = true
            return
        }
        try {
            if (settingFirst()) {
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
            _state.value = State.Failed(e.message ?: "couldn't open the installer", release = (_state.value as? State.Ready)?.release)
        }
    }

    /** Called when the app comes back to the screen: continue an install that waited for permission. */
    fun resumeIfWaiting() {
        if (!waitingForPermission) return
        if (settingFirst()) return
        waitingForPermission = false
        (_state.value as? State.Ready)?.let { install(it.file, it.release) }
    }

    companion object {
        /** Each release has a file for each kind of processor; [abis] is what the device runs, best first. */
        fun apkName(abis: List<String>): String = when (abis.firstOrNull()) {
            "armeabi-v7a", "armeabi" -> "OnAir-32bit.apk"
            "x86_64" -> "OnAir-emulator.apk"
            else -> "OnAir.apk"
        }

        private const val EVERY_MS = 30 * 60_000L
        private const val MAX_APK_BYTES = 200L * 1024 * 1024

        /** "2.11.0" → 121, "2.10.0" → 120, "2.9.0" → 119, "2.8.0" → 118, "2.7.0" → 117, "2.6.0" → 116, "2.5.0" → 115, "2.4.0" → 114, "2.3.0" → 113, "2.2.0" → 111, "2.1.0" → 110, "2.0.7" → 107 (matches the build's versionCode); older "1.0.N" → N; anything else → null. */
        fun versionCodeOf(name: String): Int? {
            val m = Regex("^(1\\.0|2\\.0|2\\.1|2\\.2|2\\.3|2\\.4|2\\.5|2\\.6|2\\.7|2\\.8|2\\.9|2\\.10|2\\.11)\\.(\\d{1,6})$").matchEntire(name.trim()) ?: return null
            return m.groupValues[2].toInt() + when (m.groupValues[1]) { "2.11" -> 121; "2.10" -> 120; "2.9" -> 119; "2.8" -> 118; "2.7" -> 117; "2.6" -> 116; "2.5" -> 115; "2.4" -> 114; "2.3" -> 113; "2.2" -> 111; "2.1" -> 110; "2.0" -> 100; else -> 0 }
        }

        /** The "versionCode: 123" line the build writes into each release's notes. */
        fun codeFromNotes(notes: String): Int? =
            // The build writes its line last (a commit message above it can't override it).
            Regex("(?im)^versionCode:\\s*(\\d{1,9})\\s*$").findAll(notes).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
    }
}
