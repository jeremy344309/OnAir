package com.israeliradio.app.ui

import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.schedule.ScheduleRepository
import com.israeliradio.app.tv.TvChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** One programme in the grid. Times in milliseconds. */
data class GuideItem(val row: String, val start: Long, val end: Long, val title: String, val about: String? = null, val typical: Boolean = false, /** on now as the station itself says; when it ends isn't known */ val open: Boolean = false)

/** The part of the day the grid begins with. */
internal enum class GuideWhen(val label: Int) { NOW(R.string.now), TONIGHT(R.string.tonight), TOMORROW(R.string.tomorrow), DAY(R.string.pick_day) }

/** Where a day's grid starts and which moment it opens at. Pure, so clock changes can be tested. */
internal object GuideDays {
    /** Hours shown from the start of a day (into the next morning). */
    const val HOURS = 30
    fun start(day: LocalDate, zone: ZoneId): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    fun openAt(w: GuideWhen, day: LocalDate, zone: ZoneId, now: Long): Long = when (w) {
        GuideWhen.NOW -> now - 4 * 60_000L
        GuideWhen.TONIGHT -> day.atTime(LocalTime.of(20, 0)).atZone(zone).toInstant().toEpochMilli()
        else -> day.atTime(LocalTime.of(7, 0)).atZone(zone).toInstant().toEpochMilli()
    }
    fun day(w: GuideWhen, picked: LocalDate?, zone: ZoneId, now: Long): LocalDate {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (w) { GuideWhen.TOMORROW -> today.plusDays(1); GuideWhen.DAY -> picked ?: today; else -> today }
    }
    /** The programmes that show between two times, in order. */
    fun visible(items: List<GuideItem>, from: Long, to: Long): List<GuideItem> {
        if (items.isEmpty()) return items
        var lo = 0; var hi = items.size
        while (lo < hi) { val m = (lo + hi) / 2; if (items[m].end <= from) lo = m + 1 else hi = m }
        val out = ArrayList<GuideItem>(8); var i = lo
        while (i < items.size && items[i].start < to) out += items[i++]
        return out
    }
}

/** A clock time as the phone writes it (14:40 or 2:40 PM). */
@Composable
fun clockTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val h24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current) || isHebrew()
    return Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm a", Locale.ENGLISH))
}

/** "Thursday, 24 Dec". */
@Composable
fun dayName(day: LocalDate): String {
    val l = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return day.format(DateTimeFormatter.ofPattern(if (isHebrew()) "EEEE, d בMMMM" else "EEEE, d MMM", l))
}

/** Whether it is another hour here than in Israel. */
@Composable
internal fun timesDiffer(): Boolean { val now = Instant.ofEpochMilli(rememberNow(60_000)); return ZoneId.systemDefault().rules.getOffset(now) != ISRAEL.rules.getOffset(now) }

/** Whose clock the guide goes by; a press takes the other one. (Only where the two differ.) */
@Composable
private fun ClockPill(israel: Boolean) { val repo = LocalContext.current.container.tvChannels; Pill(stringResource(if (israel) R.string.israel_time else R.string.your_time), false, icon = R.drawable.sym_schedule) { repo.edit { it.copy(israelTime = !it.israelTime) } } }

/** "Now and next", "Tonight" or a day: the choices over a guide. */
private class GuideChoice(val at: GuideWhen, val day: LocalDate, val zone: ZoneId, val now: Long, /** goes up when "Now" (or the same day) is chosen again */ val again: Int)

