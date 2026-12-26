package com.israeliradio.app.schedule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val ISRAEL: ZoneId = ZoneId.of("Asia/Jerusalem")

data class Program(
    val title: String,
    val host: String? = null,
    val start: Instant,
    val end: Instant? = null,
    val image: String? = null,
    /** True when copied from the same weekday of another week (regular weekly lineup). */
    val typical: Boolean = false,
) {
    fun contains(t: Instant): Boolean = !t.isBefore(start) && (end == null || t.isBefore(end))
}

/** Fills in missing end times from the next program's start. */
fun List<Program>.withEnds(defaultLength: Duration = Duration.ofHours(1)): List<Program> {
    val sorted = sortedBy { it.start }.distinctBy { it.start }
    return sorted.mapIndexed { i, p ->
        val next = sorted.getOrNull(i + 1)?.start
        val end = when {
            next != null && (p.end == null || p.end.isAfter(next)) -> next
            p.end != null -> p.end
            else -> p.start.plus(defaultLength)
        }
        p.copy(end = end)
    }
}

private fun cleanText(s: String?): String? = s?.replace(' ', ' ')?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }

/** Kan: https://www.kan.org.il/umbraco/surface/LoadBroadcastSchedule/LoadSchedule (HTML fragment, times in UTC). */
object KanScheduleParser {
    private val fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")

    fun parse(html: String): List<Program> {
        val doc = Jsoup.parseBodyFragment(html, "https://www.kan.org.il/")
        return doc.select("div.results-item").mapNotNull { item ->
            val utc = item.selectFirst("[data-date-utc]")?.attr("data-date-utc") ?: return@mapNotNull null
            val start = runCatching { LocalDateTime.parse(utc.trim(), fmt).atZone(ZoneId.of("UTC")).toInstant() }.getOrNull()
                ?: return@mapNotNull null
            val title = cleanText(item.selectFirst("h3.program-title")?.text()) ?: return@mapNotNull null
            val desc = cleanText(item.selectFirst(".program-description")?.text())?.takeIf { it != title }
            val img = item.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("http") }
            Program(title = title, host = desc, start = start, image = img)
        }
    }
}

/**
 * Galei Tzahal / Galgalatz weekly grid: https://glz.co.il/<station>/לוח-שידורים
 * Each day starts at 06:00 Israel time; each item's length is in its css class
 * ("hours2" = 2 hours, "hours0_45" = 45 minutes).
 */
object GlzWeekParser {
    private val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yy")
    private val hoursRe = Regex("hours(\\d+)(?:_(\\d+))?")

    fun parse(html: String, baseUrl: String = "https://glz.co.il/"): List<Program> {
        val doc = Jsoup.parse(html, baseUrl)
        val dates = doc.select("dates-carousel .date").mapNotNull {
            runCatching { LocalDate.parse(it.text().trim(), dateFmt) }.getOrNull()
        }
        val days = doc.select("timetable-carousel > div")
        val out = mutableListOf<Program>()
        days.forEachIndexed { i, day ->
            val date = dates.getOrNull(i) ?: return@forEachIndexed
            // Slot lengths are wall-clock time: add them to the local time, then place each in Israel's zone
            // (so the two clock-change nights a year don't shift the rest of the day by an hour).
            var t = date.atTime(6, 0)
            for (li in day.select("ul.list > li")) {
                val m = hoursRe.find(li.className()) ?: continue
                val minutes = m.groupValues[1].toInt() * 60 + (m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0)
                if (minutes <= 0) continue
                val end = t.plusMinutes(minutes.toLong())
                val title = cleanText(li.selectFirst(".name")?.text())
                if (title != null) {
                    out += Program(
                        title = title,
                        host = cleanText(li.selectFirst(".presenter")?.text())?.takeIf { it != title },
                        start = t.atZone(ISRAEL).toInstant(),
                        end = end.atZone(ISRAEL).toInstant(),
                        image = li.selectFirst(".popoverContent img")?.absUrl("src")?.takeIf { it.startsWith("http") }?.let(GlzLiveParser::glzImage),
                    )
                }
                t = end
            }
        }
        return out.sortedBy { it.start }
    }
}

data class LiveSegment(val title: String, val desc: String?, val start: Instant?, val end: Instant?, val image: String? = null)

