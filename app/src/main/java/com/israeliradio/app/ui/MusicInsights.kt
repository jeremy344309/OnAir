package com.israeliradio.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.israeliradio.app.R
import com.israeliradio.app.analysis.InstrumentGroup
import com.israeliradio.app.analysis.MusicKey
import com.israeliradio.app.analysis.MusicState
import com.israeliradio.app.analysis.MusicSummary
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.analysis.MusicGlossary
import com.israeliradio.app.analysis.SoundKind
import com.israeliradio.app.data.Station
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.titlesMatch
import com.israeliradio.app.ui.theme.Spacing

/** A small picture for each instrument family. */
private fun groupGlyph(g: InstrumentGroup): String = when (g) {
    InstrumentGroup.VOCALS -> "🎤"; InstrumentGroup.GUITAR -> "🎸"; InstrumentGroup.BASS -> "🎸"; InstrumentGroup.DRUMS -> "🥁"
    InstrumentGroup.PERCUSSION -> "🪘"; InstrumentGroup.KEYS -> "🎹"; InstrumentGroup.SYNTH -> "🎛️"; InstrumentGroup.STRINGS -> "🎻"
    InstrumentGroup.BRASS -> "🎺"; InstrumentGroup.WOODWINDS -> "🎷"; InstrumentGroup.FOLK -> "🪕"
}

/** The summary only if it belongs to what's playing now (never the previous song's). */
private fun currentSummary(music: MusicState, song: SongInfo?, station: Station?): MusicSummary? {
    val key = song?.key ?: "@${station?.id}"
    return music.summary?.takeIf { music.songKey == key }
}

/**
 * The full player's "Music insights" card: instrument families lighting up as they're heard, and
 * a few words about the song's style, mood, voice, tempo and key. Tap for the details.
 */
@Composable
fun MusicInsightsCard(vm: PlayerViewModel, music: MusicState, song: SongInfo?, station: Station?, hebrew: Boolean) =
    PageLanguage(hebrew) { InsightsCard(vm, music, song, station, hebrew) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsightsCard(vm: PlayerViewModel, music: MusicState, song: SongInfo?, station: Station?, hebrew: Boolean) {
    var open by remember { mutableStateOf(false) }
    var topic by remember { mutableStateOf<MusicTopic?>(null) }
    // Short by default: one row of instruments and two of labels; "More" shows the rest.
    var all by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // A new song closes what was open (it would reopen by itself once the new song's results are ready).
    androidx.compose.runtime.LaunchedEffect(song?.key ?: station?.id) { topic = null; open = false }
    val summary = currentSummary(music, song, station)?.takeIf { it.ready }
    val songLevels = summary?.groupLevels.orEmpty()
    val live = music.levels
    val talk = music.kind == SoundKind.TALK
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    Surface(
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().themedFrame(style, MaterialTheme.shapes.large, if (style.glow) style.borderColor else null)
            .clip(MaterialTheme.shapes.large).clickable(enabled = summary != null, onClickLabel = stringResource(R.string.mi_details)) { open = true },
    ) {
        Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.sym_auto_awesome), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.s))
                Text(stringResource(R.string.music_insights_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                when {
                    music.listening && !talk -> {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.mi_listening), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    summary != null -> Text(stringResource(R.string.mi_details) + if (hebrew) " ‹" else " ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            if ((talk || music.notEnoughMusic) && summary == null) {
                Spacer(Modifier.height(Spacing.s))
                Text(
                    stringResource(if (talk) R.string.mi_talk else R.string.mi_not_enough),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Families heard now (live) or found in the song; the live level sets the glow. The clearest ones first in line.
            val shown = InstrumentGroup.entries.filter { (live[it] ?: 0f) > 0.35f || (songLevels[it] ?: 0f) > 0.2f }
            val chips = if (summary != null) topicChips(summary, song, hebrew) else emptyList()
            if (shown.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.s))
                val badge: @Composable (InstrumentGroup) -> Unit = { g ->
                    // Each family opens its own page (what kind, how it's played, how much of the song).
                    InstrumentBadge(g, live[g], songLevels[g], hebrew, onClick = if (summary != null) ({ topic = MusicTopic.Instrument(g) }) else null)
                }
                if (all) FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) { shown.forEach { badge(it) } }
                else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fit = (maxWidth / 68.dp).toInt().coerceAtLeast(3)
                    val best = if (shown.size <= fit) shown else shown.sortedByDescending { maxOf(songLevels[it] ?: 0f, (live[it] ?: 0f) * .6f) }.take(fit).sortedBy { it.ordinal }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) { best.forEach { badge(it) } }
                }
            }
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.s))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxLines = if (all) Int.MAX_VALUE else 2,
                ) {
                    // Each opens a page about that label: what it means and why it was shown.
                    chips.forEach { (text, t) -> Tag(text, onClick = { topic = t }, about = topicAbout(t, hebrew)) }
                }
            }
            // From outside the sound: the language, and where the artist is from.
            val known by vm.songTraits.collectAsStateWithLifecycle(); if (song != null && known.key == song.key) {
                known.language?.let { Line(stringResource(R.string.mi_language), languageName(it, hebrew)) }
                known.place?.takeIf { it.isNotBlank() }?.let { Line(stringResource(R.string.mi_from), it + known.country?.let { x -> " " + flagOf(x) }.orEmpty()) }
            }
            // Something is left out in the short view only when there is a lot.
            if (shown.size > 4 || chips.size > 4) TextButton(
                onClick = { all = !all }, modifier = Modifier.align(Alignment.CenterHorizontally).height(36.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            ) { Text(stringResource(if (all) R.string.show_less else R.string.mi_more), style = MaterialTheme.typography.labelLarge) }
        }
    }
    if (open && summary != null) MusicDetailsSheet(vm, summary, song, hebrew, onTopic = { open = false; topic = it }) { open = false }
    val t = topic
    if (t != null && summary != null) MusicTopicSheet(vm, t, summary, song, hebrew) { topic = null }
}

