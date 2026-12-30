package com.israeliradio.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.SoundSync
import com.israeliradio.app.tv.TvChannel

/** "0.25 s later" */
@Composable
fun syncText(ms: Int): String { val s = ltr(java.math.BigDecimal(kotlin.math.abs(ms)).movePointLeft(3).stripTrailingZeros().toPlainString())
    return if (ms == 0) stringResource(R.string.sync_none) else stringResource(if (ms > 0) R.string.sync_later_fmt else R.string.sync_earlier_fmt, s) }

/** For a channel whose sound doesn't fit the lips: moves the sound, and it is remembered. */
@Composable
internal fun SoundSyncPage(ch: TvChannel, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv; val prefs by LocalContext.current.container.tvChannels.prefs.collectAsStateWithLifecycle(); val device by tv.sync.device.collectAsStateWithLifecycle()
    var all by rememberSaveable { mutableStateOf(false) }; val own = prefs.channels[ch.id]?.delay ?: 0; val now = if (all) device else own
    fun set(ms: Int) { val v = ms.coerceIn(-SoundSync.MOST, SoundSync.MOST); if (all) tv.sync.setDevice(v) else tv.sync.setChannel(ch.id, v) }
    androidx.compose.runtime.LaunchedEffect(own, device) { tv.applySync() }
    TvSheet(onClose) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.sync_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.sync_how), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(syncText(now), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        @Composable fun step(name: Int, d: Int, m: Modifier) = OutlinedButton(onClick = { set(now + d) }, modifier = m) { Text(stringResource(name) + " " + ltr(if (kotlin.math.abs(d) < 100) "0.05" else "0.5"), textAlign = TextAlign.Center) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { step(R.string.sync_earlier, -SoundSync.STEP, Modifier.weight(1f).boxFirst()); step(R.string.sync_later, SoundSync.STEP, Modifier.weight(1f)) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { step(R.string.sync_earlier, -500, Modifier.weight(1f)); step(R.string.sync_later, 500, Modifier.weight(1f)) }
        Column(Modifier.selectableGroup()) {
            PickRow(stringResource(R.string.sync_channel), !all, syncText(own), stringResource(R.string.sync_channel_best)) { all = false }
            PickRow(stringResource(R.string.sync_device), all, syncText(device) + ". " + stringResource(R.string.sync_device_desc)) { all = true }
        }
        if (now != 0) OutlinedButton(onClick = { set(0) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sync_reset)) }
    } }
}
