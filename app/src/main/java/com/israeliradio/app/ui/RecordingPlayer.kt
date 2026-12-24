package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.israeliradio.app.R
import com.israeliradio.app.data.Station
import kotlinx.coroutines.delay

/** Square artwork with a soft placeholder. */
@Composable
fun Artwork(url: String?, size: Dp, corner: Dp = 14.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_record), null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 3))
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** "1 h 5 min" / "42 min", in the app's language. */
@Composable
fun formatDuration(sec: Int?): String? {
    val s = sec ?: return null
    val h = s / 3600; val m = (s % 3600) / 60
    return if (h > 0) stringResource(R.string.info_hours_fmt, h, m)
    else stringResource(R.string.info_min_fmt, m.coerceAtLeast(1))
}

fun speedLabel(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()

fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Full player for a recording: seek bar, back 15 / forward 30, speed. */
@Composable
fun RecordingPlayer(vm: PlayerViewModel, player: PlayerUi, station: Station) {
    // Playback controls and the progress bar read left to right in every language.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        RecordingPlayerLtr(vm, player, station)
    }
}

@Composable
private fun RecordingPlayerLtr(vm: PlayerViewModel, player: PlayerUi, station: Station) {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf((station.durationSec ?: 0) * 1000L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(station.id) {
        while (true) {
            val (p, d) = vm.position()
            if (!dragging) pos = p
            if (d > 0) dur = d
            delay(500)
        }
    }
    val speed by vm.speed.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(station.logo, 240.dp, 24.dp)
        Spacer(Modifier.height(16.dp))
        Text(station.name, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        station.show?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { vm.seekTo((dragValue * dur).toLong()); pos = (dragValue * dur).toLong(); dragging = false },
            enabled = dur > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatClock(if (dragging) (dragValue * dur).toLong() else pos), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) "-" + formatClock(dur - pos) else "", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            IconButton(onClick = { vm.seekBy(-15_000) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_replay), stringResource(R.string.back_15), Modifier.size(34.dp))
            }
            PlayButton(player, size = 76, onToggle = vm::togglePlay)
            IconButton(onClick = { vm.seekBy(30_000) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.forward_30), Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        AssistChip(
            onClick = { vm.nextSpeed() },
            label = { Text(stringResource(R.string.speed_fmt, speedLabel(speed))) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_speed), null, Modifier.size(18.dp)) },
        )
    }
}
