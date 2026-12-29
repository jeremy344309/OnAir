package com.israeliradio.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.israeliradio.app.R
import com.israeliradio.app.win.WinPrefs

/** What only a computer has. */
@Composable
fun ComputerPage() {
    val tray by WinPrefs.tray.collectAsState(); val start by WinPrefs.atStart.collectAsState(); val keys by WinPrefs.mediaKeys.collectAsState()
    SettingsGroup(null) {
        SettingsSwitch(stringResource(R.string.win_tray), stringResource(R.string.win_tray_desc), R.drawable.ic_play, tray == true, best = true, tip = R.string.win_tray_tip) { WinPrefs.setTray(it) }
        SettingsSwitch(stringResource(R.string.win_keys), stringResource(R.string.win_keys_desc), R.drawable.ic_skip_next, keys, best = true, tip = R.string.win_keys_tip) { WinPrefs.setMediaKeys(it) }
        SettingsSwitch(stringResource(R.string.win_start), stringResource(R.string.win_start_desc), R.drawable.ic_replay, start, best = false, tip = R.string.win_start_tip) { WinPrefs.setAtStart(it) }
    }
    SettingsGroup(stringResource(R.string.win_shortcuts)) { for (l in stringResource(R.string.win_shortcuts_list).split('\n')) { val (k, t) = l.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }; androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { Text(k, androidx.compose.ui.Modifier.width(170.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); Text(t, style = MaterialTheme.typography.bodyMedium) } } }
}
