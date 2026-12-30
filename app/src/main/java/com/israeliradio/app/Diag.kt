package com.israeliradio.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A small diagnostic log kept on the phone: what played, stream errors, which songs were
 * identified (and by what), photo lookups, and crashes. "Send diagnostic report" bundles it
 * (with Android's own record of recent crashes) into one text file to share.
 * Nothing is sent anywhere unless you share the file yourself.
 */
object Diag {
    private lateinit var file: File
    /** What was played, in a file of its own: the many lines about songs can't push it out. */
    private lateinit var playFile: File
    private val PLAY_TAGS = setOf("tv", "play", "stream", "sound", "sum", "life", "app")
    private lateinit var crashFile: File
    private val pending = ConcurrentLinkedQueue<String>()
    private val time = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    @Volatile var enabled = true
        private set
    private const val MAX_BYTES = 1_500_000L

    fun init(context: Context) {
        file = File(context.filesDir, "diag.log")
        playFile = File(context.filesDir, "diag_play.log")
        crashFile = File(context.filesDir, "crashes.log")
        enabled = context.getSharedPreferences("diag", Context.MODE_PRIVATE).getBoolean("on", true)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            // Diagnostics switched off: no crash log either.
            if (enabled) runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                crashFile.appendText("\n=== CRASH ${LocalDateTime.now()} on ${thread.name} ===\n${clean(sw.toString())}\n")
                // Keep only the most recent crashes (a crash loop mustn't fill the phone).
                if (crashFile.length() > 200_000) crashFile.writeText(crashFile.readText().takeLast(100_000))
                flush()
            }
            previous?.uncaughtException(thread, e)
        }
        // Once: what older versions wrote is deleted. It could hold names of your own files, and no
        // rule can find those among the other words.
        val prefs = context.getSharedPreferences("diag", Context.MODE_PRIVATE)
        if (prefs.getInt("scrubbed", 0) < SCRUB_VERSION) runCatching {
            val gone = listOf(file, playFile, crashFile).all { !it.exists() || it.delete() } && File(context.cacheDir, "reports").deleteRecursively()
            context.getSharedPreferences("life", Context.MODE_PRIVATE).edit().clear().apply()
            if (gone) prefs.edit().putInt("scrubbed", SCRUB_VERSION).apply()
        }
        log("app", "started v${BuildConfig.VERSION_NAME}")
    }

    /** Raise when the rules for what may be written change: the old log is deleted once more. */
    private const val SCRUB_VERSION = 3

    /** Every line of a stored log through the privacy rules. */
    private val webLink = Regex("(?i)\\b(https?|rtsps?|rtmps?|mms|udp|rtp|srt|ftp|wss?)://([^/\\s\"'?#@]+@)?([^/\\s\"'?#]+)[^\\s\"')]*")
    /** Links cut down to their website. */
    fun hostsOnly(text: String): String = webLink.replace(text) { it.groupValues[1] + "://" + it.groupValues[3] + "/…" }

    fun scrubAll(text: String): String = text.lineSequence().joinToString("\n") { scrub(it) }
    // Links written the way they go inside another link.
    private val packedLink = Regex("(?i)\\b(?:https?|rtsps?|rtmps?|content|file)(?:%3A%2F%2F|:\\\\/\\\\/)\\S+")
    // Android's own error texts name files by their folder ("primary:Music/…", "/storage/…"), and a name can hold anything: to the end of the line.
    private val filePath = Regex("(?i)(?:/storage/|/sdcard/|/mnt/media_rw/|\\b(?:primary|raw|msf|[0-9a-f]{4}-[0-9a-f]{4})(?::|%3A)(?=\\S)|\\bfile:/|\\b[a-z]:[\\\\/]|\\\\\\\\\\w).*")
    /** The rule for everything that is kept or shared: no file of yours by name, and of a link only its website. */
    /** Set once a web page was opened: from then on the system's log is read without what Android's browser wrote. */
    @Volatile var webPages = false
    /** Websites of your web channels: they are in no report, whoever wrote them down. */
    @Volatile var webWords: List<String> = emptyList()
    private fun noWeb(text: String): String = webWords.fold(text) { t, w -> if (w.length < 3) t else t.replace(w, "(web channel)", ignoreCase = true) }
    private val browser = Regex("(?i)\\b(chromium|cr_\\w+|WebView\\w*|webview\\w*|SafeBrowsing)\\b")
    fun clean(text: String): String = filePath.replace(packedLink.replace(hostsOnly(scrubAll(noWeb(text))), "(a link)"), "(a file)")

    fun setEnabled(context: Context, on: Boolean) {
        enabled = on
        context.getSharedPreferences("diag", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
        if (!on) runCatching { file.delete(); playFile.delete(); crashFile.delete(); pending.clear(); sources.clear(); context.getSharedPreferences("life", Context.MODE_PRIVATE).edit().clear().apply() }
    }

    /** Last good answer and last problem per website the app talked to (for the report). */
    private class SourceState(@Volatile var okAt: Long = 0L, @Volatile var failAt: Long = 0L, @Volatile var failWhy: String = "", @Volatile var fails: Int = 0)
    private val sources = java.util.concurrent.ConcurrentHashMap<String, SourceState>()

    /** Records how a request to [host] went (called for every request the app makes). */
    fun source(host: String, ok: Boolean, why: String = "") {
        if (!enabled || sources.size > 200 && !sources.containsKey(host)) return
        // (The app itself didn't want it any more, a picture that left the screen for example: no word about the website.)
        if (!ok && GIVEN_UP.any { it in why }) return
        val s = sources.getOrPut(host) { SourceState() }
        val now = System.currentTimeMillis()
        if (ok) s.okAt = now else { s.failAt = now; s.failWhy = why.take(80); s.fails++ }
    }

    private val GIVEN_UP = listOf("Canceled", "was reset: CANCEL", "Socket closed")

    private fun sourcesText(): String {
        if (sources.isEmpty()) return "(none yet)"
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")
        fun at(t: Long) = if (t == 0L) "never" else Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(fmt)
        // Problems first (most recent problem newer than the last success), then the rest.
        return sources.entries.sortedWith(compareByDescending<Map.Entry<String, SourceState>> { it.value.failAt > it.value.okAt }.thenBy { it.key })
            .joinToString("\n") { (h, s) ->
                val flag = if (s.failAt > s.okAt) "PROBLEM" else "ok"
                "$flag  $h — last ok ${at(s.okAt)}" + if (s.fails > 0) " · last problem ${at(s.failAt)} (${s.failWhy}) · problems since start: ${s.fails}" else ""
            }
    }

    /** One line in the log, e.g. log("song", "Shazam: Bryan Adams – Heaven"). */
    /** Tests only: also hand each line here (no file needed). */
    @Volatile var echo: ((String) -> Unit)? = null

    /** A stream link for the log: the website only (a path or a query can hold private keys). */
    fun safeUrl(url: String?): String = url?.let {
        // Your own files (content:// and file:// paths carry folder and file names): never in a report.
        if (it.startsWith("content:") || it.startsWith("file:")) return "a file of yours"
        runCatching { java.net.URI(it).let { u -> "${u.scheme}://${u.host}/…" } }.getOrNull() ?: clean(it)
    } ?: "-"

    // A link in its usual written-out form has no spaces; one that isn't can hold a name with spaces.
    private val fileLinks = Regex("(local:)?(content://\\S+(?:[^\\n]*?\\.(?:mp3|m4a|m4b|aac|flac|ogg|oga|opus|wav|wma|amr|aiff?|alac|mka|mp4|m4v|mov|mkv|avi|ts|webm|3gp|3g2)\\b)?|file://\\S.*)", RegexOption.IGNORE_CASE)

    /** Your own files (their links carry folder and file names) never reach a report: each becomes "a file of yours (#…)". */
    fun scrub(message: String): String = if (!message.contains("://")) message
        else fileLinks.replace(message) { "a file of yours (#${it.value.hashCode().toUInt().toString(16)})" }

    fun log(tag: String, message0: String) {
        val message = clean(message0)
        echo?.invoke("[$tag] $message")
        if (!enabled || !::file.isInitialized) return
        pending.add("${LocalDateTime.now().format(time)} [$tag] ${message.replace('\n', ' ').take(if (tag == "tv") 1_600 else 600)}")
        // Write to disk within about a second, off the calling thread, so a crash loses little.
        if (scheduled.compareAndSet(false, true)) writer.schedule({ scheduled.set(false); flush() }, 800, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private val scheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val writer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "diag-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    @Synchronized
    fun flush() {
        if (!::file.isInitialized || pending.isEmpty()) return
        runCatching {
            val rest = StringBuilder(); val play = StringBuilder()
            while (true) { val l = pending.poll() ?: break; (if (l.substringAfter('[', "").substringBefore(']') in PLAY_TAGS) play else rest).append(l).append('\n') }
            for ((f, t) in listOf(file to rest, playFile to play)) if (t.isNotEmpty()) { f.appendText(t.toString()); shorten(f) }
        }
    }

    private fun shorten(f: File) {
        if (f.length() <= MAX_BYTES) return
        // Keep the newest two-thirds, counted in bytes (Hebrew letters take two), from the
        // start of a line. A line break is one byte that never occurs inside a letter.
        val bytes = f.readBytes()
        var from = (bytes.size - (MAX_BYTES * 2 / 3).toInt()).coerceAtLeast(0)
        while (from < bytes.size && bytes[from] != '\n'.code.toByte()) from++
        f.writeBytes(bytes.copyOfRange((from + 1).coerceAtMost(bytes.size), bytes.size))
    }

    /** The last summary of each channel and station, the newest first. */
    fun played(lines: Sequence<String>, most: Int = 40): List<String> {
        val last = LinkedHashMap<String, String>()
        for (l in lines) { val t = l.substringAfter(" [sum] ", "").ifEmpty { null } ?: continue; val name = t.substringBefore(" | "); last.remove(name); last[name] = l.substringBefore(" [sum] ") + "  " + t }
        return last.values.toList().takeLast(most).reversed()
    }

    /** Builds the report file: app and phone details, recent crashes, the log, and the app's recent system log. */
    suspend fun buildReport(context: Context, details: String): File = withContext(Dispatchers.IO) {
        flush()
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        val out = File(dir, "OnAir-report-$stamp.txt")
        out.bufferedWriter().use { w ->
            w.appendLine("OnAir diagnostic report")
            w.appendLine("App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " + if (Here.COMPUTER) Build.VERSION.RELEASE else "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            w.appendLine("Created ${LocalDateTime.now()} · time zone ${ZoneId.systemDefault()}")
            w.appendLine()
            w.appendLine("== Channels and stations played (the last summary of each, newest first)")
            w.appendLine(runCatching { playFile.useLines { played(it) } }.getOrDefault(emptyList()).joinToString("\n") { clean(it) }.ifEmpty { "(none yet)" }); w.appendLine()
            w.appendLine("== Settings and state"); w.appendLine(clean(details))
            w.appendLine(clean("Notifications: " + runCatching { com.israeliradio.app.playback.PlaybackNotifications.describe(context) }.getOrElse { "?" }))
            w.appendLine()
            w.appendLine("== Websites and services (since the app started)")
            w.appendLine(clean(sourcesText())); w.appendLine()
            if (!Here.COMPUTER) { w.appendLine("== Recent app exits (from Android)"); w.appendLine(clean(exitReasons(context))); w.appendLine() }
            w.appendLine("== Crashes recorded by the app")
            w.appendLine(if (crashFile.exists()) clean(crashFile.readText().takeLast(60_000)) else "(none)"); w.appendLine()
            w.appendLine("== What was played: TV, radio, sound (newest last)")
            w.appendLine(if (playFile.exists()) clean(playFile.readText()) else "(empty)"); w.appendLine()
            w.appendLine("== Log (newest last)")
            w.appendLine(if (file.exists()) clean(file.readText()) else "(empty — the log is off or new)"); w.appendLine()
            if (Here.COMPUTER) return@use
            w.appendLine("== System log for this app (since it last started)")
            // (Android's own lines can hold whole links, and a link can hold a key: only the website stays.)
            w.appendLine(clean(logcat()))
        }
        out
    }

    private fun exitReasons(context: Context): String {
        if (Build.VERSION.SDK_INT < 30) return "(needs Android 11+)"
        val am = context.getSystemService(ActivityManager::class.java)
        val list = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 8) }.getOrElse { return "(unavailable: $it)" }
        if (list.isEmpty()) return "(none)"
        return list.joinToString("\n") { e ->
            val reason = when (e.reason) {
                ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH (native)"
                ApplicationExitInfo.REASON_ANR -> "NOT RESPONDING"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by user"
                ApplicationExitInfo.REASON_USER_STOPPED -> "force-stopped"
                ApplicationExitInfo.REASON_EXIT_SELF -> "exited"
                ApplicationExitInfo.REASON_SIGNALED -> "killed (signal ${e.status})"
                ApplicationExitInfo.REASON_OTHER -> "other"
                14 -> "frozen app woken by another app (freezer)"
                else -> "reason ${e.reason}"
            }
            val at = Instant.ofEpochMilli(e.timestamp).atZone(ZoneId.systemDefault()).toLocalDateTime()
            val trace = when {
                e.reason == ApplicationExitInfo.REASON_ANR || e.reason == ApplicationExitInfo.REASON_CRASH ->
                    runCatching { e.traceInputStream?.bufferedReader()?.readText()?.take(8_000) }.getOrNull()
                // Android 12+: the native crash record ("tombstone"), stored in a binary format;
                // its readable parts (signal, libraries and function names) are enough to see where it failed.
                (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || e.reason == ApplicationExitInfo.REASON_SIGNALED) && Build.VERSION.SDK_INT >= 31 ->
                    runCatching { e.traceInputStream?.use { tombstoneText(it.readBytes()) } }.getOrNull()
                else -> null
            }
            // What the player was doing just before (to tell an idle restart from an interrupted song).
            val before = lifeEvents(context).lastOrNull { it.first <= e.timestamp }
            val state = before?.let { (t, what) -> "  [last: $what ${(e.timestamp - t) / 60_000} min before; importance ${e.importance}]" } ?: "  [importance ${e.importance}]"
            "$at  $reason  ${e.description ?: ""}$state" + (trace?.let { "\n$it" } ?: "")
        }
    }

    /**
     * The player's last few states (playing, paused, stopped, service started/ended, car connected),
     * kept on the phone so the report can show what was going on when Android ended the app.
     */
    fun event(context: Context, what0: String) {
        if (!enabled) return
        val what = scrub(what0)
        runCatching {
            val prefs = context.getSharedPreferences("life", Context.MODE_PRIVATE)
            val list = (prefs.getString("events", "") ?: "").split('\n').filter { it.isNotBlank() }.takeLast(19) +
                "${System.currentTimeMillis()} $what"
            prefs.edit().putString("events", list.joinToString("\n")).apply()
        }
        log("life", what)
    }

    private fun lifeEvents(context: Context): List<Pair<Long, String>> =
        (context.getSharedPreferences("life", Context.MODE_PRIVATE).getString("events", "") ?: "").split('\n')
            .mapNotNull { l -> l.substringBefore(' ').toLongOrNull()?.let { it to scrub(l.substringAfter(' ')) } }

    /** Readable text from a native crash record: runs of printable characters, repeats dropped. */
    fun tombstoneText(bytes: ByteArray, max: Int = 40_000): String {
        val out = StringBuilder()
        val seen = HashSet<String>()
        val run = java.io.ByteArrayOutputStream()
        fun end() {
            if (run.size() >= 4) {
                val t = run.toString(Charsets.US_ASCII.name()).trim()
                if (t.length >= 4 && seen.add(t) && out.length < max) out.append("  ").append(t.take(300)).append('\n')
            }
            run.reset()
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) run.write(c) else end()
        }
        end()
        return out.toString().take(max)
    }

    private fun logcat(): String = runCatching {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "3000", "--pid=${android.os.Process.myPid()}"))
        p.inputStream.bufferedReader().readText().let { t -> if (webPages) t.lineSequence().filterNot { browser.containsMatchIn(it) }.joinToString("\n") else t }.takeLast(400_000)
    }.getOrElse { "(unavailable: $it)" }

    /** Tests only: the stored lines, both files. */
    fun stored(): String { flush(); return (if (playFile.exists()) playFile.readText() else "") + (if (file.exists()) file.readText() else "") }

    /** Copies the report to Downloads (Android 10+). Returns where it went. */
    suspend fun saveToDownloads(context: Context, report: File): Uri? = withContext(Dispatchers.IO) {
        if (Here.COMPUTER) return@withContext runCatching { val to = File(context.getExternalFilesDir("Download"), report.name); report.copyTo(to, overwrite = true); Uri.fromFile(to) }.getOrNull()
        if (Build.VERSION.SDK_INT < 29) return@withContext null
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, report.name)
            put(MediaStore.Downloads.MIME_TYPE, if (report.extension == "zip") "application/zip" else "text/plain")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        context.contentResolver.openOutputStream(uri)?.use { o -> report.inputStream().use { it.copyTo(o) } }
        uri
    }
}
