package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.BuildConfig
import com.israeliradio.app.R
import com.israeliradio.app.data.HomeSection
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.SongLanguage
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Settings: a few clear groups on one page; anything detailed opens a dialog or a page of its own.
 * Every row shows its current value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: PlayerViewModel,
    quality: Quality,
    songLanguage: SongLanguage,
    levelerOn: Boolean,
    songId: SongIdMode,
    visualizer: VisualizerStyle,
    peoplePhotos: Boolean,
    peopleYears: Boolean,
) {
    var page by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = page.isNotEmpty()) { page = "" }
    when (page) {
        "home" -> SubPage(stringResource(R.string.customize_home), { page = "" }) { HomeLayoutPage(vm) }
        "theme" -> SubPage(stringResource(R.string.look_title), { page = "" }) { ThemePage(vm) }
        "car" -> SubPage(stringResource(R.string.android_auto), { page = "" }) { CarPage(vm) }
        "data" -> SubPage(stringResource(R.string.backup_row), { page = "" }) { DataPage(vm) }
        "diag" -> SubPage(stringResource(R.string.diagnostics), { page = "" }) { DiagnosticsPage(vm) }
        "about" -> SubPage(stringResource(R.string.about_onair), { page = "" }) { AboutPage() }
        else -> SettingsRoot(vm, quality, songLanguage, levelerOn, songId, visualizer, peoplePhotos, peopleYears) { page = it }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) { content() }
    }
}