@Composable
private fun guideChoice(key: String, israel: Boolean, before: @Composable () -> Unit = {}): GuideChoice {
    var whenAt by rememberSaveable(key) { mutableStateOf(GuideWhen.NOW) }
    var pickedDay by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }; var again by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val now = rememberNow(20_000)
    val zone = if (israel && timesDiffer()) ISRAEL else remember { ZoneId.systemDefault() }
    val day = GuideDays.day(whenAt, pickedDay?.let(LocalDate::parse), zone, now)
    val sight = chosenInSight(whenAt to day)
    Row(Modifier.horizontalScroll(sight.scroll).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        before()
        for (w in GuideWhen.entries) Pill(if (w == GuideWhen.DAY && whenAt == w) dayName(day) else stringResource(if (w == GuideWhen.NOW) R.string.now_and_next else w.label), whenAt == w, if (whenAt == w) sight.here else Modifier) { if (w == GuideWhen.DAY) picking = true else { whenAt = w; again++ } }
    }
    if (picking) DayPicker(zone, now, day, { picking = false }) { d -> pickedDay = d.toString(); whenAt = GuideWhen.DAY; again++ }
    return GuideChoice(whenAt, day, zone, now, again)
}

/** The day in words, and the other way to look at the guide. */
@Composable
private fun GuideHead(day: LocalDate, zone: ZoneId, timeline: Boolean, onSwitch: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(dayName(day) + if (zone == ISRAEL && ZoneId.systemDefault() != ISRAEL) ", " + stringResource(R.string.israel_time) else "", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        TextButton(onClick = onSwitch) { Text(stringResource(if (timeline) R.string.show_as_list else R.string.show_as_timeline)) }
    }
}

/**
 * The guide as a list: what is on and what comes next on each channel, or the evening of another day.
 * A tap on a programme opens its details; one on the channel's logo plays it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GuideList(
    rows: List<Pair<String, String>>, items: Map<String, List<GuideItem>>, failed: Set<String>, at: GuideWhen, day: LocalDate, zone: ZoneId, now: Long, key: String,
    icon: @Composable (String) -> Unit, rowLabel: Int, onRow: (String) -> Unit, onRowHold: ((String) -> Unit)? = null, onRetry: (() -> Unit)? = null, onItem: (GuideItem) -> Unit,
) {
    val state = rememberLazyListState()
    var whole by remember { mutableStateOf<String?>(null) }
    // (To the top when another day is chosen; not when you come back to it.)
    var seen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(key) }
    LaunchedEffect(key) { if (key != seen) { seen = key; state.scrollToItem(0) } }
    val evening = remember(day, zone) { GuideDays.start(day, zone).let { day.atTime(LocalTime.of(20, 0)).atZone(zone).toInstant().toEpochMilli() } }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        items(rows, key = { it.first }) { (id, name) ->
            val list = items[id]
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                val label = stringResource(rowLabel, name)
                Box(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(14.dp)).combinedClickable(onClickLabel = label, onLongClick = onRowHold?.let { h -> { h(id) } }, onLongClickLabel = if (onRowHold != null) stringResource(R.string.more_options) else null) { onRow(id) }.semantics { contentDescription = label }.padding(4.dp)) { icon(id) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.labelLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = label) { onRow(id) }.padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 2.dp))
                    when {
                        id in failed && list == null -> Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { RowNote(R.string.schedule_error) }; if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) } }
                        list == null -> Box(Modifier.padding(6.dp)) { RowNote(R.string.loading) }
                        at == GuideWhen.NOW -> {
                            val i = list.indexOfFirst { now in it.start until it.end }; val on = list.getOrNull(i); val next = list.firstOrNull { it.start > now }
                            if (on == null && next == null) Box(Modifier.padding(6.dp)) { RowNote(R.string.no_schedule_short) }
                            if (on != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onItem(on) }.padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(usually(on), style = MaterialTheme.typography.titleMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!on.open) Row(Modifier.padding(top = 5.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ProgressLine(((now - on.start).toFloat() / (on.end - on.start).coerceAtLeast(1)), Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
                                    Text(minLeft(((on.end - now + 59_999) / 60_000).toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (next != null) ProgramLine(next, zone, onItem)
                        }
                        else -> {
                            // (Late in the evening: not what is over.)
                            val since = if (at == GuideWhen.TONIGHT) maxOf(evening, now) else evening
                            val some = remember(list, since) { list.filter { it.end > since }.take(4) }
                            if (some.isEmpty()) Box(Modifier.padding(6.dp)) { RowNote(R.string.no_schedule_short) }
                            for (p in some) ProgramLine(p, zone, onItem)
                            if (list.size > some.size && (at != GuideWhen.TONIGHT || some.isEmpty())) TextButton(onClick = { whole = id }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(stringResource(R.string.whole_day)) }
                        }
                    }
                }
            }
        }
    }
    whole?.let { id ->
        TvSheet({ whole = null }) {
            Text(rows.firstOrNull { it.first == id }?.second.orEmpty(), style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp))
            Text(dayName(day), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 18.dp), contentPadding = PaddingValues(bottom = 24.dp)) { items(items[id].orEmpty(), key = { it.start }) { p -> ProgramLine(p, zone) { whole = null; onItem(it) } } }
        }
    }
}

/** "Morning show (usually)": from the station's usual week, when it doesn't publish this very day. */
@Composable
internal fun usually(p: GuideItem): String = if (p.typical) stringResource(R.string.usually_fmt, own(p.title)) else p.title

