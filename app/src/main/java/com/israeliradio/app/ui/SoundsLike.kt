package com.israeliradio.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.analysis.MusicKey
import com.israeliradio.app.data.LocalFile
import com.israeliradio.app.data.SoundMood
import com.israeliradio.app.data.SoundPrint
import com.israeliradio.app.data.SoundPrints
import com.israeliradio.app.data.SoundTempo
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.mood
import com.israeliradio.app.data.tempo

/** How far the listening got, with a button to do the rest now instead of waiting for the charger. */
@Composable
private fun ListeningProgress(vm: PlayerViewModel) {
    val p by vm.fileScan.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshFileScan() }
    if (p.total == 0 || p.done >= p.total) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.sound_scan_fmt, p.done, p.total), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(progress = { p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (p.running) R.string.sound_scan_running else R.string.sound_scan_charging), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { if (p.running) vm.stopFileScan() else vm.startFileScan() }) { Text(stringResource(if (p.running) R.string.stop else R.string.sound_scan_now)) }
        }
    }
}

/** One line about a file's sound: "Indie Rock · 120 BPM · A minor". */
@Composable
private fun soundLine(p: SoundPrint): String = listOfNotNull(
    p.style.takeIf { it.isNotEmpty() }, p.bpm.takeIf { it > 0 }?.let { ltr("${it.toInt()} BPM") },
    p.tonic.takeIf { it >= 0 }?.let { MusicKey(it, p.minor, 1f).name(isHebrew()) },
).joinToString(" · ")

@Composable
private fun SoundRow(f: LocalFile, p: SoundPrint, current: Boolean, onClick: () -> Unit) {
    val facts = rememberFileFacts(f.uri)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FileCover(facts, 48.dp, 10.dp, f.isVideo)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(facts?.title ?: f.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            facts?.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium.byContent(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(soundLine(p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Your files that sound most like the one playing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundsLikeSheet(vm: PlayerViewModel, station: Station, onClose: () -> Unit) {
    val count by vm.soundCount.collectAsStateWithLifecycle()
    // Refreshed as more files are listened to, a few at a time.
    val list by produceState<List<Pair<LocalFile, SoundPrint>>?>(null, station.id, count / 5) { value = vm.similarFiles(station.id) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f)) {
            Text(stringResource(R.string.sounds_like), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            Text(stringResource(R.string.sounds_like_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            ListeningProgress(vm)
            val l = list
            when {
                l == null -> LoadingBox()
                l.isEmpty() -> MessageBox(stringResource(R.string.sounds_like_none))
                else -> {
                    Button(colors = mainButton(), onClick = { vm.playFiles(l.map { it.first }); onClose() }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Text(stringResource(R.string.play_these)) }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(l, key = { it.first.id }) { (f, p) -> SoundRow(f, p, false) { vm.playFiles(l.map { it.first }, f); onClose() } }
                    }
                }
            }
        }
    }
}

/** My files by mood, tempo and key. */
@Composable
fun FilesBySound(vm: PlayerViewModel, player: PlayerUi) {
    var mood by rememberSaveable { mutableStateOf<SoundMood?>(null) }
    var tempo by rememberSaveable { mutableStateOf<SoundTempo?>(null) }
    var key by rememberSaveable { mutableIntStateOf(-1) } // 0..11 major, 12..23 minor
    val he = isHebrew()
    val count by vm.soundCount.collectAsStateWithLifecycle()
    val all by produceState<List<Pair<LocalFile, SoundPrint>>?>(null, count / 5) { value = vm.filesWithSound() }
    fun fits(p: SoundPrint) = (mood == null || p.mood() == mood) && (tempo == null || p.tempo() == tempo) && (key < 0 || p.tonic == key % 12 && p.minor == key >= 12)
    Column(Modifier.fillMaxSize()) {
        ListeningProgress(vm)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoundMood.entries.forEach { m ->
                FilterChip(mood == m, { mood = if (mood == m) null else m }, { Text(stringResource(when (m) { SoundMood.HAPPY -> R.string.mood_happy; SoundMood.ENERGETIC -> R.string.mood_energetic; SoundMood.CALM -> R.string.mood_calm; SoundMood.SAD -> R.string.mood_sad })) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoundTempo.entries.forEach { t ->
                FilterChip(tempo == t, { tempo = if (tempo == t) null else t }, { Text(stringResource(when (t) { SoundTempo.SLOW -> R.string.tempo_slow; SoundTempo.MEDIUM -> R.string.tempo_medium; SoundTempo.FAST -> R.string.tempo_fast })) })
            }
            var menu by remember { mutableStateOf(false) }
            // Only keys that some file is in.
            val keys = all.orEmpty().map { it.second }.filter { it.tonic >= 0 }.map { it.tonic + if (it.minor) 12 else 0 }.distinct().sorted()
            fun name(k: Int) = MusicKey(k % 12, k >= 12, 1f).name(he)
            if (keys.isNotEmpty()) androidx.compose.foundation.layout.Box {
                FilterChip(key >= 0, { menu = true }, { Text(if (key >= 0) name(key) else stringResource(R.string.any_key)) })
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.any_key)) }, { key = -1; menu = false })
                    keys.forEach { k -> DropdownMenuItem({ Text(name(k)) }, { key = k; menu = false }) }
                }
            }
        }
        val l = all?.filter { fits(it.second) }
        when {
            l == null -> LoadingBox()
            l.isEmpty() -> MessageBox(stringResource(if (all.isNullOrEmpty()) R.string.sounds_like_none else R.string.no_results))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item { Button(colors = mainButton(), onClick = { vm.playFiles(l.map { it.first }) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Text(if (l.size > com.israeliradio.app.data.LocalFiles.QUEUE) stringResource(R.string.play_first_fmt, com.israeliradio.app.data.LocalFiles.QUEUE, l.size) else stringResource(R.string.play_these) + " (${l.size})") } }
                items(l, key = { it.first.id }) { (f, p) -> SoundRow(f, p, player.station?.id == f.id) { vm.playFiles(l.map { it.first }, f) } }
            }
        }
    }
}
