package com.israeliradio.app.ui

import kotlinx.coroutines.launch
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.israeliradio.app.BuildConfig
import com.israeliradio.app.R
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.SongLanguage
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: PlayerViewModel,
    quality: Quality,
    songLanguage: SongLanguage,
    levelerOn: Boolean,
    songId: com.israeliradio.app.songid.SongIdMode,
    visualizer: VisualizerStyle,
    peoplePhotos: Boolean,
    peopleYears: Boolean,
) {
    var confirmReset by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    val eq by vm.eq.collectAsStateWithLifecycle()
    val hidden by vm.homeHidden.collectAsStateWithLifecycle()
    val carInfo by vm.carInfoTab.collectAsStateWithLifecycle()
    val carQ by vm.carQuality.collectAsStateWithLifecycle()
    val carP by vm.carPhotos.collectAsStateWithLifecycle()
    val currentLang = remember { AppCompatDelegate.getApplicationLocales().toLanguageTags() }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.tab_settings)) })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionHeader(stringResource(R.string.quality_title))
            Choice(quality == Quality.AUTO, stringResource(R.string.quality_auto), stringResource(R.string.quality_auto_desc)) { vm.setQuality(Quality.AUTO) }
            Choice(quality == Quality.HIGH, stringResource(R.string.quality_high), stringResource(R.string.quality_high_desc)) { vm.setQuality(Quality.HIGH) }
            Choice(quality == Quality.DATA_SAVER, stringResource(R.string.quality_saver), stringResource(R.string.quality_saver_desc)) { vm.setQuality(Quality.DATA_SAVER) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.sound_title))
            Row(
                Modifier.fillMaxWidth().clickable { vm.setLeveler(!levelerOn) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.leveler_title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.leveler_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = levelerOn, onCheckedChange = { vm.setLeveler(it) })
            }

            Row(
                Modifier.fillMaxWidth().clickable { showEq = true }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.eq_title), style = MaterialTheme.typography.bodyLarge)
                    val preset = com.israeliradio.app.playback.EqPresets.byId(eq.preset)?.label(isHebrew()) ?: stringResource(R.string.eq_custom)
                    Text(
                        if (eq.enabled) preset else stringResource(R.string.eq_off),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_tune), null)
            }

            val openPlayer by vm.openPlayer.collectAsStateWithLifecycle()
            SwitchRow(stringResource(R.string.open_player_title), stringResource(R.string.open_player_desc), openPlayer) { vm.setOpenPlayer(it) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.tabs_title))
            val podsOn by vm.podcastsTab.collectAsStateWithLifecycle()
            val schedOn by vm.scheduleTab.collectAsStateWithLifecycle()
            SwitchRow(stringResource(R.string.tab_podcasts), stringResource(R.string.tab_podcasts_desc), podsOn) { vm.setPodcastsTab(it) }
            SwitchRow(stringResource(R.string.tab_schedule), stringResource(R.string.tab_schedule_desc), schedOn) { vm.setScheduleTab(it) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.home_section_title))
            Text(
                stringResource(R.string.home_order_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
            )
            val order by vm.homeOrder.collectAsStateWithLifecycle()
            val labels = mapOf(
                com.israeliradio.app.data.HomeSection.JUMP_BACK to R.string.jump_back_in,
                com.israeliradio.app.data.HomeSection.FAVORITES to R.string.tab_favorites,
                com.israeliradio.app.data.HomeSection.PODCASTS to R.string.home_podcasts,
                com.israeliradio.app.data.HomeSection.RECENT to R.string.recent_stations,
                com.israeliradio.app.data.HomeSection.MY_STREAMS to R.string.my_streams,
                com.israeliradio.app.data.HomeSection.TIME_OF_DAY to R.string.home_time_of_day,
                com.israeliradio.app.data.HomeSection.TRENDING to R.string.trending,
                com.israeliradio.app.data.HomeSection.FOR_YOU to R.string.for_you,
                com.israeliradio.app.data.HomeSection.COLLECTIONS to R.string.collections,
            )
            order.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(labels[s] ?: R.string.tab_home), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    androidx.compose.material3.IconButton(onClick = { vm.moveHomeSection(s, -1) }, enabled = i > 0) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_arrow_up), stringResource(R.string.move_earlier))
                    }
                    androidx.compose.material3.IconButton(onClick = { vm.moveHomeSection(s, 1) }, enabled = i < order.lastIndex) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_arrow_down), stringResource(R.string.move_later))
                    }
                    if (s == com.israeliradio.app.data.HomeSection.FAVORITES) Spacer(Modifier.width(52.dp))
                    else Switch(checked = s !in hidden, onCheckedChange = { vm.setHomeSection(s, it) })
                }
            }
            SwitchRow(stringResource(R.string.home_now_on_favs), null, com.israeliradio.app.data.HomeSection.NOW_ON_FAVORITES !in hidden) {
                vm.setHomeSection(com.israeliradio.app.data.HomeSection.NOW_ON_FAVORITES, it)
            }
            TextButton(onClick = { vm.resetHome() }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.reset_home)) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.viz_title))
            Text(
                stringResource(R.string.viz_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            listOf(
                VisualizerStyle.BARS to R.string.viz_bars, VisualizerStyle.MIRROR to R.string.viz_mirror,
                VisualizerStyle.WAVE to R.string.viz_wave, VisualizerStyle.RING to R.string.viz_ring, VisualizerStyle.OFF to R.string.viz_off,
            ).forEach { (s, label) -> Choice(visualizer == s, stringResource(label), null) { vm.setVisualizer(s) } }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.people_title))
            SwitchRow(stringResource(R.string.people_photos), stringResource(R.string.people_photos_desc), peoplePhotos) { vm.setPeoplePhotos(it) }
            SwitchRow(stringResource(R.string.people_years), stringResource(R.string.people_years_desc), peopleYears) { vm.setPeopleYears(it) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.language_title))
            val langs = listOf("" to stringResource(R.string.language_system), "iw" to stringResource(R.string.language_he), "en" to stringResource(R.string.language_en))
            langs.forEach { (tag, label) ->
                val selected = if (tag.isEmpty()) currentLang.isEmpty() else currentLang.startsWith(tag) || (tag == "iw" && currentLang.startsWith("he"))
                Choice(selected, label, null) {
                    AppCompatDelegate.setApplicationLocales(
                        if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.song_lang_title))
            Text(
                stringResource(R.string.song_lang_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Choice(songLanguage == SongLanguage.BY_SONG, stringResource(R.string.song_lang_by_song), stringResource(R.string.song_lang_by_song_desc)) { vm.setSongLanguage(SongLanguage.BY_SONG) }
            Choice(songLanguage == SongLanguage.AUTO, stringResource(R.string.song_lang_auto), null) { vm.setSongLanguage(SongLanguage.AUTO) }
            Choice(songLanguage == SongLanguage.HEBREW, stringResource(R.string.language_he), null) { vm.setSongLanguage(SongLanguage.HEBREW) }
            Choice(songLanguage == SongLanguage.ENGLISH, stringResource(R.string.language_en), null) { vm.setSongLanguage(SongLanguage.ENGLISH) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.song_id_title))
            Text(
                stringResource(R.string.song_id_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Choice(songId == com.israeliradio.app.songid.SongIdMode.AUTO, stringResource(R.string.song_id_auto), stringResource(R.string.song_id_auto_desc)) { vm.setSongIdMode(com.israeliradio.app.songid.SongIdMode.AUTO) }
            Choice(songId == com.israeliradio.app.songid.SongIdMode.ALWAYS, stringResource(R.string.song_id_always), stringResource(R.string.song_id_always_desc)) { vm.setSongIdMode(com.israeliradio.app.songid.SongIdMode.ALWAYS) }
            Choice(songId == com.israeliradio.app.songid.SongIdMode.OFF, stringResource(R.string.song_id_off), null) { vm.setSongIdMode(com.israeliradio.app.songid.SongIdMode.OFF) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.idle_stop_title))
            Text(
                stringResource(R.string.idle_stop_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val idle by vm.idleStopMinutes.collectAsStateWithLifecycle()
            for (m in com.israeliradio.app.data.UserRepository.IDLE_CHOICES) {
                Choice(idle == m, if (m == 0) stringResource(R.string.idle_stop_never) else stringResource(R.string.idle_stop_after_fmt, m), null) { vm.setIdleStopMinutes(m) }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.favorites_section))
            OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(stringResource(R.string.reset_favorites))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.car_title))
            SwitchRow(stringResource(R.string.car_info_setting), stringResource(R.string.car_info_setting_desc), carInfo) { vm.setCarInfoTab(it) }
            SwitchRow(stringResource(R.string.car_quality_setting), stringResource(R.string.car_quality_setting_desc), carQ) { vm.setCarQuality(it) }
            SwitchRow(stringResource(R.string.car_photos_setting), stringResource(R.string.car_photos_setting_desc), carP) { vm.setCarPhotos(it) }
            Text(
                stringResource(R.string.car_steps),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.diag_title))
            val diagOn by vm.diagOn.collectAsStateWithLifecycle()
            val diagCtx = androidx.compose.ui.platform.LocalContext.current
            val diagScope = androidx.compose.runtime.rememberCoroutineScope()
            SwitchRow(stringResource(R.string.diag_keep), stringResource(R.string.diag_keep_desc), diagOn) { vm.setDiag(it) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilledTonalButton(onClick = {
                    diagScope.launch {
                        val f = vm.buildReport()
                        val uri = androidx.core.content.FileProvider.getUriForFile(diagCtx, diagCtx.packageName + ".reports", f)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, f.name)
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        diagCtx.startActivity(android.content.Intent.createChooser(send, diagCtx.getString(R.string.diag_send)))
                    }
                }) { Text(stringResource(R.string.diag_send)) }
                androidx.compose.material3.OutlinedButton(onClick = {
                    diagScope.launch {
                        val f = vm.buildReport()
                        val ok = vm.saveReportToDownloads(f) != null
                        android.widget.Toast.makeText(
                            diagCtx,
                            if (ok) diagCtx.getString(R.string.diag_saved_fmt, f.name) else diagCtx.getString(R.string.load_error),
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }) { Text(stringResource(R.string.diag_save)) }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.backup_title))
            BackupSection(vm)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.updates_title))
            UpdatesSection(vm)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.about_title))
            Text(
                stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Text(
                stringResource(R.string.sources_credit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
    if (showEq) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showEq = false }) { EqualizerPanel(vm) }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(stringResource(R.string.reset_confirm)) },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetFavorites() }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            desc?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, desc: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(2.dp))
}