@Composable
private fun ProgramLine(p: GuideItem, zone: ZoneId, onItem: (GuideItem) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onItem(p) }.heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clockTime(p.start, zone), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
        Text(usually(p), style = MaterialTheme.typography.bodyMedium.besideTime(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** The TV tab's guide: the channels the filter lets through down the side, time across. */
@Composable
fun TvGuidePage(onFilter: () -> Unit, onMore: (TvChannel) -> Unit, onPlay: (TvChannel, List<TvChannel>) -> Unit) {
    val c = LocalContext.current.container; val hebrew = isHebrew()
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val b = rememberBrowse()
    val sports = rememberSports(prefs.guideSport != null)
    val channels = remember(b, prefs.guideCountry, prefs.guideCategory, prefs.guideSport, sports) { b.list(prefs.guideCountry, prefs.guideCategory, prefs.guideSport, sports) }
    val byId = remember(channels) { channels.associateBy { it.id } }
    var detail by remember { mutableStateOf<GuideItem?>(null) }
    val place = listOfNotNull(prefs.guideCountry?.let { placeName(it) }, prefs.guideCategory?.let { k -> prefs.guideSport?.let { subName(it) } ?: categoryName(k, prefs.groupNames) }, filterText(prefs.filter).takeIf { prefs.filter.active })
    val chosen = place.isNotEmpty(); val all = stringResource(R.string.all_channels)
    Column(Modifier.fillMaxSize()) {
        val apart = timesDiffer()
        val g = guideChoice("tv", prefs.israelTime) { Pill(if (chosen) place.joinToString(", ") else all, chosen, icon = R.drawable.ic_filter, onClick = onFilter); if (apart) ClockPill(prefs.israelTime) }
        GuideWaits(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp))
        val from = remember(g.day, g.zone) { GuideDays.start(g.day, g.zone) }; val to = from + GuideDays.HOURS * 3600_000L
        val items = tvItems(from, to, channels)
        if (channels.isEmpty()) { MessageBox(stringResource(R.string.filter_nothing)); TextButton(onClick = onFilter, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.filter_title)) }; return@Column }
        GuideHead(g.day, g.zone, prefs.guideTimeline) { c.tvChannels.edit { it.copy(guideTimeline = !prefs.guideTimeline) } }
        val rows = remember(channels, hebrew) { channels.map { it.id to it.displayName(hebrew) } }; val key = "${g.at}|${g.day}|${g.zone}|${g.again}"
        if (!prefs.guideTimeline) GuideList(rows, items.first, items.second, g.at, g.day, g.zone, g.now, key, icon = { id -> byId[id]?.let { ChannelLogo(it, 46.dp) } }, rowLabel = R.string.watch_fmt, onRow = { id -> byId[id]?.let { onPlay(it, channels) } }, onRowHold = { id -> byId[id]?.let(onMore) }) { detail = it }
        else GuideGrid(
            rows, items.first, items.second, from, to, g.zone, g.now, opensAt = GuideDays.openAt(g.at, g.day, g.zone, g.now), key = "${g.at}|${g.day}|${g.zone}|${g.again}", dayLabel = g.zone == ISRAEL,
            icon = { id -> byId[id]?.let { ChannelLogo(it, 34.dp) } }, onRow = { id -> byId[id]?.let { onPlay(it, channels) } }, onRowHold = { id -> byId[id]?.let(onMore) }, onItem = { detail = it },
        )
        detail?.let { p -> byId[p.row]?.let { ch -> ProgramSheet(p, ch.displayName(hebrew), g.zone, g.now, onPlay = { detail = null; onPlay(ch, channels) }) { detail = null } } }
    }
}

