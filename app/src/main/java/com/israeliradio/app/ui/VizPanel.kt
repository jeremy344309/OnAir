package com.israeliradio.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.Station
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.viz.SongTraits
import com.israeliradio.app.viz.TapSource
import com.israeliradio.app.viz.Voice
import kotlinx.coroutines.delay

/** A small picture of what [VisualizerStyle] looks like: made from the pictures themselves. */
internal val VisualizerStyle.still: Int get() = when (this) {
    VisualizerStyle.OFF, VisualizerStyle.BARS -> R.drawable.viz_bars; VisualizerStyle.RING -> R.drawable.viz_ring; VisualizerStyle.MUSIC_WHEEL -> R.drawable.viz_wheel; VisualizerStyle.NEEDLES -> R.drawable.viz_needles; VisualizerStyle.PICTURE -> R.drawable.viz_picture; VisualizerStyle.SCOPE -> R.drawable.viz_scope; VisualizerStyle.PIANO -> R.drawable.viz_piano
    VisualizerStyle.KALEIDOSCOPE -> R.drawable.viz_kaleidoscope; VisualizerStyle.LIGHT -> R.drawable.viz_light; VisualizerStyle.MOUNTAINS -> R.drawable.viz_mountains; VisualizerStyle.TUNNEL -> R.drawable.viz_tunnel; VisualizerStyle.BICYCLE -> R.drawable.viz_bicycle; VisualizerStyle.RUNNER -> R.drawable.viz_runner; VisualizerStyle.PLANE -> R.drawable.viz_plane; VisualizerStyle.MOTORCYCLE -> R.drawable.viz_motorcycle
    VisualizerStyle.BAND -> R.drawable.viz_band; VisualizerStyle.CLOSE_UP -> R.drawable.viz_close; VisualizerStyle.PARADE -> R.drawable.viz_parade; VisualizerStyle.PLANET -> R.drawable.viz_planet
}
internal val RAIL = 52.dp

/**
 * The moving picture under the main image: an arrow on each side, with a small picture of what comes
 * there, and under it its name and what it follows right now. It never covers anything, and nothing covers it.
 */
@Composable
fun VizPanel(vm: PlayerViewModel, player: PlayerUi, song: SongInfo?, station: Station, style: VisualizerStyle, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    if (style == VisualizerStyle.OFF) return
    val ctx = LocalContext.current; val box = LocalBox.current; val still = rememberStill(); val c = MaterialTheme.colorScheme
    // (Two quick taps go two further, though the choice is written down a moment later.)
    var now by remember { mutableStateOf(style) }; LaunchedEffect(style) { now = style }
    fun go(by: Int) { val next = vizStep(now, by, VizMarker.broken(ctx)); now = next; vm.setVisualizer(next) }
    val broken = VizMarker.broken(ctx); val before = vizStep(now, -1, broken); val after = vizStep(now, 1, broken); var why by remember { mutableStateOf(false) }
    if (why) VizWhy(vm, now) { why = false }
    FollowsSong(vm) { Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Rail(before, false) { go(-1) }
                val name = stringResource(now.label); val fullLabel = stringResource(R.string.viz_full); var drag by remember { mutableFloatStateOf(0f) }; val latest by rememberUpdatedState(::go)
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(if (now.isLarge) 20.dp else 12.dp)).background(if (now.isLarge) Color(0xFF14122B) else c.surfaceContainerHigh.copy(alpha = .55f)).semantics { contentDescription = name }
                        .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (kotlin.math.abs(drag) > size.width / 6f) latest(if (drag < 0) 1 else -1) }) { _, d -> drag += d } }
                        .clickable(role = Role.Button, onClickLabel = fullLabel) { vizFull = true }, contentAlignment = Alignment.Center,
                ) {
                    val cover = rememberNowCover(vm); val rest = vizFull || vizListOpen > 0
                    if (rest && now.isLarge) Image(painterResource(now.still), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (!rest || !now.isLarge) androidx.compose.runtime.key(now) { val s = now; VizAny(s, vm.visualizerEngine, { TapSource(vm.audioTap) { vm.ui.value.playing } }, player.playing && !rest, still, cover, Modifier.fillMaxSize(), pixels = if (box) 300_000 else 460_000, rate = if (box) 30 else 60, guarded = !rest, onFail = { VizMarker.setBroken(ctx, s); if (now == s) vm.setVisualizer(VisualizerStyle.BARS); android.widget.Toast.makeText(ctx, R.string.viz_failed, android.widget.Toast.LENGTH_LONG).show() }) { z -> SongArt(song, station, z, corner = z / 2) } }
                }
                Rail(after, true) { go(1) }
            }
        }
        if (now.isLarge) VizLine(vm, now) { why = true }
        else CappedText(1.5f) { Text(stringResource(now.label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
    } }
}

/** An arrow with a small picture of what it leads to. */
@Composable
private fun Rail(to: VisualizerStyle, forward: Boolean, onClick: () -> Unit) {
    val name = stringResource(to.label); val label = stringResource(if (forward) R.string.viz_after_fmt else R.string.viz_before_fmt, name); val c = MaterialTheme.colorScheme
    Column(
        Modifier.width(RAIL).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh.copy(alpha = .8f)).clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onClick(); true } }.padding(3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(24.dp).then(if (forward) Modifier else Modifier.rotate(180f)), tint = c.onSurface)
        Image(painterResource(to.still), null, Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 60.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
    }
}