/** What a label is, for screen readers ("Tempo: 95 BPM" rather than a bare "95 BPM"). */
private fun topicAbout(t: MusicTopic, he: Boolean): String? = when (t) {
    is MusicTopic.Style, MusicTopic.Mediterranean -> if (he) "סגנון" else "Style"
    is MusicTopic.Mood -> if (he) "מצב רוח" else "Mood"
    MusicTopic.Tempo -> if (he) "קצב" else "Tempo"
    MusicTopic.Key -> if (he) "סולם" else "Key"
    MusicTopic.Chords -> if (he) "אקורדים" else "Chords"
    is MusicTopic.Sound -> if (he) "צליל" else "Sound"
    MusicTopic.Vocals, is MusicTopic.Instrument -> null
}

@Composable
private fun InstrumentBadge(g: InstrumentGroup, live: Float?, inSong: Float?, hebrew: Boolean, onClick: (() -> Unit)? = null) {
    val level by animateFloatAsState(maxOf(live ?: 0f, (inSong ?: 0f) * 0.45f), tween(400), label = "level")
    val name = MusicText.group(g, hebrew)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        // One stop for screen readers, with the instrument's name (the little picture has none).
        modifier = Modifier.width(60.dp).clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button) else Modifier)
            .clearAndSetSemantics { contentDescription = name; if (onClick != null) { role = androidx.compose.ui.semantics.Role.Button; onClick { onClick(); true } } },
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f + 0.75f * level)),
            contentAlignment = Alignment.Center,
        ) {
            Text(groupGlyph(g), fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toSp() }, modifier = Modifier.alpha(0.45f + 0.55f * level))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (level > 0.5f) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Tag(text: String, strong: Boolean = false, onClick: (() -> Unit)? = null, about: String? = null) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (strong) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = (if (onClick != null) Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button) else Modifier)
            .then(if (about != null) Modifier.semantics { contentDescription = "$about: $text" } else Modifier),
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (strong) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 220.dp),
        )
    }
}

