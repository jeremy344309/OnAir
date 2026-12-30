package com.israeliradio.app.win

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import com.israeliradio.app.Diag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The app's place on this computer: its folder under AppData, its words, its own files. */
class DesktopContext(private val dir: File, private val models: File, private val config: Configuration = Configuration(), private val shared: Shared = Shared(dir)) : Context() {
    class Shared(dir: File) { val prefs = ConcurrentHashMap<String, FilePreferences>(); val root = File(dir, "prefs").apply { mkdirs() }; val services = ConcurrentHashMap<Class<*>, Any>(); val resolver = ContentResolver(); val packages = PackageManager() }
    private val res = Resources(config); private val assets = AssetManager(models)
    override fun getApplicationContext(): Context = app ?: this
    /** (What can be fetched again doesn't travel with the user's settings.) */
    private val cache = if (System.getProperty("onair.dir") != null) File(dir, "cache") else File(System.getenv("LOCALAPPDATA")?.let { File(it, Own.NAME) } ?: dir, "cache")
    private fun sub(n: String) = File(dir, n).apply { mkdirs() }
    override fun getFilesDir() = sub("files"); override fun getCacheDir() = cache.apply { mkdirs() }
    /** Recordings lie where Windows keeps music, so that other programs find them too. */
    override fun getExternalFilesDir(type: String?): File = if (type == "Music") music() else Windows.folder("Downloads")
    private fun music(): File = System.getProperty("onair.music")?.let(::File) ?: Windows.folder("Music").let { if (com.israeliradio.app.BuildConfig.TRIAL) File(it, Own.NAME).apply { mkdirs() } else it }
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = shared.prefs.getOrPut(name) { FilePreferences(File(shared.root, "$name.json")) }
    override fun getAssets() = assets; override fun getResources() = res; override fun getContentResolver() = shared.resolver; override fun getPackageManager() = shared.packages
    @Suppress("UNCHECKED_CAST") override fun <T : Any?> getSystemService(kind: Class<T>): T = shared.services.getOrPut(kind) { kind.getDeclaredConstructor().newInstance() } as T
    override fun getSystemService(name: String): Any = when (name) { AUDIO_SERVICE -> getSystemService(android.media.AudioManager::class.java); UI_MODE_SERVICE -> getSystemService(android.app.UiModeManager::class.java); CONNECTIVITY_SERVICE -> getSystemService(android.net.ConnectivityManager::class.java); else -> getSystemService(android.os.PowerManager::class.java) }
    override fun createConfigurationContext(c: Configuration): Context = DesktopContext(dir, models, c, shared)
    override fun startActivity(i: Intent) {
        when (i.action) {
            Intent.ACTION_VIEW -> i.data?.let { u -> u.toFile()?.let(Windows::showFile) ?: Windows.open(u.toString()) }
            // (Windows has no sheet for sharing that every program knows: words go to the clipboard, a file is shown in its folder.)
            Intent.ACTION_SEND -> { (i.extras[Intent.EXTRA_STREAM] as? Uri)?.toFile()?.let { Windows.showFile(it); return }; (i.extras[Intent.EXTRA_TEXT] as? String)?.let { t -> java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(t), null); android.widget.Toast.makeText(this, if (com.israeliradio.app.playback.isHebrewUi(this)) "הועתק ללוח" else "Copied", 0).show() } }
        }
    }
    /** The app closes: every setting is on the disk. */
    fun flush() = shared.prefs.values.forEach { it.flush() }
    init { if (root == null) root = this }
    companion object { @Volatile var app: Context? = null; @Volatile var root: DesktopContext? = null; private set }
}

/** Small settings in a file each, written a moment after a change and never half. */
class FilePreferences(private val f: File) : SharedPreferences {
    private val m = ConcurrentHashMap<String, Any>()
    init { for (x in listOf(f, File(f.path + ".old"))) if (runCatching { read(x) }.getOrDefault(false)) break }
    private fun read(x: File): Boolean { if (!x.exists()) return false; val o = Json.parseToJsonElement(x.readText()).jsonObject; for ((k, v) in o) m[k] = when { v is JsonArray -> v.jsonArray.map { it.jsonPrimitive.content }.toSet(); v.jsonPrimitive.isString -> v.jsonPrimitive.content; v.jsonPrimitive.content == "true" -> true; v.jsonPrimitive.content == "false" -> false; '.' in v.jsonPrimitive.content || 'E' in v.jsonPrimitive.content -> v.jsonPrimitive.content.toDouble(); else -> v.jsonPrimitive.content.toLong() }; return true }
    override fun getString(k: String, d: String?): String? = m[k] as? String ?: d; override fun getInt(k: String, d: Int) = (m[k] as? Number)?.toInt() ?: d; override fun getLong(k: String, d: Long) = (m[k] as? Number)?.toLong() ?: d; override fun getFloat(k: String, d: Float) = (m[k] as? Number)?.toFloat() ?: d; override fun getBoolean(k: String, d: Boolean) = m[k] as? Boolean ?: d
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: Set<String>?): Set<String>? = m[k] as? Set<String> ?: d
    override fun contains(k: String) = m.containsKey(k); override fun getAll(): Map<String, *> = HashMap(m); override fun edit(): SharedPreferences.Editor = Edit()
    private inner class Edit : SharedPreferences.Editor {
        private val on = LinkedHashMap<String, Any?>(); private var all = false
        override fun putString(k: String, v: String?) = apply { on[k] = v }; override fun putInt(k: String, v: Int) = apply { on[k] = v.toLong() }; override fun putLong(k: String, v: Long) = apply { on[k] = v }; override fun putFloat(k: String, v: Float) = apply { on[k] = v.toDouble() }; override fun putBoolean(k: String, v: Boolean) = apply { on[k] = v }
        override fun putStringSet(k: String, v: Set<String>?) = apply { on[k] = v?.toSet() }; override fun remove(k: String) = apply { on[k] = null }; override fun clear() = apply { all = true }
        private fun put() { if (all) m.clear(); for ((k, v) in on) if (v == null) m.remove(k) else m[k] = v }
        override fun commit(): Boolean { put(); return write() }
        override fun apply() { put(); if (waiting.compareAndSet(false, true)) WRITER.schedule({ waiting.set(false); write() }, 250, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }
    private val waiting = java.util.concurrent.atomic.AtomicBoolean()
    @Synchronized fun write(): Boolean = runCatching {
        val o = buildJsonObject { for ((k, v) in m) put(k, when (v) { is Boolean -> JsonPrimitive(v); is Double -> JsonPrimitive(if (v == Math.rint(v)) "%.1f".format(java.util.Locale.ROOT, v).toDouble() else v); is Number -> JsonPrimitive(v.toLong()); is Set<*> -> JsonArray(v.map { JsonPrimitive(it.toString()) }); else -> JsonPrimitive(v.toString()) }) }
        val t = File(f.path + ".new"); java.io.FileOutputStream(t).use { it.write(o.toString().toByteArray()); it.fd.sync() }; if (f.exists()) runCatching { java.nio.file.Files.copy(f.toPath(), File(f.path + ".old").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }; java.nio.file.Files.move(t.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); true
    }.getOrElse { Diag.log("error", "a setting couldn't be saved: ${it.javaClass.simpleName}"); false }
    /** What waits to be written is written now. */
    fun flush() { if (waiting.getAndSet(false)) write() }
    companion object { private val WRITER = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "settings").apply { isDaemon = true } } }
}
