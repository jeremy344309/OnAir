package com.israeliradio.app.check

import kotlinx.serialization.Serializable

/** What came out of one step. UNSURE: it can't be told (never counted as fine). */
@Serializable enum class Verdict { OK, PROBLEM, UNSURE, SKIPPED }

/** One step: said in the app's language for the page, and in English for the report. */
@Serializable
data class CheckResult(
    val title: String, val titleEn: String, val verdict: Verdict, val text: String = "", val textEn: String = "",
    /** Numbers for whoever reads the report. */
    val details: String = "",
    /** The file name of its picture. */
    val picture: String? = null,
)

/** A whole test, kept on the device until the next one. */
@Serializable
data class CheckRun(
    val startedAt: Long, val version: String, val full: Boolean, val results: List<CheckResult> = emptyList(),
    /** Written down before each step: if the app dies in the middle, this is where it was. */
    val now: String? = null, val nowEn: String? = null,
    val finished: Boolean = false, /** why it ended early */ val stopped: String? = null, val stoppedEn: String? = null, val seconds: Int = 0,
) {
    fun count(v: Verdict) = results.count { it.verdict == v }
}

/** What a page shows and lacks; worked out from what TalkBack would find there. */
class PageFacts(val texts: Int, val pressable: Int, /** buttons without a name */ val nameless: Int, /** smaller than 48 × 48 dp */ val small: Int, /** texts that end in "…" */ val cut: List<String>)

/** Texts of the app itself that don't fit where they stand (a long song or channel name may end in "…", a button may not). */
fun ownCut(cut: List<String>, app: Set<String>): List<String> = cut.filter { it.trim() in app }

/** The sharpest picture this screen can use, of the ones a channel offers; null: it offers no choice. */
fun bestFor(heights: List<Int>, screen: Int): Int? = if (heights.size < 2) null else heights.filter { it <= screen * 1.1 }.maxOrNull() ?: heights.min()
/** Whether the picture stayed clearly below the best one for this screen. (Full HD is never called soft.) */
fun tooSoft(shown: Int, heights: List<Int>, screen: Int): Boolean = bestFor(heights, screen)?.let { shown in 1 until minOf(it * 3 / 4, 1080) } == true

/** Finds what must never be on a picture or in the report: links, their websites, names of your own files and lists. */
class PrivateWords(hosts: Collection<String>, names: Collection<String>, /** the app's own words: a folder called "Music" tells nothing */ common: Collection<String> = emptyList()) {
    private val hosts = hosts.map { it.lowercase() }.filter { it.length > 3 }.toSet()
    private val names = names.map { it.trim().lowercase() }.filter { n -> n.length > 1 && (n.any { it.isLetter() } || n.count { it.isDigit() } >= 5) }.toSet() - common.map { it.trim().lowercase() }.toSet()
    private val link = Regex("(?i)\\b[a-z][a-z0-9+.-]{1,9}://\\S")
    /** [n] as a word or words of its own, not inside another one. */
    private fun within(t: String, n: String): Boolean {
        var i = t.indexOf(n)
        while (i >= 0) { if ((i == 0 || !t[i - 1].isLetterOrDigit()) && (i + n.length == t.length || !t[i + n.length].isLetterOrDigit())) return true; i = t.indexOf(n, i + 1) }
        return false
    }
    fun has(text: String): Boolean {
        // (Signs that only turn the direction of the text aren't letters.)
        val t = text.filterNot { it in '\u200e'..'\u200f' || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }.trim().lowercase(); if (t.isEmpty()) return false
        return link.containsMatchIn(t) || hosts.any { it in t } || names.any { n -> within(t, n) }
    }
}

/** The report as text, in English. Nothing private gets here: names of channels and stations may, links and files may not. */
object CheckReport {
    private val mark = mapOf(Verdict.OK to "ok      ", Verdict.PROBLEM to "PROBLEM ", Verdict.UNSURE to "unsure  ", Verdict.SKIPPED to "skipped ")
    fun text(run: CheckRun, device: String, clean: (String) -> String): String = buildString {
        appendLine("OnAir: test of this device")
        appendLine("App ${run.version} · $device")
        appendLine("Started ${java.time.Instant.ofEpochMilli(run.startedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0)} · ${if (run.full) "full" else "quick"} test · ${run.seconds} s")
        appendLine("Fine ${run.count(Verdict.OK)} · problems ${run.count(Verdict.PROBLEM)} · can't tell ${run.count(Verdict.UNSURE)} · skipped ${run.count(Verdict.SKIPPED)}")
        run.stoppedEn?.let { appendLine("Ended early: $it") }
        appendLine(if (com.israeliradio.app.Here.COMPUTER) "Not tested: the windows of Windows itself (choosing a file, the icon beside the clock), recording, and how the sound feels to the ear." else "Not tested: Android's own windows (notification, lock screen, permission questions), the car's screen, recording, and how the sound feels to the ear.")
        appendLine("A TV picture can be black in a screenshot; whether it moved was measured.")
        for (v in listOf(Verdict.PROBLEM, Verdict.UNSURE)) if (run.count(v) > 0) { appendLine(); appendLine(if (v == Verdict.PROBLEM) "== Problems" else "== Can't tell"); for (r in run.results) if (r.verdict == v) appendLine(line(r)) }
        appendLine(); appendLine("== Every step"); for (r in run.results) appendLine(mark.getValue(r.verdict) + line(r))
    }.lineSequence().joinToString("\n") { clean(it) }
    private fun line(r: CheckResult) = listOfNotNull(r.titleEn, r.textEn.ifEmpty { null }, r.details.ifEmpty { null }?.let { "[$it]" }, r.picture?.let { "picture $it" }).joinToString(" · ")
}
