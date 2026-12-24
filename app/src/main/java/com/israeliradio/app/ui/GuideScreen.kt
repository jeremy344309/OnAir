package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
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
data class GuideItem(val row: String, val start: Long, val end: Long, val title: String, val about: String? = null, val typical: Boolean = false)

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

/** The Guide tab: every station (or TV channel) down the side, time across, from now on. */
@Composable
fun GuideScreen(vm: PlayerViewModel, tvOn: Boolean, showTv: Boolean, onShowTv: (Boolean) -> Unit, onPlayTv: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    val tv = tvOn && showTv
    var station by rememberSaveable { mutableStateOf<String?>(null) }
    val user by vm.user.collectAsStateWithLifecycle()
    val stations = remember(user.favorites) {
        val all = c.catalog.withSchedule().filter { it.schedule != null }
        (user.favorites.filter { f -> all.any { it.id == f.id } } + all).distinctBy { it.id }
    }
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle()
    BackHandler(enabled = station != null) { station = null }
    val open = stations.firstOrNull { it.id == station }
    if (open != null && !tv) {
        Column(Modifier.fillMaxSize()) {
            OnAirTopBar(open.displayName(isHebrew()), onBack = { station = null }) { PlayNamed { vm.play(open) } }
            StationSchedule(open)
        }
        return
    }
    var whenAt by rememberSaveable { mutableStateOf(GuideWhen.NOW) }
    var pickedDay by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val zone = if (tv) remember { ZoneId.systemDefault() } else ISRAEL
    val now = rememberNow(20_000)
    val day = GuideDays.day(whenAt, pickedDay?.let(LocalDate::parse), zone, now)
    var detail by remember { mutableStateOf<GuideItem?>(null) }
    val hebrew = isHebrew()

    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.tab_guide)) {
            if (tvOn) CappedText(1.3f) {
                SingleChoiceSegmentedButtonRow(Modifier.padding(end = 12.dp)) {
                    listOf(false to R.string.guide_radio, true to R.string.tab_tv).forEachIndexed { i, (v, label) ->
                        SegmentedButton(selected = tv == v, onClick = { onShowTv(v) }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(stringResource(label), maxLines = 1) }
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (w in GuideWhen.entries) FilterChip(
                selected = whenAt == w, onClick = { if (w == GuideWhen.DAY) picking = true else whenAt = w },
                label = { Text(if (w == GuideWhen.DAY && whenAt == w) dayName(day) else stringResource(w.label)) },
            )
        }
        val rows: List<Pair<String, String>> = if (tv) channels.map { it.id to it.displayName(hebrew) } else stations.map { it.id to it.displayName(hebrew) }
        val from = remember(day, zone) { GuideDays.start(day, zone) }
        val to = from + GuideDays.HOURS * 3600_000L
        val items = if (tv) tvItems(from, to) else radioItems(stations, from, to)
        if (tv && channels.isEmpty()) { MessageBox(stringResource(R.string.tv_guide_needs_channels)); return@Column }
        GuideGrid(
            rows, items.first, items.second, from, to, zone, now, opensAt = GuideDays.openAt(whenAt, day, zone, now), key = "$whenAt|$day|$tv", dayLabel = !tv,
            onRow = { id -> if (tv) channels.firstOrNull { it.id == id }?.let(onPlayTv) else station = id }, onItem = { detail = it },
        )
    }
    if (picking) DayPicker(zone, now, day, onDismiss = { picking = false }) { d -> pickedDay = d.toString(); whenAt = GuideWhen.DAY; picking = false }
    detail?.let { p ->
        val name = if (tv) channels.firstOrNull { it.id == p.row }?.displayName(hebrew) else stations.firstOrNull { it.id == p.row }?.displayName(hebrew)
        ProgramSheet(p, name.orEmpty(), zone, now, onPlay = {
            detail = null
            if (tv) channels.firstOrNull { it.id == p.row }?.let(onPlayTv) else stations.firstOrNull { it.id == p.row }?.let(vm::play)
        }) { detail = null }
    }
}

@Composable
private fun PlayNamed(onPlay: () -> Unit) { androidx.compose.material3.FilledTonalButton(onClick = onPlay, modifier = Modifier.padding(end = 12.dp)) { Text(stringResource(R.string.play)) } }

/** Radio schedules, station by station as they arrive; second: rows that couldn't be loaded. */
@Composable
internal fun radioItems(stations: List<Station>, from: Long, to: Long): Pair<Map<String, List<GuideItem>>, Set<String>> {
    val c = LocalContext.current.container
    val out = remember(from) { mutableStateMapOf<String, List<GuideItem>>() }
    val bad = remember(from) { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(from, stations.map { it.id }) {
        for (st in stations) launch {
            try {
                out[st.id] = c.schedules.programsBetween(st, Instant.ofEpochMilli(from), Instant.ofEpochMilli(to)).filterNot { ScheduleRepository.isShortItem(it) }
                    .map { GuideItem(st.id, it.start.toEpochMilli(), it.end?.toEpochMilli() ?: (it.start.toEpochMilli() + 3600_000L), it.title, it.host, it.typical) }.sortedBy { it.start }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { bad[st.id] = true }
        }
    }
    return out to bad.keys
}

@Composable
internal fun tvItems(from: Long, to: Long): Pair<Map<String, List<GuideItem>>, Set<String>> {
    val c = LocalContext.current.container
    val version by c.tvGuide.version.collectAsStateWithLifecycle()
    val list by produceState<Map<String, List<GuideItem>>?>(null, from, version) {
        value = runCatching { c.tvGuide.programs(from, to) }.getOrDefault(emptyMap()).mapValues { (id, l) -> l.map { GuideItem(id, it.start, it.end, it.title, it.text) } }
    }
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle()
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
@Composable
internal fun GuideGrid(
    rows: List<Pair<String, String>>, items: Map<String, List<GuideItem>>, failed: Set<String>, from: Long, to: Long, zone: ZoneId, now: Long,
    opensAt: Long, key: String, dayLabel: Boolean, onRow: (String) -> Unit, onItem: (GuideItem) -> Unit,
    /** With a remote: the row and the programme it is on. The grid moves to keep them in sight; nothing in it takes a touch. */
    remote: GuideCursor? = null,
) {
    val density = LocalDensity.current
    val grow = density.fontScale.coerceIn(1f, 1.6f)
    val perMin = with(density) { 2.5.dp.toPx() } * grow
    val names = 96.dp * grow
    val rowHeight = 58.dp * grow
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
        Column(Modifier.fillMaxSize().scrollable(scroll, Orientation.Horizontal, reverseDirection = ScrollableDefaults.reverseDirection(dir, Orientation.Horizontal, false))) {
            // The day in words (it changes when you scroll past midnight) and the half hours.
            Text(
                dayName(leftDay) + if (dayLabel) " · " + stringResource(R.string.israel_time) else "",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp),
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp).height(30.dp * grow), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(names))
                TimeRuler(side, from, to, zone, perMin, width, now)
            }
            Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(rows, key = { it.first }) { (id, name) ->
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 6.dp).height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
                            val on = remote?.active == true && remote.row == id
                            Box(Modifier.width(names).fillMaxHeight().clip(RoundedCornerShape(10.dp)).then(if (remote == null) Modifier.clickable { onRow(id) } else if (on && remote.item == null) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
                                Text(name, color = if (on && remote.item == null) MaterialTheme.colorScheme.onPrimary else androidx.compose.ui.graphics.Color.Unspecified, style = MaterialTheme.typography.titleSmall.byContent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            val list = items[id]
                            when {
                                id in failed -> RowNote(R.string.schedule_error)
                                list == null -> RowNote(R.string.loading)
                                list.isEmpty() -> RowNote(R.string.no_schedule_channel)
                                else -> GuideRow(list, side, from, perMin, width, now, remote?.item?.takeIf { on }?.start, onItem.takeIf { remote == null })
                            }
                        }
                    }
                }
                // The red line at this moment.
                Layout(
                    { Box(Modifier.width(2.dp).fillMaxHeight().background(NOW_RED)) }, Modifier.fillMaxSize().padding(start = 16.dp + names).clipToBounds(),
                ) { m, cons ->
                    val line = m.first().measure(Constraints(maxWidth = cons.maxWidth, minHeight = cons.maxHeight, maxHeight = cons.maxHeight))
                    layout(cons.maxWidth, cons.maxHeight) {
                        val x = ((now - from) / 60_000f * perMin - side.x).toInt()
                        if (now in from..to && x >= 0 && x < cons.maxWidth) line.placeRelative(x, 0)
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
private fun GuideRow(list: List<GuideItem>, side: Sideways, from: Long, perMin: Float, width: Float, now: Long, chosen: Long?, onItem: ((GuideItem) -> Unit)?) {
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
                val times = clockTime(p.start) + "–" + clockTime(p.end)
                val spoken = p.title + ", " + times
                Box(
                    Modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp))
                        .background(if (here) c.primary else if (on) c.primaryContainer else c.surfaceContainerHigh)
                        .then(if (onItem != null) Modifier.clickable { onItem(p) } else Modifier).semantics { contentDescription = spoken }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        p.title, style = MaterialTheme.typography.bodyMedium.byContent(), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (here) c.onPrimary else if (on) c.onPrimaryContainer else c.onSurface,
                    )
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
    }, day, onDismiss, onPick)
}

/** A programme's details and "Play". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramSheet(p: GuideItem, channel: String, zone: ZoneId, now: Long, onPlay: () -> Unit, onClose: () -> Unit) {
    val local = ZoneId.systemDefault()
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text((if (p.typical) "~ " else "") + p.title, style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold)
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
            Button(onClick = onPlay, modifier = Modifier.padding(top = 8.dp)) { Text(if (now in p.start until p.end) stringResource(R.string.play) else stringResource(R.string.play_channel_now_fmt, channel)) }
        }
    }
}
