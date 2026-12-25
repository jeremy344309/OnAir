package com.israeliradio.app.ui

import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.tv.TvChannel
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

/** Moves through a guide with four arrows. Pure, so it can be tested: rows of programmes and a moment in time. */
internal object GuideSteps {
    fun at(items: List<GuideItem>, t: Long): GuideItem? = items.firstOrNull { t in it.start until it.end }
    /** The moment to stand on after going later; null at the end of the row. */
    fun later(items: List<GuideItem>, t: Long, end: Long): Long? {
        val cur = at(items, t)
        val next = items.firstOrNull { it.start >= (cur?.end ?: (t + 1)) } ?: return if (cur == null && t + HALF < end && items.isEmpty()) t + HALF else null
        return next.start
    }
    /** After going earlier; null when already at the earliest moment that is shown ([floor]). */
    fun earlier(items: List<GuideItem>, t: Long, floor: Long): Long? {
        val cur = at(items, t); val before = (cur?.start ?: t)
        if (before <= floor) return null
        val prev = items.lastOrNull { it.end <= before } ?: return if (items.isEmpty()) maxOf(floor, t - HALF).takeIf { it < t } else null
        return if (prev.end <= floor) null else maxOf(prev.start, minOf(floor, prev.end - 1))
    }
    private const val HALF = 30 * 60_000L
}