// ------------------------------------------------------------------ details sheet

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MusicDetailsSheet(vm: PlayerViewModel, s: MusicSummary, song: SongInfo?, hebrew: Boolean, onTopic: (MusicTopic) -> Unit, onClose: () -> Unit) {
    val facts by produceState<com.israeliradio.app.songinfo.MusicFacts?>(null, song?.key) { value = song?.let { vm.musicFacts(it) } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PageLanguage(hebrew) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl)) {
            Text(stringResource(R.string.mi_sheet_title), style = MaterialTheme.typography.titleLarge)
            Text(if (s.whole) stringResource(R.string.mi_estimated_whole) else stringResource(R.string.mi_estimated_fmt, maxOf(s.seconds, s.heard)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Style
            Section(stringResource(R.string.mi_style))
            s.styles.filterNot { it.label.startsWith("Non-Music") }.take(5).forEach { st ->
                Box(Modifier.clip(MaterialTheme.shapes.small).clickable { onTopic(MusicTopic.Style(st.label)) }) {
                    Bar(MusicText.styleName(st.label) + (if (hebrew) " ‹" else " ›"), MusicText.genreName(MusicText.genreOf(st.label), hebrew), (st.score / (s.styles.first().score.coerceAtLeast(0.01f))).coerceIn(0f, 1f))
                }
            }
            if ((s.middleEastern ?: 0f) > 0.25f) Bar(if (hebrew) "ים תיכוני / מזרחי" else "Mediterranean / Middle Eastern", null, (s.middleEastern ?: 0f).coerceIn(0f, 1f))
            // What song databases say, once: the main genre and the others, without repeats.
            val db = databaseGenres(song?.genre, facts?.genres.orEmpty())
            if (db.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.s))
                val from = song?.genreFrom?.takeIf { facts?.genres.isNullOrEmpty() }?.let { " (${MusicGlossary.genreSource(it, hebrew)})" }.orEmpty()
                Text(stringResource(R.string.mi_genres_db) + from, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { db.forEach { Tag(it) } }
            }

            // Instruments
            if (s.instruments.isNotEmpty() || facts?.players?.isNotEmpty() == true) Section(stringResource(R.string.mi_instruments))
            val topInst = s.instruments.firstOrNull()?.score ?: 1f
            s.instruments.take(6).forEach { inst ->
                val g = com.israeliradio.app.analysis.ProfileAccumulator.groupOf(inst.label)
                Box(Modifier.clip(MaterialTheme.shapes.small).then(if (g != null) Modifier.clickable { onTopic(MusicTopic.Instrument(g)) } else Modifier)) {
                    Bar(MusicText.instrument(inst.label, hebrew) + if (g != null) (if (hebrew) " ‹" else " ›") else "", null, (inst.score / topInst.coerceAtLeast(0.01f)).coerceIn(0f, 1f))
                }
            }
            facts?.players?.takeIf { it.isNotEmpty() }?.let { players ->
                Spacer(Modifier.height(Spacing.s))
                Text(stringResource(R.string.mi_players), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                players.take(10).forEach { p -> Text("${p.instrument.replaceFirstChar { it.uppercase() }} — ${p.name}", style = MaterialTheme.typography.bodyMedium) }
            }

            // Mood
            val v = s.valence; val e = s.energy
            if (v != null && e != null) {
                Section(stringResource(R.string.mi_mood))
                MoodMap(v, e)
                val themes = MusicText.themes(s, hebrew, 4)
                if (themes.isNotEmpty()) {
                    Spacer(Modifier.height(Spacing.s))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { themes.forEach { Tag(it) } }
                }
            }

            // Character
            Section(stringResource(R.string.mi_character))
            s.danceable?.let { Bar(stringResource(R.string.mi_danceable), null, it) }
            if (s.acoustic != null && s.electronic != null) TwoSided(stringResource(R.string.mi_acoustic), stringResource(R.string.mi_electronic), (s.electronic - s.acoustic + 1f) / 2f)
            s.bright?.let { TwoSided(stringResource(R.string.mi_dark), stringResource(R.string.mi_bright), it) }
            s.voice?.let { TwoSided(stringResource(R.string.mi_instrumental), stringResource(R.string.mi_vocals), it) }
            s.punch?.let { Bar(stringResource(R.string.mi_punch), null, it) }

            // Tempo and key
            val tempo = facts?.bpm?.let { stringResource(R.string.mi_tempo_db_fmt, ltr("${it.toInt()} BPM")) } ?: MusicText.tempo(s, hebrew)
            val key = MusicText.key(s, hebrew)
            if (tempo != null || key != null || s.chroma.size == 12) Section(stringResource(R.string.mi_tempo_key))
            tempo?.let { Line(stringResource(R.string.mi_tempo), it) }
            key?.let { Line(stringResource(R.string.mi_key), it) }
            if (s.chroma.size == 12) {
                Spacer(Modifier.height(Spacing.s))
                Text(stringResource(R.string.mi_notes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NotesBars(s.chroma, s.keyTonic.takeIf { (s.keyConfidence ?: 0f) >= 0.35f })
            }
            chordLine(s, hebrew)?.let { line ->
                Spacer(Modifier.height(Spacing.s))
                Box(Modifier.clip(MaterialTheme.shapes.small).clickable { onTopic(MusicTopic.Chords) }.padding(vertical = 4.dp)) {
                    Column {
                        Line(if (hebrew) "אקורדים" else "Chords", if (hebrew) "‹ $line" else "$line ›")
                        Text(MusicGlossary.chordsApproximate(hebrew), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(Spacing.xl))
            Text(stringResource(R.string.credits_models), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

/** The song's genre and the databases' other genres, each once ("Pop", "pop" and "Pop Music" are one). */
internal fun databaseGenres(main: String?, more: List<String>): List<String> {
    fun key(g: String) = g.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").removeSuffix(" music").trim()
    return (listOfNotNull(main?.takeIf { it.isNotBlank() }) + more).map { it.replaceFirstChar { c -> c.uppercase() } }.distinctBy { key(it) }.take(6)
}

@Composable
internal fun Section(title: String) {
    Spacer(Modifier.height(Spacing.xl))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(Spacing.s))
}

@Composable
internal fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun Bar(label: String, sub: String?, value: Float) {
    val v by animateFloatAsState(value.coerceIn(0f, 1f), tween(500), label = "bar")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val fill = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) { Spacer(Modifier.width(6.dp)); Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            drawRoundRect(fill, size = androidx.compose.ui.geometry.Size(size.width * v, size.height), cornerRadius = r,
                topLeft = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) Offset(size.width * (1 - v), 0f) else Offset.Zero)
        }
    }
}

/** A scale between two opposites with a marker ([value] 0 = left word, 1 = right word). */
@Composable
internal fun TwoSided(left: String, right: String, value: Float) {
    val v by animateFloatAsState(value.coerceIn(0f, 1f), tween(500), label = "two")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val mark = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row {
            Text(left, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(right, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val y = size.height / 2
            drawLine(track, Offset(0f, y), Offset(size.width, y), strokeWidth = 6f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width * (1 - v) else size.width * v
            drawCircle(mark, radius = size.height / 2, center = Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), y))
        }
    }
}

/** Valence (sad → happy) across, energy (calm → intense) up, with the song as a dot. */
@Composable
internal fun MoodMap(valence: Float, energy: Float) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val dot = MaterialTheme.colorScheme.primary
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    // Left to right in both languages: sad on the left, happy on the right, like the dot is drawn.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Box(Modifier.fillMaxWidth().aspectRatio(1.8f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.8f)) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            drawLine(grid, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 2f, pathEffect = dash)
            drawLine(grid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2f, pathEffect = dash)
            val x = size.width * ((valence + 1f) / 2f).coerceIn(0.06f, 0.94f)
            val y = size.height * (1f - energy).coerceIn(0.08f, 0.92f)
            drawCircle(dot.copy(alpha = 0.18f), radius = 34f, center = Offset(x, y))
            drawCircle(dot, radius = 14f, center = Offset(x, y))
        }
            Text(stringResource(R.string.mi_sad), style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.align(Alignment.CenterStart).padding(6.dp))
            Text(stringResource(R.string.mi_happy), style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.align(Alignment.CenterEnd).padding(6.dp))
            Text(stringResource(R.string.mi_intense), style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.align(Alignment.TopCenter).padding(6.dp))
            Text(stringResource(R.string.mi_calm), style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp))
    } }
}