/** The Radio tab's guide: every station that has a schedule. */
@Composable
fun RadioGuidePage(vm: PlayerViewModel) {
    val c = LocalContext.current.container; val hebrew = isHebrew()
    var station by rememberSaveable { mutableStateOf<String?>(null) }
    val user by vm.user.collectAsStateWithLifecycle(); val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val stations = remember(user.favorites) {
        val all = c.catalog.withSchedule().filter { it.schedule != null }
        (user.favorites.filter { f -> all.any { it.id == f.id } } + all).distinctBy { it.id }
    }
    BackHandler(enabled = station != null) { station = null }
    stations.firstOrNull { it.id == station }?.let { open ->
        Column(Modifier.fillMaxSize()) {
            OnAirTopBar(open.displayName(hebrew), onBack = { station = null }) { PlayNamed { vm.play(open) } }
            StationSchedule(open)
        }
        return
    }
    var detail by remember { mutableStateOf<GuideItem?>(null) }
    Column(Modifier.fillMaxSize()) {
        val apart = timesDiffer()
        val g = guideChoice("radio", prefs.israelTime) { if (apart) ClockPill(prefs.israelTime) }
        val from = remember(g.day, g.zone) { GuideDays.start(g.day, g.zone) }; val to = from + GuideDays.HOURS * 3600_000L
        var tries by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val items = radioItems(stations, from, to, tries)
        GuideHead(g.day, g.zone, prefs.guideTimeline) { c.tvChannels.edit { it.copy(guideTimeline = !prefs.guideTimeline) } }
        val rows = remember(stations, hebrew) { stations.map { it.id to it.displayName(hebrew) } }
        if (!prefs.guideTimeline) GuideList(rows, items.first, items.second, g.at, g.day, g.zone, g.now, "${g.at}|${g.day}|${g.zone}|${g.again}", icon = { id -> stations.firstOrNull { it.id == id }?.let { StationLogo(it, 46.dp) } }, rowLabel = R.string.schedule_of_fmt, onRow = { station = it }, onRetry = { tries++ }) { detail = it }
        else GuideGrid(
            rows, items.first, items.second, from, to, g.zone, g.now, opensAt = GuideDays.openAt(g.at, g.day, g.zone, g.now), key = "${g.at}|${g.day}|${g.zone}|${g.again}", dayLabel = g.zone == ISRAEL,
            icon = { id -> stations.firstOrNull { it.id == id }?.let { StationLogo(it, 34.dp) } }, onRow = { station = it }, onItem = { detail = it },
        )
        detail?.let { p -> stations.firstOrNull { it.id == p.row }?.let { st -> ProgramSheet(p, st.displayName(hebrew), g.zone, g.now, onPlay = { detail = null; vm.play(st) }) { detail = null } } }
    }
}

@Composable
private fun PlayNamed(onPlay: () -> Unit) { FilledTonalButton(onClick = onPlay, modifier = Modifier.padding(end = 12.dp)) { Text(stringResource(R.string.play)) } }