data class LiveInfo(
    val segments: List<LiveSegment>,
    val nextTitle: String?,
    val refillAt: Instant?,
) {
    fun current(now: Instant): LiveSegment? =
        segments.lastOrNull { (it.start == null || !now.isBefore(it.start)) && (it.end == null || now.isBefore(it.end)) }
            ?: segments.lastOrNull { it.start != null && !now.isBefore(it.start) }

    /**
     * The song playing now, or null during talk/ads. A song whose end time has
     * passed (plus a short grace period for clock differences) is not "now".
     */
    fun currentSong(now: Instant, graceSeconds: Long = 20): LiveSegment? =
        segments.lastOrNull { s ->
            GlzLiveParser.looksLikeSong(s.desc) &&
                (s.start == null || !now.isBefore(s.start)) &&
                (s.end == null || now.isBefore(s.end.plusSeconds(graceSeconds)))
        }

    /** Something that isn't a song (talk, news, a jingle) began after the last song did. */
    fun movedOn(now: Instant): Boolean {
        val song = segments.lastOrNull { GlzLiveParser.looksLikeSong(it.desc) && it.start != null && !now.isBefore(it.start) }?.start ?: return false
        return segments.any { !GlzLiveParser.looksLikeSong(it.desc) && it.start != null && it.start.isAfter(song) && !now.isBefore(it.start) }
    }

    /** Songs that already finished, oldest first. */
    fun pastSongs(now: Instant): List<LiveSegment> =
        segments.filter { GlzLiveParser.looksLikeSong(it.desc) && it.start != null && !now.isBefore(it.start) }
}

/** Galei Tzahal / Galgalatz live info: https://glz.co.il/umbraco/api/playerv2/LiveSchedule?rootId=… */
object GlzLiveParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): LiveInfo {
        val root = json.parseToJsonElement(text).jsonObject
        fun JsonObject.s(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        fun inst(v: String?) = v?.let { runCatching { Instant.parse(it) }.getOrNull() }
        val segs = root["segments"]?.jsonArray?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val title = cleanText(o.s("title")) ?: return@mapNotNull null
            val img = o.s("image")?.let { glzImage(if (it.startsWith("http")) it else "https://glz.co.il" + it) }
            LiveSegment(title, cleanText(o.s("desc")), inst(o.s("startsUtc")), inst(o.s("endsUtc")), img)
        } ?: emptyList()
        val next = (root["nextProgramme"] as? JsonObject)?.let { cleanText(it.s("title")) }
        val refill = (root["refillWindow"] as? JsonObject)?.let { inst(it.s("startUtc")) }
        return LiveInfo(segs, next, refill)
    }

    /**
     * The site's image service can send formats Android can't open ("unimplemented" on the phone):
     * ask it for a plain JPEG.
     */
    fun glzImage(url: String): String =
        if ("glz.co.il/media/" in url && "format=" !in url) url + (if ('?' in url) "&" else "?") + "format=jpg&quality=85" else url

    /** Galgalatz puts "Artist - Song" in desc. */
    fun looksLikeSong(desc: String?): Boolean = desc != null && desc.contains(" - ") && desc.length < 140
}

/** Radius 100FM weekly lineup: https://www.100fm.co.il/broadcast/ (times in Israel time). */
object Fm100Parser {
    private val days = mapOf(
        "ראשון" to DayOfWeek.SUNDAY, "שני" to DayOfWeek.MONDAY, "שלישי" to DayOfWeek.TUESDAY,
        "רביעי" to DayOfWeek.WEDNESDAY, "חמישי" to DayOfWeek.THURSDAY, "שישי" to DayOfWeek.FRIDAY,
        "שבת" to DayOfWeek.SATURDAY,
    )

    data class Slot(val time: LocalTime, val title: String, val host: String?)

    fun parseWeek(html: String): Map<DayOfWeek, List<Slot>> {
        val doc = Jsoup.parse(html)
        val out = mutableMapOf<DayOfWeek, List<Slot>>()
        for (panel in doc.select(".prgrm_acrdon_area .panel")) {
            val heading = cleanText(panel.selectFirst(".panel-title")?.text()) ?: continue
            val dow = days.entries.firstOrNull { heading.endsWith(it.key) || heading.contains("יום ${it.key}") }?.value ?: continue
            val slots = panel.select(".tym_lst li").mapNotNull { li ->
                val time = runCatching { LocalTime.parse(li.selectFirst("span")?.text()?.trim()) }.getOrNull() ?: return@mapNotNull null
                val title = cleanText(li.selectFirst("strong")?.text()) ?: return@mapNotNull null
                val all = cleanText(li.selectFirst("a")?.text()) ?: title
                val host = cleanText(all.removePrefix(title))
                Slot(time, title, host)
            }
            if (slots.isNotEmpty()) out.putIfAbsent(dow, slots)
        }
        return out
    }