/** How much each of the 12 notes sounded in the song (the key's note marked). */
@Composable
internal fun NotesBars(chroma: List<Float>, tonic: Int?) {
    val bar = MaterialTheme.colorScheme.primary
    val hi = MaterialTheme.colorScheme.tertiary
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column {
            Canvas(Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp)) {
                val w = size.width / 12
                for (i in 0 until 12) {
                    val h = size.height * chroma[i].coerceIn(0.04f, 1f)
                    drawRoundRect(if (i == tonic) hi else bar.copy(alpha = 0.35f + 0.65f * chroma[i]),
                        topLeft = Offset(i * w + w * 0.18f, size.height - h), size = androidx.compose.ui.geometry.Size(w * 0.64f, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                MusicKey.NOTE_NAMES.forEach { Text(it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

// ------------------------------------------------------------------ album track list

/** The songs on the playing song's album, with the current one marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumSheet(vm: PlayerViewModel, song: SongInfo, hebrew: Boolean, station: Station?, onClose: () -> Unit) {
    val result by produceState<Pair<Boolean, com.israeliradio.app.songinfo.AlbumTracks?>>(false to null, song.key) { value = true to vm.albumTracks(song) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val (done, album) = result
        PageLanguage(hebrew) { Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xl).padding(bottom = Spacing.xl)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SongArt(song.copy(artworkUrl = album?.artworkUrl ?: song.artworkUrl), station, 72.dp, corner = 12.dp)
                Spacer(Modifier.width(Spacing.l))
                Column(Modifier.weight(1f)) {
                    Text(album?.title ?: song.album?.removeSuffix(" - Single")?.removeSuffix(" - EP") ?: "", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(album?.artist ?: song.displayArtist(hebrew), (album?.year ?: song.albumYear)?.toString()).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(Spacing.l))
            when {
                !done -> LoadingBox()
                album == null -> MessageBox(stringResource(R.string.album_unavailable))
                else -> {
                    val multiDisc = album.tracks.map { it.disc }.distinct().size > 1
                    LazyColumn(Modifier.fillMaxWidth().height((album.tracks.size * 52).coerceAtMost(460).dp)) {
                        itemsIndexed(album.tracks, key = { i, it -> "$i-${it.disc}-${it.number}" }) { _, t ->
                            val current = titlesMatch(t.title, song.title) || (song.titleEn != null && titlesMatch(t.title, song.titleEn)) || (song.titleHe != null && titlesMatch(t.title, song.titleHe))
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .padding(horizontal = Spacing.m, vertical = Spacing.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (multiDisc) "${t.disc}.${t.number}" else "${t.number}", style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(36.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    t.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                                }
                                t.durationMs?.let { Text(formatClock(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        } }
    }
}