private enum class Ask { QUALITY, IDLE, SONG_ID, SONG_LANG, VIZ, LANG, THEME }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsRoot(
    vm: PlayerViewModel, quality: Quality, songLanguage: SongLanguage, levelerOn: Boolean, songId: SongIdMode,
    visualizer: VisualizerStyle, peoplePhotos: Boolean, peopleYears: Boolean, open: (String) -> Unit,
) {
    var ask by remember { mutableStateOf<Ask?>(null) }
    var showEq by remember { mutableStateOf(false) }
    val eq by vm.eq.collectAsStateWithLifecycle()
    val openPlayer by vm.openPlayer.collectAsStateWithLifecycle()
    val idle by vm.idleStopMinutes.collectAsStateWithLifecycle()
    val insights by vm.musicInsights.collectAsStateWithLifecycle()
    val music by vm.music.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val look by vm.look.collectAsStateWithLifecycle()
    val currentLang = remember(ask) { AppCompatDelegate.getApplicationLocales().toLanguageTags() }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val qualityLabel = stringResource(when (quality) { Quality.AUTO -> R.string.quality_auto; Quality.HIGH -> R.string.quality_high; Quality.DATA_SAVER -> R.string.quality_saver })
    val idleLabel = if (idle == 0) stringResource(R.string.idle_stop_never) else stringResource(R.string.idle_stop_after_fmt, idle)
    val songIdLabel = stringResource(when (songId) { SongIdMode.AUTO -> R.string.song_id_auto; SongIdMode.ALWAYS -> R.string.song_id_always; SongIdMode.OFF -> R.string.song_id_off })
    val songLangLabel = stringResource(when (songLanguage) {
        SongLanguage.BY_SONG -> R.string.song_lang_by_song; SongLanguage.AUTO -> R.string.song_lang_auto
        SongLanguage.HEBREW -> R.string.language_he; SongLanguage.ENGLISH -> R.string.language_en
    })
    val vizOptions = listOf(
        ChoiceOption(VisualizerStyle.BARS, stringResource(R.string.viz_bars)), ChoiceOption(VisualizerStyle.MIRROR, stringResource(R.string.viz_mirror)),
        ChoiceOption(VisualizerStyle.WAVE, stringResource(R.string.viz_wave)), ChoiceOption(VisualizerStyle.RING, stringResource(R.string.viz_ring)),
        ChoiceOption(VisualizerStyle.MUSIC_WHEEL, stringResource(R.string.viz_music_wheel)), ChoiceOption(VisualizerStyle.OFF, stringResource(R.string.viz_off)),
    )
    val langOptions = listOf(ChoiceOption("", stringResource(R.string.language_system)), ChoiceOption("iw", stringResource(R.string.language_he)), ChoiceOption("en", stringResource(R.string.language_en)))
    val langNow = when { currentLang.startsWith("iw") || currentLang.startsWith("he") -> "iw"; currentLang.startsWith("en") -> "en"; else -> "" }
    val themeOptions = listOf(ChoiceOption("SYSTEM", stringResource(R.string.theme_system)), ChoiceOption("LIGHT", stringResource(R.string.theme_light)), ChoiceOption("DARK", stringResource(R.string.theme_dark)))

    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        LargeTopAppBar(title = { Text(stringResource(R.string.tab_settings)) }, scrollBehavior = scroll)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
            SettingsGroup(stringResource(R.string.set_playback)) {
                SettingsRow(stringResource(R.string.quality_title), qualityLabel, R.drawable.ic_wifi) { ask = Ask.QUALITY }
                SettingsRow(
                    stringResource(R.string.eq_title),
                    if (eq.enabled) com.israeliradio.app.playback.EqPresets.byId(eq.preset)?.label(isHebrew()) ?: stringResource(R.string.eq_custom) else stringResource(R.string.eq_off),
                    R.drawable.ic_tune,
                ) { showEq = true }
                SettingsSwitch(stringResource(R.string.leveler_short), stringResource(R.string.leveler_desc), R.drawable.sym_volume_up, levelerOn) { vm.setLeveler(it) }
                SettingsSwitch(stringResource(R.string.open_player_short), null, R.drawable.sym_queue_music, openPlayer) { vm.setOpenPlayer(it) }
                SettingsRow(stringResource(R.string.stop_after_pause), idleLabel, R.drawable.sym_timer) { ask = Ask.IDLE }
            }
            SettingsGroup(stringResource(R.string.set_now_playing)) {
                SettingsRow(stringResource(R.string.song_id_title), songIdLabel, R.drawable.sym_mic) { ask = Ask.SONG_ID }
                SettingsRow(stringResource(R.string.song_lang_short), songLangLabel, R.drawable.sym_translate) { ask = Ask.SONG_LANG }
                val unavailable = music.available == false
                SettingsSwitch(
                    stringResource(R.string.music_insights_title),
                    when (music.unavailableReason.takeIf { unavailable }) {
                        "crashed" -> stringResource(R.string.music_off_crashed)
                        "low_memory" -> stringResource(R.string.music_off_low_memory)
                        null -> stringResource(R.string.music_insights_desc)
                        else -> stringResource(R.string.music_off_error)
                    },
                    R.drawable.sym_auto_awesome, insights && !unavailable,
                ) { on ->
                    if (unavailable && music.unavailableReason != "low_memory") { vm.retryMusic(); vm.setMusicInsights(true) } else vm.setMusicInsights(on)
                }
                SettingsRow(stringResource(R.string.viz_title), vizOptions.firstOrNull { it.value == visualizer }?.label, R.drawable.ic_graphic_eq) { ask = Ask.VIZ }
                SettingsSwitch(stringResource(R.string.photos_short), stringResource(R.string.people_photos_desc), R.drawable.sym_person, peoplePhotos) { vm.setPeoplePhotos(it) }
                SettingsSwitch(stringResource(R.string.years_short), stringResource(R.string.people_years_desc), R.drawable.ic_history, peopleYears) { vm.setPeopleYears(it) }
            }
            SettingsGroup(stringResource(R.string.set_appearance)) {
                SettingsRow(stringResource(R.string.language_title), langOptions.first { it.value == langNow }.label, R.drawable.sym_translate) { ask = Ask.LANG }
                SettingsRow(stringResource(R.string.look_title), lookName(look), R.drawable.sym_palette, chevron = true) { open("theme") }
                SettingsRow(stringResource(R.string.customize_home), null, R.drawable.ic_home, chevron = true) { open("home") }
            }
            SettingsGroup(null) {
                SettingsRow(stringResource(R.string.android_auto), stringResource(R.string.android_auto_desc), R.drawable.sym_directions_car, chevron = true) { open("car") }
            }
            SettingsGroup(stringResource(R.string.set_data)) {
                SettingsRow(stringResource(R.string.backup_row), stringResource(R.string.backup_row_desc), R.drawable.sym_backup, chevron = true) { open("data") }
            }
            SettingsGroup(stringResource(R.string.set_about_help)) {
                UpdatesRow(vm)
                SettingsRow(stringResource(R.string.diagnostics), stringResource(R.string.diagnostics_desc), R.drawable.sym_bug_report, chevron = true) { open("diag") }
                SettingsRow(stringResource(R.string.about_onair), stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME), R.drawable.sym_info, chevron = true) { open("about") }
            }
        }
    }

    when (ask) {
        Ask.QUALITY -> ChoiceDialog(stringResource(R.string.quality_title), listOf(
            ChoiceOption(Quality.AUTO, stringResource(R.string.quality_auto), stringResource(R.string.quality_auto_desc)),
            ChoiceOption(Quality.HIGH, stringResource(R.string.quality_high), stringResource(R.string.quality_high_desc)),
            ChoiceOption(Quality.DATA_SAVER, stringResource(R.string.quality_saver), stringResource(R.string.quality_saver_desc)),
        ), quality, { ask = null }) { vm.setQuality(it) }
        Ask.IDLE -> ChoiceDialog(stringResource(R.string.stop_after_pause),
            com.israeliradio.app.data.UserRepository.IDLE_CHOICES.map { m ->
                ChoiceOption(m, if (m == 0) stringResource(R.string.idle_stop_never) else stringResource(R.string.idle_stop_after_fmt, m))
            }, idle, { ask = null }) { vm.setIdleStopMinutes(it) }
        Ask.SONG_ID -> ChoiceDialog(stringResource(R.string.song_id_title), listOf(
            ChoiceOption(SongIdMode.AUTO, stringResource(R.string.song_id_auto), stringResource(R.string.song_id_auto_desc)),
            ChoiceOption(SongIdMode.ALWAYS, stringResource(R.string.song_id_always), stringResource(R.string.song_id_always_desc)),
            ChoiceOption(SongIdMode.OFF, stringResource(R.string.song_id_off)),
        ), songId, { ask = null }) { vm.setSongIdMode(it) }
        Ask.SONG_LANG -> ChoiceDialog(stringResource(R.string.song_lang_short), listOf(
            ChoiceOption(SongLanguage.BY_SONG, stringResource(R.string.song_lang_by_song), stringResource(R.string.song_lang_by_song_desc)),
            ChoiceOption(SongLanguage.AUTO, stringResource(R.string.song_lang_auto)),
            ChoiceOption(SongLanguage.HEBREW, stringResource(R.string.language_he)),
            ChoiceOption(SongLanguage.ENGLISH, stringResource(R.string.language_en)),
        ), songLanguage, { ask = null }) { vm.setSongLanguage(it) }
        Ask.VIZ -> ChoiceDialog(stringResource(R.string.viz_title), vizOptions, visualizer, { ask = null }) { vm.setVisualizer(it) }
        Ask.LANG -> ChoiceDialog(stringResource(R.string.language_title), langOptions, langNow, { ask = null }) { tag ->
            vm.setAppLanguage(tag)
            AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
        }
        Ask.THEME -> ChoiceDialog(stringResource(R.string.theme_title), themeOptions, theme, { ask = null }) { vm.setTheme(it) }
        null -> Unit
    }
    if (showEq) androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showEq = false }) { EqualizerPanel(vm) }
}

