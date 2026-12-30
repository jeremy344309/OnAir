package com.israeliradio.app.data

import android.content.Context
import com.israeliradio.app.BuildConfig
import com.israeliradio.app.Diag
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

/** Looks for a newer version on the app's page on GitHub, fetches its installer, makes sure it is really the app's (it is signed with the app's own key), and starts it. */
class Updates(private val context: Context, private val http: OkHttpClient) {
    data class Release(val versionName: String, val versionCode: Int, val apkUrl: String, val sizeBytes: Long, val notes: String, val signUrl: String? = null)
    sealed interface State { data object Idle : State; data object Checking : State; data object UpToDate : State; data class Available(val release: Release) : State; data class Downloading(val release: Release, val fraction: Float) : State; data class Ready(val release: Release, val file: File) : State; data class Failed(val message: String, val checking: Boolean = false, /** what couldn't be fetched: it is still there */ val release: Release? = null) : State }
    private val _state = MutableStateFlow<State>(State.Idle); val state: StateFlow<State> = _state
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE); private val dir = File(context.cacheDir, "updates"); @Volatile var foreground = true
    /** Set by the window: the app closes so that its files can be replaced. */
    @Volatile var close: () -> Unit = {}
    init { runCatching { dir.listFiles()?.forEach { it.delete() } } }
    fun resumeIfWaiting() {}
    /** Tests: nothing is looked for unasked. */
    @Volatile var alone = false
    /** Tests: as if this had been found. */
    fun pretend(s: State) { _state.value = s }
    suspend fun checkIfDue() { if (BuildConfig.TRIAL || alone || System.currentTimeMillis() - prefs.getLong("checked", 0L) in 0 until 30 * 60_000L && _state.value !is State.Idle || _state.value is State.Downloading || _state.value is State.Checking || _state.value is State.Ready) return; check(byItself = true) }
    suspend fun check(/** nobody asked: what is known already stays in sight meanwhile */ byItself: Boolean = false): State {
        if (BuildConfig.TRIAL) return State.Failed(context.getString(com.israeliradio.app.R.string.trial_no_updates), checking = true).also { _state.value = it }
        if (_state.value is State.Downloading || !asking.compareAndSet(false, true)) return _state.value
        try {
            val known = _state.value as? State.Available; if (!byItself) _state.value = State.Checking
            val r = runCatching { latest() }.fold({ x -> if (x != null && x.versionCode > BuildConfig.VERSION_CODE) State.Available(x) else State.UpToDate }, { State.Failed(it.message ?: "error", true) }); if (r !is State.Failed) prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            Diag.log("update", "check: ${if (r is State.Available) "version ${r.release.versionName}" else r}")
            // (Meanwhile the update may have been started: that isn't disturbed. And what was found isn't forgotten for want of internet.)
            val now = _state.value; if (now is State.Downloading) return now
            if (now is State.Ready && !(r is State.Available && r.release.versionCode > now.release.versionCode)) return now
            if (r is State.Failed && known != null) { _state.value = known; return r }
            if (byItself && r is State.Failed || r == known) { if (r == known && r != null) _state.value = r; return r }
            _state.value = r; return r
        } finally { asking.set(false) }
    }
    /** One look at a time. */
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)
    private suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val t = http.newCall(Request.Builder().url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest").header("Accept", "application/vnd.github+json").build()).execute().use { r -> if (r.code == 404) throw IOException("no public releases"); if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); r.body?.string() ?: throw IOException("empty") }
        val o = Json.parseToJsonElement(t) as JsonObject; val name = o["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v") ?: return@withContext null; val notes = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val code = Regex("(?im)^versionCode:\\s*(\\d{1,9})\\s*$").findAll(notes).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: throw IOException("the latest release has no version number")
        val all = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }; fun find(n: String) = all.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == n }
        val a = find(FILE) ?: if (code > BuildConfig.VERSION_CODE) throw IOException("the new version's installer isn't ready yet; try later") else return@withContext null
        Release(name, code, a["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@withContext null, a["size"]?.jsonPrimitive?.longOrNull ?: 0, if (code > BuildConfig.VERSION_CODE) News.of(http, BuildConfig.GITHUB_REPO, name, notes) else "", find("$FILE.sig")?.get("browser_download_url")?.jsonPrimitive?.contentOrNull)
    }
    private val busy = kotlinx.coroutines.sync.Mutex()
    suspend fun downloadAndInstall(r: Release) = withContext(kotlinx.coroutines.NonCancellable) {
        if (!busy.tryLock()) return@withContext
        try { _state.value = State.Downloading(r, 0f); val f = runCatching { download(r) }.getOrElse { Diag.log("update", "download failed: ${it.message}"); _state.value = State.Failed(it.message ?: "download failed", release = r); return@withContext }; _state.value = State.Ready(r, f); install(f, r) } finally { busy.unlock() }
    }
    private suspend fun download(r: Release): File = withContext(Dispatchers.IO) {
        dir.mkdirs(); dir.listFiles()?.forEach { it.delete() }; val part = File(dir, "download.part"); val sign = http.newCall(Request.Builder().url(r.signUrl ?: throw IOException("the release isn't signed")).build()).execute().use { if (!it.isSuccessful) throw IOException("HTTP ${it.code}"); it.body!!.bytes() }
        http.newCall(Request.Builder().url(r.apkUrl).build()).execute().use { x -> if (!x.isSuccessful) throw IOException("HTTP ${x.code}"); val total = x.body!!.contentLength().takeIf { it > 0 } ?: r.sizeBytes; if (total > MAX) throw IOException("file too big"); x.body!!.byteStream().use { i -> part.outputStream().use { o -> val b = ByteArray(1 shl 16); var n = 0L; var s = 0f; while (true) { val k = i.read(b); if (k < 0) break; n += k; if (n > MAX) throw IOException("file too big"); o.write(b, 0, k); val q = if (total > 0) (n.toFloat() / total).coerceIn(0f, 1f) else 0f; if (q - s >= .02f) { s = q; _state.value = State.Downloading(r, q) } } } } }
        if (r.sizeBytes > 0 && part.length() != r.sizeBytes) throw IOException("incomplete download"); if (!Signature.good(part, sign, r.versionCode)) throw IOException("signed with a different key")
        val out = File(dir, FILE); if (!part.renameTo(out)) throw IOException("couldn't save the download"); File(out.path + ".sig").writeBytes(sign); out
    }
    /** Starts the installer, which waits for the app to close and opens it again afterwards. */
    fun install(file: File, r: Release) { val sign = runCatching { File(file.path + ".sig").readBytes() }.getOrNull(); if (!file.exists() || sign == null || !Signature.good(file, sign, r.versionCode)) { _state.value = State.Failed("the download is gone; check again", release = r); return }; runCatching { ProcessBuilder(file.absolutePath, "/SILENT", "/CLOSEAPPLICATIONS", "/FORCECLOSEAPPLICATIONS", "/NORESTART", "/OPEN=1", "/WAITPID=${ProcessHandle.current().pid()}").start() }.onSuccess { close() }.onFailure { Diag.log("update", "installer: ${it.message}"); _state.value = State.Failed(it.message ?: "couldn't open the installer", release = r) } }
    companion object { const val FILE = "OnAir-Setup.exe"; private const val MAX = 500L * 1024 * 1024 }
}
/** The app's own signature on an installer: a text of two lines, the version's number and the signature on "OnAir-Setup", that number and the file's SHA-256. So an old one can't be passed off as new. */
object Signature {
    fun text(code: Int, sha: String) = "OnAir-Setup\n$code\n$sha\n"
    fun sha(f: File): String { val d = java.security.MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }
    fun good(f: File, sign: ByteArray, code: Int, key: java.security.PublicKey = own.publicKey): Boolean = runCatching {
        val l = sign.decodeToString().trim().lines(); if (l.size < 2 || l[0].trim().toInt() != code || code <= BuildConfig.VERSION_CODE) return false
        val s = java.security.Signature.getInstance("SHA256withRSA"); s.initVerify(key); s.update(text(code, sha(f)).toByteArray()); s.verify(java.util.Base64.getMimeDecoder().decode(l.drop(1).joinToString("")))
    }.getOrDefault(false)
    private val own by lazy { java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(Signature::class.java.getResourceAsStream("/signing.cer")) }
}
