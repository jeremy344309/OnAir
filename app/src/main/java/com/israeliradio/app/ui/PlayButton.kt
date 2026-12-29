package com.israeliradio.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R

@Composable
fun PlayButton(player: PlayerUi, size: Int, onToggle: () -> Unit) {
    // Always the same size, so nothing moves while it connects.
    Box(Modifier.size((size + 8).dp), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onToggle,
            modifier = Modifier.size(size.dp),
            colors = IconButtonDefaults.filledIconButtonColors(),
        ) {
            Icon(
                painterResource(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = stringResource(if (player.wantsToPlay) R.string.pause else R.string.play),
                modifier = Modifier.size((size * 0.55f).dp),
            )
        }
        if (player.buffering) CircularProgressIndicator(Modifier.size((size + 8).dp), strokeWidth = 3.dp)
    }
}

/** Says how a recording ended: where it is, that nothing was recorded, or why it failed. One message, after the file is closed. */
@Composable
fun RecordingEnds(vm: PlayerViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        vm.recordingEnds.collect { e ->
            val text = when (e) {
                is com.israeliradio.app.playback.RecordingEnd.Saved -> ctx.getString(R.string.recording_saved_fmt, e.fileName)
                is com.israeliradio.app.playback.RecordingEnd.Nothing -> ctx.getString(R.string.recording_nothing)
                is com.israeliradio.app.playback.RecordingEnd.Failed -> ctx.getString(R.string.recording_failed_fmt, ctx.getString(plainReason(e.why)))
            }
            android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