/** Tabs and the order of the sections on Home. */
@Composable
private fun HomeLayoutPage(vm: PlayerViewModel) {
    val podsOn by vm.podcastsTab.collectAsStateWithLifecycle()
    val schedOn by vm.scheduleTab.collectAsStateWithLifecycle()
    val hidden by vm.homeHidden.collectAsStateWithLifecycle()
    val order by vm.homeOrder.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.tabs_title)) {
        SettingsSwitch(stringResource(R.string.tab_podcasts), stringResource(R.string.tab_podcasts_desc), R.drawable.ic_podcast, podsOn) { vm.setPodcastsTab(it) }
        SettingsSwitch(stringResource(R.string.tab_schedule), stringResource(R.string.tab_schedule_desc), R.drawable.ic_schedule, schedOn) { vm.setScheduleTab(it) }
    }
    val labels = mapOf(
        HomeSection.JUMP_BACK to R.string.jump_back_in, HomeSection.FAVORITES to R.string.tab_favorites, HomeSection.PODCASTS to R.string.home_podcasts,
        HomeSection.RECENT to R.string.recent_stations, HomeSection.MY_STREAMS to R.string.my_streams, HomeSection.TIME_OF_DAY to R.string.home_time_of_day,
        HomeSection.TRENDING to R.string.trending, HomeSection.FOR_YOU to R.string.for_you, HomeSection.COLLECTIONS to R.string.collections,
    )
    SettingsGroup(stringResource(R.string.home_section_title)) {
        SettingsNote(stringResource(R.string.home_order_hint))
        order.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(labels[s] ?: R.string.tab_home), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.moveHomeSection(s, -1) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.move_earlier)) }
                IconButton(onClick = { vm.moveHomeSection(s, 1) }, enabled = i < order.lastIndex) { Icon(painterResource(R.drawable.ic_arrow_down), stringResource(R.string.move_later)) }
                if (s == HomeSection.FAVORITES) Spacer(Modifier.width(52.dp)) else Switch(checked = s !in hidden, onCheckedChange = { vm.setHomeSection(s, it) })
            }
        }
        SettingsSwitch(stringResource(R.string.home_now_on_favs), null, null, HomeSection.NOW_ON_FAVORITES !in hidden) { vm.setHomeSection(HomeSection.NOW_ON_FAVORITES, it) }
        SettingsButtons { TextButton(onClick = { vm.resetHome() }) { Text(stringResource(R.string.reset_home)) } }
    }
}