/** "Jazz, calm mood". */
@Composable
internal fun styleWords(t: SongTraits): String? = if (!t.lookKnown || t.talk) null else listOfNotNull(stringResource(t.look.words), moodOf(t)?.let { stringResource(R.string.viz_mood_fmt, stringResource(it)) }).joinToString(", ")
/** What else the picture follows now, in a few words: "Piano, saxophone · A woman's voice · French · Paris". */
@Composable
internal fun songWords(t: SongTraits): String {
    val he = isHebrew(); val tools = t.cast.take(2).map { stringResource(it.tool.words) }
    if (t.talk) return stringResource(R.string.viz_now_talk)
    return listOfNotNull(
        tools.joinToString(", ").ifEmpty { null }, voiceOf(t)?.let { stringResource(it) },
        t.language?.takeIf { t.voice != Voice.NONE }?.let { languageName(it, he) }, t.place?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
}

@Composable
private fun VizLine(vm: PlayerViewModel, style: VisualizerStyle, onWhy: () -> Unit) {
    val live by vm.songTraits.collectAsStateWithLifecycle(); var t by remember { mutableStateOf(live) }
    // (Not another line every second: only when the song changes, or every few seconds.)
    val key = live.key + live.look + live.language + live.place + live.talk; LaunchedEffect(key) { t = live; while (true) { delay(5_000); t = vm.songTraits.value } }
    val look = if (style.knowsSong) styleWords(t) else null
    val words = if (style.knowsSong) (if (t.soundOnly) stringResource(R.string.viz_sound_only) else songWords(t).ifEmpty { stringResource(R.string.viz_listening) }) else null
    CappedText(1.5f) { Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.viz_why), onClick = onWhy).heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 2.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(style.label), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }); look?.let { Text(" · $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }; Spacer(Modifier.width(6.dp)); Icon(painterResource(R.drawable.ic_info), null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary) }
            Text(words ?: stringResource(R.string.viz_only_sound), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!LocalBox.current) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { vizFull = true }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_fullscreen), stringResource(R.string.viz_full), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface) }
    } }
}

/** Each thing the picture follows: what it is now, and what it does in the picture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VizWhy(vm: PlayerViewModel, style: VisualizerStyle, onClose: () -> Unit) {
    val t by vm.songTraits.collectAsStateWithLifecycle(); val he = isHebrew(); val on by vm.musicInsights.collectAsStateWithLifecycle(); val music by vm.music.collectAsStateWithLifecycle(); val unknown = stringResource(R.string.viz_not_known)
    val box = LocalBox.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), dragHandle = if (box) null else ({ androidx.compose.material3.BottomSheetDefaults.DragHandle() })) {
        val at = rememberScrollState(); Column(Modifier.boxScroll(at).verticalScroll(at).padding(horizontal = 20.dp).padding(top = if (box) 20.dp else 0.dp, bottom = 28.dp)) {
            Text(stringResource(style.label), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(style.whenTo), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            if (!style.knowsSong) Text(stringResource(R.string.viz_only_sound_long), style = MaterialTheme.typography.bodyMedium)
            else {
                if (music.available == false) Text(stringResource(R.string.viz_cant_here), style = MaterialTheme.typography.bodyMedium)
                else if (!on) { Text(stringResource(R.string.viz_insights_off), style = MaterialTheme.typography.bodyMedium); FilledTonalButton(onClick = { vm.setMusicInsights(true) }, Modifier.padding(vertical = 8.dp).heightIn(min = 48.dp)) { Text(stringResource(R.string.insights_turn_on)) } }
                Text(stringResource(R.string.viz_why_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                @Composable fun Row(what: Int, now: String?, does: String) = Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { Text(stringResource(what) + ": " + (now?.ifEmpty { null } ?: unknown), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold); Text(does, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Row(R.string.viz_y_style, if (t.lookKnown) stringResource(t.look.words) else null, stringResource(R.string.viz_y_style_does, stringResource(t.look.land)))
                Row(R.string.viz_y_mood, moodOf(t)?.let { stringResource(it) } ?: stringResource(R.string.feel_even).takeIf { t.lookKnown }, stringResource(R.string.viz_y_mood_does))
                Row(R.string.viz_y_tools, t.cast.map { stringResource(it.tool.words) }.joinToString(", "), stringResource(R.string.viz_y_tools_does))
                Row(R.string.viz_y_tune, stringResource(R.string.viz_y_tune_now), stringResource(R.string.viz_y_tune_does))
                Row(R.string.viz_y_voice, voiceOf(t)?.let { stringResource(it) }, stringResource(R.string.viz_y_voice_does))
                Row(R.string.viz_y_language, t.language?.let { languageName(it, he) }, stringResource(R.string.viz_y_language_does))
                Row(if (t.key.startsWith("@")) R.string.viz_y_station_place else R.string.viz_y_place, t.place, stringResource(R.string.viz_y_place_does))
                Row(R.string.viz_y_key, t.tonic?.let { com.israeliradio.app.analysis.MusicKey(it, t.minor, 1f).name(he) }, stringResource(R.string.viz_y_key_does))
                Row(R.string.viz_y_tempo, t.bpm?.let { stringResource(R.string.viz_bpm_fmt, it.toInt()) }, stringResource(R.string.viz_y_tempo_does))
                Row(R.string.viz_y_part, stringResource(R.string.viz_y_part_now), stringResource(R.string.viz_y_part_does))
                Text(stringResource(R.string.viz_y_honest), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 52.dp)) { Text(stringResource(R.string.close)) }
        }
    }
}
