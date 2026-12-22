package com.israeliradio.app.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.playback.StreamRecorder
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Your recordings (saved in Music/OnAir): play, share, delete. */
@Composable
fun RecordingsList(vm: PlayerViewModel, player: PlayerUi) {
    val ctx = LocalContext.current
    val version by vm.recordingsVersion.collectAsStateWithLifecycle()
    val rec by vm.recordingState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val (state, retry) = rememberLoad("recordings", version) { vm.recordings() }
    val fmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
    Column(Modifier.fillMaxSize()) {
        Text(
            stringResource(if (android.os.Build.VERSION.SDK_INT >= 29) R.string.recordings_where else R.string.recordings_where_old), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        rec?.let { r ->
            ListItem(
                colors = clearList(),
                leadingContent = { Icon(painterResource(R.drawable.ic_record), null, tint = MaterialTheme.colorScheme.error) },
                headlineContent = { Text(stringResource(R.string.recording_now_fmt, r.stationName)) },
                supportingContent = { Text("%.1f MB".format(r.bytes / 1_000_000.0)) },
                trailingContent = { IconButton(onClick = { vm.stopRecording() }) { Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.stop)) } },
            )
        }
        when (state) {
            Load.Loading -> LoadingBox()
            is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
            is Load.Ready -> if (state.value.isEmpty()) MessageBox(stringResource(R.string.recordings_empty)) else LazyColumn(Modifier.fillMaxSize()) {
                items(state.value, key = { it.uri.toString() }) { r ->
                    val st = StreamRecorder.toStation(r)
                    ListItem(
                        modifier = Modifier.clickable { vm.play(st) }, colors = clearList(),
                        leadingContent = { Icon(painterResource(if (player.station?.id == st.id && player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), null) },
                        headlineContent = { Text(st.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            val parts = listOfNotNull(
                                Instant.ofEpochMilli(r.dateMs).atZone(ZoneId.systemDefault()).format(fmt),
                                formatDuration((r.durationMs / 1000).toInt().takeIf { it > 0 }),
                                "%.1f MB".format(r.sizeBytes / 1_000_000.0),
                            )
                            Text(parts.joinToString(" · "))
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = {
                                    val send = Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, r.uri)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    ctx.startActivity(Intent.createChooser(send, null))
                                }) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
                                var confirm by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                                IconButton(onClick = { confirm = true }) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.remove)) }
                                if (confirm) androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { confirm = false },
                                    text = { androidx.compose.material3.Text(stringResource(R.string.delete_recording_confirm)) },
                                    confirmButton = { androidx.compose.material3.TextButton(onClick = { confirm = false; scope.launch { vm.deleteRecording(r) } }) {
                                        androidx.compose.material3.Text(stringResource(R.string.remove), color = androidx.compose.material3.MaterialTheme.colorScheme.error) } },
                                    dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = false }) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } },
                                )
                            }
                        },
                    )
                    HorizontalDivider(Modifier.fillMaxWidth().padding(start = 56.dp), thickness = 0.5.dp)
                }
            }
        }
    }
}