/** Radio schedules, station by station as they arrive; second: rows that couldn't be loaded. */
@Composable
internal fun radioItems(stations: List<Station>, from: Long, to: Long, /** another number: those that failed are asked again */ tries: Int = 0): Pair<Map<String, List<GuideItem>>, Set<String>> {
    val c = LocalContext.current.container
    val out = remember(from) { mutableStateMapOf<String, List<GuideItem>>() }
    val bad = remember(from) { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(from, stations.map { it.id }, tries) {
        for (st in stations) launch {
            // (Asked again: only those that failed; the others just go on being kept up to date.)
            if (tries == 0 || bad.remove(st.id) != null || st.id !in out) try {
                out[st.id] = c.schedules.programsBetween(st, Instant.ofEpochMilli(from), Instant.ofEpochMilli(to)).filterNot { ScheduleRepository.isShortItem(it) }
                    .map { GuideItem(st.id, it.start.toEpochMilli(), it.end?.toEpochMilli() ?: (it.start.toEpochMilli() + 3600_000L), it.title, it.host, it.typical) }.sortedBy { it.start }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { bad[st.id] = true }
            // Nothing in the schedule for this moment: what the station says is on, as in the player.
            while (true) {
                val now = System.currentTimeMillis(); if (now !in from until to) break
                val known = out[st.id].orEmpty().filter { !it.open }
                if (known.any { now in it.start until it.end }) break
                val on = try { c.schedules.onNow(st) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: break
                val end = on.end?.toEpochMilli()?.takeIf { it > now }
                out[st.id] = (known.filter { (it.start > now || it.end <= now) && it.start != minOf(on.start.toEpochMilli(), now) } + GuideItem(st.id, minOf(on.start.toEpochMilli(), now), end ?: (now + 30 * 60_000L), on.title, on.host, open = end == null)).sortedBy { it.start }
                kotlinx.coroutines.delay(120_000)
            }
        }
    }
    return out to bad.keys
}

@Composable
internal fun tvItems(from: Long, to: Long, channels: List<TvChannel>): Pair<Map<String, List<GuideItem>>, Set<String>> {
    val c = LocalContext.current.container
    val version by c.tvGuide.version.collectAsStateWithLifecycle()
    val list by produceState<Map<String, List<GuideItem>>?>(null, from, version, channels) {
        value = runCatching { c.tvGuide.programs(from, to, channels.map { it.id }) }.getOrDefault(emptyMap()).mapValues { (id, l) -> l.map { GuideItem(id, it.start, it.end, it.title, it.text) } }
    }
    val got = list ?: return emptyMap<String, List<GuideItem>>() to emptySet()
    return remember(got, channels) { channels.associate { it.id to got[it.id].orEmpty() } } to emptySet()
}

/** Where the remote is in the grid. */
class GuideCursor(val row: String?, val item: GuideItem?, val active: Boolean)

/** How far the grid is scrolled sideways, in pixels; shared by all its rows. */
private class Sideways(val max: Float) { var x by mutableFloatStateOf(0f) }

/**
 * The grid itself. Only the rows and programmes in sight exist, however long the guide is; a
 * programme that began earlier keeps its name in sight at the edge.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GuideGrid(
    rows: List<Pair<String, String>>, items: Map<String, List<GuideItem>>, failed: Set<String>, from: Long, to: Long, zone: ZoneId, now: Long,
    opensAt: Long, key: String, dayLabel: Boolean, icon: @Composable (String) -> Unit, onRow: (String) -> Unit, onRowHold: ((String) -> Unit)? = null, onItem: (GuideItem) -> Unit,
    /** With a remote: the row and the programme it is on. The grid moves to keep them in sight; nothing in it takes a touch. */
    remote: GuideCursor? = null,
) {
    val density = LocalDensity.current
    val grow = density.fontScale.coerceIn(1f, 1.6f)
    val perMin = with(density) { 2.5.dp.toPx() } * grow
    val names = 88.dp * (1 + (grow - 1) * .7f)
    val rowHeight = 68.dp * (1 + (grow - 1) * .9f)
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = 8.dp)) {
        val width = with(density) { (maxWidth - names - 16.dp).toPx() }
        val side = remember(from, width, perMin) { Sideways(((to - from) / 60_000f * perMin - width).coerceAtLeast(0f)) }
        LaunchedEffect(key, side) { side.x = ((opensAt - from) / 60_000f * perMin).coerceIn(0f, side.max) }
        val listState = rememberLazyListState()
        if (remote != null) LaunchedEffect(remote.row, remote.item?.start, side) {
            val i = rows.indexOfFirst { it.first == remote.row }
            val seen = listState.layoutInfo.visibleItemsInfo
            if (i >= 0 && seen.none { it.index == i && it.offset >= 0 && it.offset + it.size <= listState.layoutInfo.viewportEndOffset }) listState.animateScrollToItem((i - 1).coerceAtLeast(0))
            val p = remote.item ?: return@LaunchedEffect
            val a = (p.start - from) / 60_000f * perMin; val b = (p.end - from) / 60_000f * perMin
            val to2 = if (a < side.x) maxOf(a, minOf(side.x, ((now - from) / 60_000f * perMin) - 10f)).coerceAtMost(side.x) else if (b > side.x + width) minOf(a, b - width) else side.x
            if (to2 != side.x) animate(side.x, to2.coerceIn(0f, side.max)) { v, _ -> side.x = v }
        }
        val dir = LocalLayoutDirection.current
        val scroll = remember(side) { ScrollableState { d -> val old = side.x; side.x = (old + d).coerceIn(0f, side.max); side.x - old } }
        fun at(px: Float) = from + (px / perMin * 60_000f).toLong()
        val leftDay by remember(side, zone) { derivedStateOf { Instant.ofEpochMilli(at(side.x + 1f)).atZone(zone).toLocalDate() } }
        // (A mouse pulls it along, or presses the arrows beside the hours.)
        val pull = if (!com.israeliradio.app.Here.COMPUTER) Modifier else Modifier.draggable(androidx.compose.foundation.gestures.rememberDraggableState { d -> side.x = (side.x + if (dir == androidx.compose.ui.unit.LayoutDirection.Rtl) d else -d).coerceIn(0f, side.max) }, Orientation.Horizontal)
        val arrows = androidx.compose.runtime.rememberCoroutineScope()
        Column(Modifier.fillMaxSize().scrollable(scroll, Orientation.Horizontal, reverseDirection = ScrollableDefaults.reverseDirection(dir, Orientation.Horizontal, false)).then(pull)) {
            // The day in words (it changes when you scroll past midnight) and the half hours.
            Text(
                dayName(leftDay) + if (dayLabel) " · " + stringResource(R.string.israel_time) else "",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp).height(30.dp * grow), verticalAlignment = Alignment.CenterVertically) {
                if (!com.israeliradio.app.Here.COMPUTER) Spacer(Modifier.width(names)) else Row(Modifier.width(names), androidx.compose.foundation.layout.Arrangement.End) { for (on in listOf(false, true)) {
                    val can = if (on) side.x < side.max else side.x > 0f
                    androidx.compose.material3.IconButton(onClick = { arrows.launch { animate(side.x, (side.x + width * if (on) .7f else -.7f).coerceIn(0f, side.max)) { v, _ -> side.x = v } } }, enabled = can, modifier = Modifier.size(30.dp)) {
                        Icon(painterResource(R.drawable.ic_chevron_right), stringResource(if (on) R.string.later_word else R.string.earlier_word), Modifier.size(22.dp).graphicsLayer { rotationZ = if (on != (dir == androidx.compose.ui.unit.LayoutDirection.Rtl)) 0f else 180f }) } } }
                TimeRuler(side, from, to, zone, perMin, width, now)
            }
            Box(Modifier.weight(1f)) {
                // The red line at this moment, behind everything (a programme that is on draws its own piece of it, under its words).
                Layout(
                    { Box(Modifier.width(2.dp).fillMaxHeight().background(NOW_RED)) }, Modifier.fillMaxSize().padding(start = 16.dp + names).clipToBounds(),
                ) { m, cons ->
                    val line = m.first().measure(Constraints(maxWidth = cons.maxWidth, minHeight = cons.maxHeight, maxHeight = cons.maxHeight))
                    layout(cons.maxWidth, cons.maxHeight) {
                        val x = ((now - from) / 60_000f * perMin - side.x).toInt()
                        if (now in from..to && x >= 0 && x < cons.maxWidth) line.placeRelative(x, 0)
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(rows, key = { it.first }) { (id, name) ->
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 6.dp).height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
                            val on = remote?.active == true && remote.row == id
                            Box(Modifier.width(names).fillMaxHeight().clip(RoundedCornerShape(10.dp)).then(if (remote == null) Modifier.combinedClickable(onLongClick = onRowHold?.let { h -> { h(id) } }, onLongClickLabel = if (onRowHold != null) stringResource(R.string.more_options) else null) { onRow(id) } else if (on && remote.item == null) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier).padding(end = 6.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    icon(id)
                                    Text(name, color = if (on && remote.item == null) MaterialTheme.colorScheme.onPrimary else androidx.compose.ui.graphics.Color.Unspecified, style = MaterialTheme.typography.labelSmall.byContent(), maxLines = if (grow > 1.2f) 1 else 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                            val list = items[id]
                            when {
                                id in failed -> Box(Modifier.padding(start = 20.dp)) { RowNote(R.string.schedule_error) }
                                list == null -> Box(Modifier.padding(start = 20.dp)) { RowNote(R.string.loading) }
                                list.isEmpty() -> Box(Modifier.padding(start = 20.dp)) { RowNote(R.string.no_schedule_channel) }
                                else -> GuideRow(list, side, from, zone, perMin, width, now, remote?.item?.takeIf { on }?.start, onItem.takeIf { remote == null })
                            }
                        }
                    }
                }
            }
        }
    }
}

private val NOW_RED = Color(0xFFFF8A75)

@Composable
private fun RowNote(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun TimeRuler(side: Sideways, from: Long, to: Long, zone: ZoneId, perMin: Float, width: Float, now: Long) {
    val half = 30 * 60_000L
    val first by remember(side, from) { derivedStateOf { ((side.x / perMin) / 30f).toInt() } }
    val count = (width / perMin / 30f).toInt() + 2
    val marks = (first..first + count).map { from + it * half }.filter { it <= to }
    Layout(
        content = {
            for (t in marks) Text(clockTime(t, zone), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(stringResource(R.string.now), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = NOW_RED, maxLines = 1)
        },
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) { m, cons ->
        val p = m.map { it.measure(Constraints()) }
        layout(cons.maxWidth, cons.maxHeight) {
            val nowX = ((now - from) / 60_000f * perMin - side.x).toInt()
            val label = p.last(); val showNow = now in from..to && nowX > -label.width / 2 && nowX < cons.maxWidth
            val nowAt = nowX.coerceAtLeast(0)
            marks.forEachIndexed { i, t ->
                val x = ((t - from) / 60_000f * perMin - side.x).toInt()
                // (A half hour that "Now" would cover is left out.)
                if (!showNow || x >= nowAt + label.width + 12 || x + p[i].width <= nowAt - 8) p[i].placeRelative(x, (cons.maxHeight - p[i].height) / 2)
            }
            if (showNow) label.placeRelative(nowAt, (cons.maxHeight - label.height) / 2)
        }
    }
}

@Composable
private fun GuideRow(list: List<GuideItem>, side: Sideways, from: Long, zone: ZoneId, perMin: Float, width: Float, now: Long, chosen: Long?, onItem: ((GuideItem) -> Unit)?) {
    // Which programmes are in sight changes only now and then while scrolling; their places are set in the layout below.
    val shown by remember(list, side, from) {
        derivedStateOf {
            val step = width / 2
            val a = (side.x / step).toInt() * step
            GuideDays.visible(list, from + (a / perMin * 60_000f).toLong(), from + ((a + width + step) / perMin * 60_000f).toLong())
        }
    }
    val gap = with(LocalDensity.current) { 4.dp.toPx() }
    Layout(
        content = {
            for (p in shown) androidx.compose.runtime.key(p.start) {
                val on = now in p.start until p.end; val here = chosen == p.start
                val c = MaterialTheme.colorScheme
                val times = clockTime(p.start, zone) + "–" + clockTime(p.end, zone)
                val left = if (on) minLeft(((p.end - now + 59_999) / 60_000).toInt()) else null
                val spoken = listOfNotNull(p.title, left, times).joinToString(", ")
                Box(
                    Modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp))
                        .background(if (here) c.primary else if (on) c.primaryContainer else c.surfaceContainerHigh)
                        // How much of it is over already.
                        .then(if (on) Modifier.drawBehind {
                            val a = ((p.start - from) / 60_000f * perMin - side.x).coerceAtLeast(0f); val w = ((now - from) / 60_000f * perMin - side.x - a).coerceIn(0f, size.width)
                            if (!here) drawRect(c.primary.copy(alpha = .28f), androidx.compose.ui.geometry.Offset(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else 0f, 0f), androidx.compose.ui.geometry.Size(w, size.height))
                            if (w > 0f && w < size.width) drawRect(NOW_RED.copy(alpha = .75f), androidx.compose.ui.geometry.Offset(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else w, 0f), androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                        } else Modifier)
                        .then(if (onItem != null) Modifier.clickable { onItem(p) } else Modifier).semantics { contentDescription = spoken }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val fg = if (here) c.onPrimary else if (on) c.onPrimaryContainer else c.onSurface
                    // (Only a sliver of it is left on the screen: a letter or two would say nothing.)
                    Column(Modifier.layout { m, cons -> if (cons.maxWidth < 26.dp.roundToPx()) layout(0, 0) {} else m.measure(cons).let { layout(it.width, it.height) { it.placeRelative(0, 0) } } }) {
                        Text(p.title, style = MaterialTheme.typography.bodyMedium.byContent(), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg)
                        Text(left ?: clockTime(p.start, zone), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg.copy(alpha = .8f), modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize().clipToBounds(),
    ) { m, cons ->
        val x0 = side.x
        val placed = m.mapIndexed { i, it ->
            val p = shown[i]
            val a = ((p.start - from) / 60_000f * perMin - x0).coerceAtLeast(0f); val b = ((p.end - from) / 60_000f * perMin - x0).coerceAtMost(cons.maxWidth + 400f)
            val w = (b - a - gap).toInt()
            if (w <= 0) null else a.toInt() to it.measure(Constraints.fixed(w, cons.maxHeight))
        }
        layout(cons.maxWidth, cons.maxHeight) { for (x in placed) x?.second?.placeRelative(x.first, 0) }
    }
}

/** The next eight days, by name. */
@Composable
internal fun DayPicker(zone: ZoneId, now: Long, day: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    ChoiceDialog(stringResource(R.string.pick_day), (0L..7L).map { n ->
        val d = today.plusDays(n)
        ChoiceOption(d, dayName(d), if (n == 0L) stringResource(R.string.today) else if (n == 1L) stringResource(R.string.tomorrow) else null)
    }, day, onDismiss, onPick = onPick)
}

/** A programme's details and "Play". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramSheet(p: GuideItem, channel: String, zone: ZoneId, now: Long, onPlay: () -> Unit, onClose: () -> Unit) {
    val local = ZoneId.systemDefault()
    TvSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.title, style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold)
            Text(channel, style = MaterialTheme.typography.titleMedium.byContent(), color = MaterialTheme.colorScheme.primary)
            val start = Instant.ofEpochMilli(p.start)
            val both = local.rules.getOffset(start) != zone.rules.getOffset(start) || zone != ISRAEL && local.rules.getOffset(start) != ISRAEL.rules.getOffset(start)
            @Composable fun line(z: ZoneId) = dayName(start.atZone(z).toLocalDate()) + ", " + ltr(clockTime(p.start, z) + " – " + clockTime(p.end, z))
            if (both) {
                Text(stringResource(R.string.your_time_fmt, line(local)), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.israel_time_line_fmt, line(ISRAEL)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Text(line(local), style = MaterialTheme.typography.bodyLarge)
            p.about?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent()) }
            if (p.typical) Text(stringResource(R.string.schedule_typical), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(colors = mainButton(), onClick = onPlay, modifier = Modifier.padding(top = 8.dp)) { Text(if (now in p.start until p.end) stringResource(R.string.play) else stringResource(R.string.play_channel_now_fmt, channel)) }
        }
    }
}