@Composable
private fun CarPage(vm: PlayerViewModel) {
    val carInfo by vm.carInfoTab.collectAsStateWithLifecycle()
    val carQ by vm.carQuality.collectAsStateWithLifecycle()
    val carP by vm.carPhotos.collectAsStateWithLifecycle()
    SettingsGroup(null) {
        SettingsSwitch(stringResource(R.string.car_info_setting), stringResource(R.string.car_info_setting_desc), R.drawable.sym_info, carInfo) { vm.setCarInfoTab(it) }
        SettingsSwitch(stringResource(R.string.car_quality_setting), stringResource(R.string.car_quality_setting_desc), R.drawable.ic_wifi, carQ) { vm.setCarQuality(it) }
        SettingsSwitch(stringResource(R.string.car_photos_setting), stringResource(R.string.car_photos_setting_desc), R.drawable.sym_photo_library, carP) { vm.setCarPhotos(it) }
    }
    SettingsGroup(stringResource(R.string.car_setup_title)) { SettingsNote(stringResource(R.string.car_steps)) }
}

@Composable
private fun DataPage(vm: PlayerViewModel) {
    var confirmReset by remember { mutableStateOf(false) }
    SettingsGroup(null) { BackupSection(vm) }
    SettingsGroup(stringResource(R.string.favorites_section)) {
        SettingsRow(stringResource(R.string.reset_favorites_short), null, R.drawable.ic_star_border, danger = true) { confirmReset = true }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text(stringResource(R.string.reset_confirm)) },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetFavorites() }) { Text(stringResource(R.string.reset_replace), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DiagnosticsPage(vm: PlayerViewModel) {
    val diagOn by vm.diagOn.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SettingsGroup(null) {
        SettingsSwitch(stringResource(R.string.diag_keep), stringResource(R.string.diag_keep_desc), R.drawable.sym_bug_report, diagOn) { vm.setDiag(it) }
        SettingsButtons {
            androidx.compose.material3.FilledTonalButton(onClick = {
                scope.launch {
                    val f = vm.buildReport()
                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".reports", f)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, f.name)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(android.content.Intent.createChooser(send, ctx.getString(R.string.diag_send)))
                }
            }) { Text(stringResource(R.string.diag_send)) }
            OutlinedButton(onClick = {
                scope.launch {
                    val f = vm.buildReport()
                    val ok = vm.saveReportToDownloads(f) != null
                    android.widget.Toast.makeText(ctx, if (ok) ctx.getString(R.string.diag_saved_fmt, f.name) else ctx.getString(R.string.load_error), android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text(stringResource(R.string.diag_save)) }
        }
    }
}

@Composable
private fun AboutPage() {
    SettingsGroup(null) {
        SettingsNote(stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME))
        SettingsNote(stringResource(R.string.sources_credit))
        SettingsNote(stringResource(R.string.credits_models))
    }
}

/** The app version, with "Check for updates" or the update's progress, in one row. */
@Composable
private fun UpdatesRow(vm: PlayerViewModel) {
    val st by vm.updateState.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val line = when (val s = st) {
        com.israeliradio.app.data.Updates.State.Idle -> stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME)
        com.israeliradio.app.data.Updates.State.Checking -> stringResource(R.string.update_checking)
        com.israeliradio.app.data.Updates.State.UpToDate -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
        is com.israeliradio.app.data.Updates.State.Available -> stringResource(R.string.update_available_fmt, s.release.versionName)
        is com.israeliradio.app.data.Updates.State.Downloading -> stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt())
        is com.israeliradio.app.data.Updates.State.Ready -> stringResource(R.string.update_ready_fmt, s.release.versionName)
        is com.israeliradio.app.data.Updates.State.Failed -> stringResource(R.string.update_failed) + " (" + s.message + ")"
    }
    Column {
        SettingsRow(stringResource(R.string.updates_row), line, R.drawable.sym_system_update) {
            when (val s = st) {
                is com.israeliradio.app.data.Updates.State.Available -> scope.launch { vm.installUpdate(s.release) }
                is com.israeliradio.app.data.Updates.State.Ready -> vm.openInstaller(s)
                com.israeliradio.app.data.Updates.State.Checking, is com.israeliradio.app.data.Updates.State.Downloading -> Unit
                else -> scope.launch { vm.checkForUpdate() }
            }
        }
        (st as? com.israeliradio.app.data.Updates.State.Downloading)?.let {
            androidx.compose.material3.LinearProgressIndicator(progress = { it.fraction }, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs))
        }
        when (st) {
            is com.israeliradio.app.data.Updates.State.Available, is com.israeliradio.app.data.Updates.State.Ready -> SettingsButtons {
                androidx.compose.material3.Button(onClick = {
                    when (val s = st) {
                        is com.israeliradio.app.data.Updates.State.Available -> scope.launch { vm.installUpdate(s.release) }
                        is com.israeliradio.app.data.Updates.State.Ready -> vm.openInstaller(s)
                        else -> Unit
                    }
                }) { Text(stringResource(R.string.update_install)) }
            }
            else -> Unit
        }
    }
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