/** Back up to a file / restore from a file (favorites, settings, saved songs, podcasts). */
@Composable
private fun BackupSection(vm: PlayerViewModel) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<com.israeliradio.app.data.Backup.Contents?>(null) }
    var busy by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.backup_failed_fmt)
    val saved = stringResource(R.string.backup_saved)
    val restored = stringResource(R.string.backup_restored)
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = runCatching { vm.writeBackup(uri) }.fold({ saved }, { failed.format(it.message ?: "?") })
            busy = false
        }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { vm.readBackup(uri) }.fold({ pending = it; message = null }, { message = failed.format(it.message ?: "?") })
            busy = false
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.backup_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedButton(enabled = !busy, onClick = { save.launch("OnAir-backup-${java.time.LocalDate.now()}.json") }) { Text(stringResource(R.string.backup_save)) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }) { Text(stringResource(R.string.backup_restore)) }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
    }
    pending?.let { c ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_confirm_title)) },
            text = { Text(stringResource(R.string.backup_confirm_fmt, c.createdAt.replace('T', ' '), c.favorites, c.myStations, c.savedSongs, c.podcastCount)) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        busy = true
                        message = runCatching { vm.restoreBackup(c) }.fold({ restored }, { failed.format(it.message ?: "?") })
                        busy = false
                    }
                }) { Text(stringResource(R.string.backup_restore_button)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Current version, "Check for updates", and download/install of a newer one. */
@Composable
private fun UpdatesSection(vm: PlayerViewModel) {
    val st by vm.updateState.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        val line = when (val s = st) {
            com.israeliradio.app.data.Updates.State.Idle -> stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME)
            com.israeliradio.app.data.Updates.State.Checking -> stringResource(R.string.update_checking)
            com.israeliradio.app.data.Updates.State.UpToDate -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
            is com.israeliradio.app.data.Updates.State.Available -> stringResource(R.string.update_available_fmt, s.release.versionName)
            is com.israeliradio.app.data.Updates.State.Downloading -> stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt())
            is com.israeliradio.app.data.Updates.State.Ready -> stringResource(R.string.update_ready_fmt, s.release.versionName)
            is com.israeliradio.app.data.Updates.State.Failed -> stringResource(R.string.update_failed) + " (" + s.message + ")"
        }
        Text(line, style = MaterialTheme.typography.bodyMedium)
        (st as? com.israeliradio.app.data.Updates.State.Downloading)?.let {
            androidx.compose.material3.LinearProgressIndicator(progress = { it.fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            when (val s = st) {
                is com.israeliradio.app.data.Updates.State.Available -> androidx.compose.material3.Button(onClick = { scope.launch { vm.installUpdate(s.release) } }) {
                    Text(stringResource(R.string.update_install))
                }
                is com.israeliradio.app.data.Updates.State.Ready -> androidx.compose.material3.Button(onClick = { vm.openInstaller(s) }) {
                    Text(stringResource(R.string.update_install))
                }
                com.israeliradio.app.data.Updates.State.Checking, is com.israeliradio.app.data.Updates.State.Downloading -> Unit
                else -> androidx.compose.material3.FilledTonalButton(onClick = { scope.launch { vm.checkForUpdate() } }) {
                    Text(stringResource(R.string.update_check))
                }
            }
        }
    }
}