    /** Expands the weekly lineup into programs for the given Israel dates. */
    fun expand(week: Map<DayOfWeek, List<Slot>>, dates: List<LocalDate>): List<Program> {
        val out = mutableListOf<Program>()
        for (d in dates) {
            val slots = week[d.dayOfWeek] ?: continue
            var dayOffset = 0L
            var prev: LocalTime? = null
            for (s in slots) {
                if (prev != null && s.time.isBefore(prev)) dayOffset = 1 // after midnight
                prev = s.time
                out += Program(s.title, s.host, d.plusDays(dayOffset).atTime(s.time).atZone(ISRAEL).toInstant(), typical = true)
            }
        }
        return out.withEnds()
    }
}

/** Radio Tel Aviv 102FM weekly lineup: https://www.102fm.co.il/api/getBroadcasts (the site's own data). */
object Fm102Parser {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun parseWeek(text: String): Map<DayOfWeek, List<Fm100Parser.Slot>> {
        val root = runCatching { json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return emptyMap()
        val days = root["data"] as? kotlinx.serialization.json.JsonArray ?: return emptyMap()
        val out = mutableMapOf<DayOfWeek, List<Fm100Parser.Slot>>()
        for (d in days) {
            val o = d as? kotlinx.serialization.json.JsonObject ?: continue
            val dow = runCatching { DayOfWeek.valueOf(o.s("day")!!.uppercase()) }.getOrNull() ?: continue
            val progs = o["programs"] as? kotlinx.serialization.json.JsonArray ?: continue
            val slots = progs.mapNotNull { e ->
                val p = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                val time = runCatching { LocalTime.parse(p.s("start_time")) }.getOrNull() ?: return@mapNotNull null
                val title = cleanText(p.s("show_title")) ?: return@mapNotNull null
                val host = cleanText(p.s("broadcaster_name"))?.takeIf { it != "#" && it != title }
                Fm100Parser.Slot(time, title, host)
            }.sortedBy { it.time }
            if (slots.isNotEmpty()) out[dow] = slots
        }
        return out
    }

    private fun kotlinx.serialization.json.JsonObject.s(k: String): String? =
        (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
}

/** 103FM weekly lineup: https://103fm.maariv.co.il/brodcasts/ */
object Fm103Parser {
    private val days = listOf(
        DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
    )
    private val names = mapOf(
        "ראשון" to DayOfWeek.SUNDAY, "שני" to DayOfWeek.MONDAY, "שלישי" to DayOfWeek.TUESDAY,
        "רביעי" to DayOfWeek.WEDNESDAY, "חמישי" to DayOfWeek.THURSDAY, "שישי" to DayOfWeek.FRIDAY,
        "שבת" to DayOfWeek.SATURDAY,
    )

    fun parseWeek(html: String): Map<DayOfWeek, List<Fm100Parser.Slot>> {
        val doc = Jsoup.parse(html)
        val out = mutableMapOf<DayOfWeek, List<Fm100Parser.Slot>>()
        for (group in doc.select("li.shedule_group_item")) {
            val label = cleanText(group.selectFirst(".shedule_day")?.text()) ?: ""
            val dow = names.entries.firstOrNull { label.endsWith(it.key) }?.value
                ?: group.selectFirst(".shedule_day")?.attr("data-id")?.toIntOrNull()?.let { days.getOrNull(it - 1) }
                ?: continue
            val slots = group.select("li.shedule_day_item").mapNotNull { li ->
                val raw = li.selectFirst(".shedule_time")?.text()?.trim() ?: return@mapNotNull null
                val time = runCatching { LocalTime.parse(raw.padStart(5, '0')) }.getOrNull() ?: return@mapNotNull null
                val title = cleanText(li.selectFirst(".shedule_program_name")?.text()) ?: return@mapNotNull null
                val extra = cleanText(li.selectFirst(".shedule_program_txt")?.text())
                Fm100Parser.Slot(time, title, extra)
            }
            if (slots.isNotEmpty()) out.putIfAbsent(dow, slots)
        }
        return out
    }
}