/** The guide for a remote control: arrows move from programme to programme, OK plays the channel, holding OK opens its menu. */
@Composable
fun BoxGuide(tv: Boolean, compact: Boolean, channels: List<TvChannel>, onTv: (TvChannel) -> Unit, onRadio: (Station) -> Unit, onHold: (TvChannel) -> Unit) {
    val c = LocalContext.current.container
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val byId = remember(channels) { channels.associateBy { it.id } }
    val st by c.tv.state.collectAsStateWithLifecycle()
    val user by c.user.state.collectAsStateWithLifecycle()
    val stations = remember(user.favorites) { val all = c.catalog.withSchedule().filter { it.schedule != null }; (user.favorites.filter { f -> all.any { it.id == f.id } } + all).distinctBy { it.id } }
    var whenAt by rememberSaveable { mutableStateOf(GuideWhen.NOW) }
    var pickedDay by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val now = rememberNow(20_000); val hebrew = isHebrew()
    val mine = remember { ZoneId.systemDefault() }; val apart = java.time.Instant.ofEpochMilli(now).let { mine.rules.getOffset(it) != ISRAEL.rules.getOffset(it) }
    val zone = if (apart && prefs.israelTime) ISRAEL else mine
    val day = GuideDays.day(whenAt, pickedDay?.let(LocalDate::parse), zone, now)
    val from = remember(day, zone) { GuideDays.start(day, zone) }; val to = from + GuideDays.HOURS * 3600_000L
    val rows: List<Pair<String, String>> = if (tv) channels.map { it.id to listOfNotNull(it.number?.toString(), it.displayName(hebrew)).joinToString(" ") } else stations.map { it.id to it.displayName(hebrew) }
    val items = if (tv) tvItems(from, to, channels) else radioItems(stations, from, to)
    val opensAt = GuideDays.openAt(whenAt, day, zone, now)
    // The row belongs to a channel, not to a place in the list (which moves when a channel above it is hidden).
    var row by remember(tv) { mutableIntStateOf(0) }; var rowId by remember(tv) { mutableStateOf<String?>(null) }
    fun go(i: Int) { row = i; rowId = rows.getOrNull(i)?.first }
    LaunchedEffect(tv, rows.isNotEmpty()) { val id = if (tv) st.channel?.id else null; rows.indexOfFirst { it.first == id }.takeIf { it >= 0 }?.let { go(it) } }
    var again by remember { mutableIntStateOf(0) }
    var t by remember(whenAt, day, again) { mutableLongStateOf(if (whenAt == GuideWhen.NOW) now else opensAt) }
    // Until the remote moves it, the marker goes with the clock; it never stays on something that is over.
    var moved by remember(whenAt, day, again) { mutableStateOf(false) }
    LaunchedEffect(now) { if (whenAt == GuideWhen.NOW && (!moved || t < now)) t = now }
    val r = (rowId?.let { id -> rows.indexOfFirst { it.first == id } }?.takeIf { it >= 0 } ?: row).coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    val list = rows.getOrNull(r)?.let { items.first[it.first] }.orEmpty()
    val at = GuideSteps.at(list, t)
    var focused by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }; var down by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val grid = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(6) { delay(70); if (runCatching { grid.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    val floor = if (whenAt == GuideWhen.NOW) now else from
    fun channel() = byId[rows.getOrNull(r)?.first]

    Column(Modifier.fillMaxSize()) {
        // What the remote is on, in full.
        Column(Modifier.fillMaxWidth().heightIn(min = if (compact) 52.dp else 78.dp)) {
            Text(at?.title ?: rows.getOrNull(r)?.second.orEmpty(), style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val hours = at?.let { ltr(clockTime(it.start, zone) + " – " + clockTime(it.end, zone)) }; val left = at?.takeIf { now in it.start until it.end }?.let { minLeft(((it.end - now + 59_999) / 60_000).toInt()) }
            Text(listOfNotNull(rows.getOrNull(r)?.second?.let(::own), hours, left, if (tv && compact) stringResource(R.string.box_hint_guide) else null).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!compact) at?.about?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (!compact) Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (w in GuideWhen.entries) BoxChip(if (w == GuideWhen.DAY && whenAt == w) dayName(day) else stringResource(w.label), whenAt == w) { if (w == GuideWhen.DAY) picking = true else { whenAt = w; again++ } }
            if (apart) BoxChip(stringResource(if (zone == ISRAEL) R.string.israel_time else R.string.your_time), false) { c.tvChannels.edit { it.copy(israelTime = zone != ISRAEL) } }
        }
        if (rows.isEmpty()) { MessageBox(stringResource(if (tv) R.string.filter_nothing else R.string.loading)); return@Column }
        Box(
            Modifier.weight(1f).focusRequester(grid).onFocusChanged { focused = it.isFocused; if (!it.isFocused) { down = false; held = false } }
                .onKeyEvent { e ->
                    val k = e.nativeKeyEvent; val press = k.action == KeyEvent.ACTION_DOWN
                    val later = if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT; val earlier = if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                    when (k.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> if (!press) false else if (r > 0) { go(r - 1); true } else false
                        KeyEvent.KEYCODE_DPAD_DOWN -> if (!press) false else { if (r < rows.lastIndex) go(r + 1); true }
                        later -> if (!press) false else { GuideSteps.later(list, t, to)?.let { t = it; moved = true }; true }
                        earlier -> if (!press) false else { val x = GuideSteps.earlier(list, t, floor); if (x != null) { t = maxOf(x, floor); moved = true }; x != null }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                            if (press) { if (k.repeatCount == 0) { down = true; held = false } else if (down && !held && tv) { held = true; channel()?.let(onHold) } }
                            else if (down) { down = false; if (!held) { if (tv) channel()?.let(onTv) else stations.firstOrNull { it.id == rows[r].first }?.let(onRadio) } }
                            true
                        }
                        else -> false
                    }
                }
                .then(if (focused && !compact) Modifier.border(1.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(14.dp)) else Modifier).focusable(),
        ) {
            GuideGrid(rows, items.first, items.second, from, to, zone, now, opensAt, "$whenAt|$day|$tv|$again", dayLabel = zone == ISRAEL, icon = { id -> if (tv) byId[id]?.let { ChannelLogo(it, 30.dp) } else stations.firstOrNull { it.id == id }?.let { StationLogo(it, 30.dp) } }, onRow = {}, onItem = {}, remote = GuideCursor(rows.getOrNull(r)?.first, at, focused))
        }
    }
    if (picking) DayPicker(zone, now, day, onDismiss = { picking = false }) { d -> pickedDay = d.toString(); whenAt = GuideWhen.DAY; picking = false }
}

@Composable
internal fun BoxChip(text: String, on: Boolean, onClick: () -> Unit) = BoxCard(onClick, selected = on, shape = RoundedCornerShape(50)) { Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) }
