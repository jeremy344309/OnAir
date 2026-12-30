package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.israeliradio.app.Here
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.HomeSection
import com.israeliradio.app.data.Quality
import com.israeliradio.app.data.SongLanguage
import com.israeliradio.app.songid.SongIdMode
import com.israeliradio.app.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Settings: five places, a search over all of them, and what changed lately. Anything detailed opens a dialog or
 * a page of its own. Every row shows its current value.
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
    isBox: Boolean = false,
    onBack: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf("") }
    // Pages one level further down lead back to the page they are on.
    val up = mapOf("terms" to "data", "diag" to "data", "about" to "data", "pictures" to "player", "viz" to "player", "home" to "look")
    // (Found by the search: back leads to the search.)
    var fromSearch by rememberSaveable { mutableStateOf("") }; val word = rememberSaveable { mutableStateOf("") }
    fun back() { if (page == fromSearch) { fromSearch = ""; page = "search" } else page = up[page].orEmpty(); if (page.isEmpty()) fromSearch = "" }
    BackHandler { if (page.isEmpty()) onBack() else back() }
    val open: (String) -> Unit = { page = it }
    @Composable fun Page(title: Int, reading: Boolean = false, content: @Composable () -> Unit) = SubPage(stringResource(title), ::back, reading, content)
    when (page) {
        "player" -> Page(R.string.set_player) { SoundSettings(vm, quality, levelerOn); PlayerSettings(vm, songLanguage, songId, visualizer, peoplePhotos, open) }
        // (A list of its own that scrolls: only what is in sight moves.)
        "viz" -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(R.string.viz_title), ::back); VizChooser(vm, title = false) }
        "pictures" -> Page(R.string.pictures_title) { PicturesInPlayer(vm, title = false) }
        "look" -> Page(if (isBox) R.string.language_title else R.string.set_look) {
            LanguageRow(vm)
            if (!isBox) { SettingsGroup(null) { SettingsRow(stringResource(R.string.set_home), stringResource(R.string.set_home_about), R.drawable.ic_home, chevron = true) { open("home") } }; Spacer(Modifier.height(Spacing.l)); ThemePage(vm) }
        }
        "home" -> Page(R.string.set_home) { HomeLayoutPage(vm) }
        "car" -> Page(R.string.set_car) { CarPage(vm) }
        "computer" -> Page(R.string.set_computer) { ComputerPage() }
        "data" -> Page(R.string.set_backup) { DataPage(vm); HelpGroup(vm, open) }
        "diag" -> Page(R.string.diag_send) { DiagnosticsPage(vm) }
        "terms" -> Page(R.string.terms_title, true) { AllTerms() }
        "about" -> Page(R.string.about_onair, true) { AboutPage() }
        "news" -> Page(R.string.news_all, true) { NewsPage() }
        "search" -> SettingsSearch(isBox, word, { word.value = ""; back() }) { fromSearch = it; open(it) }
        // (TV has pages of its own; the gear in the TV tab opens the same ones.)
        else -> if (page.startsWith("tv")) androidx.compose.runtime.key(page) { TvSettingsScreen(isBox, page.substringAfter(':', ""), ::back) } else SettingsRoot(vm, isBox, onBack, open)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubPage(title: String, onBack: () -> Unit, reading: Boolean = false, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(title, onBack)
        val at = rememberScrollState()
        Column(Modifier.fillMaxSize().then(if (reading) Modifier.boxScroll(at) else Modifier).verticalScroll(at).padding(bottom = Spacing.xxl)) { content() }
    }
}

/** One line of the first page: where to go, and what is there. */
private class Place(val key: String, val title: Int, val about: @Composable () -> String, val icon: Int)

/** The five places of the settings, each saying what is in it; below them what changed lately. */
@Composable
private fun SettingsRoot(vm: PlayerViewModel, isBox: Boolean, onBack: () -> Unit, open: (String) -> Unit) {
    val look by vm.look.collectAsStateWithLifecycle(); val update by vm.updateState.collectAsStateWithLifecycle()
    val places = listOfNotNull(
        Place("player", R.string.set_player, { stringResource(R.string.set_player_about) }, R.drawable.ic_play),
        Place("tv", R.string.tab_tv, { stringResource(R.string.set_tv_about) }, R.drawable.ic_tv),
        // The word for "language" is there in both, for whoever can't read the other one.
        if (isBox) Place("look", R.string.language_title, { "English / עברית" }, R.drawable.ic_public) else Place("look", R.string.set_look, { lookName(look) + ", " + stringResource(R.string.set_home) + ", " + "English / עברית" }, R.drawable.sym_palette),
        if (Here.COMPUTER) Place("computer", R.string.set_computer, { stringResource(R.string.set_computer_about) }, R.drawable.ic_settings) else if (isBox) null else Place("car", R.string.set_car, { stringResource(R.string.set_car_about) }, R.drawable.sym_directions_car),
        Place("data", R.string.set_backup, { (update as? com.israeliradio.app.data.Updates.State.Available)?.let { stringResource(R.string.update_available_fmt, it.release.versionName) } ?: stringResource(R.string.set_backup_about) }, R.drawable.sym_backup),
    )
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.tab_settings), if (isBox) null else onBack) {
            IconButton(onClick = { open("search") }) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search_settings)) }
        }
        val at = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(at).padding(top = Spacing.xs, bottom = Spacing.xxl)) {
            for (p in places) PressRow(RowAct.Open { open(p.key) }, least = 72.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(p.icon), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) { Text(stringResource(p.title), style = MaterialTheme.typography.titleMedium); Text(p.about(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LatestNews { open("news") }
        }
    }
}

private enum class Ask { QUALITY, IDLE, SONG_ID, SONG_LANG, LANG }

/** Pictures, songs, and the player's window. */
@Composable
private fun PlayerSettings(vm: PlayerViewModel, songLanguage: SongLanguage, songId: SongIdMode, visualizer: VisualizerStyle, peoplePhotos: Boolean, open: (String) -> Unit) {
    var ask by remember { mutableStateOf<Ask?>(null) }
    val layout by vm.playerLayout.collectAsStateWithLifecycle(); val openPlayer by vm.openPlayer.collectAsStateWithLifecycle()
    val insights by vm.musicInsights.collectAsStateWithLifecycle(); val music by vm.music.collectAsStateWithLifecycle(); val lyricsLookup by vm.lyricsLookup.collectAsStateWithLifecycle()
    val songIds = listOf(
        ChoiceOption(SongIdMode.AUTO, stringResource(R.string.song_id_auto), stringResource(R.string.song_id_auto_desc), stringResource(R.string.song_id_best)),
        ChoiceOption(SongIdMode.ALWAYS, stringResource(R.string.song_id_always), stringResource(R.string.song_id_always_desc)),
        ChoiceOption(SongIdMode.OFF, stringResource(R.string.song_id_off), stringResource(R.string.song_id_off_desc)),
    )
    val languages = listOf(
        ChoiceOption(SongLanguage.BY_SONG, stringResource(R.string.song_lang_by_song), stringResource(R.string.song_lang_by_song_desc), stringResource(R.string.song_lang_best)),
        ChoiceOption(SongLanguage.AUTO, stringResource(R.string.song_lang_auto)),
        ChoiceOption(SongLanguage.HEBREW, stringResource(R.string.language_he), stringResource(R.string.song_lang_always)),
        ChoiceOption(SongLanguage.ENGLISH, stringResource(R.string.language_en), stringResource(R.string.song_lang_always)),
    )
    SettingsGroup(stringResource(R.string.set_pictures)) {
        SettingsValue(stringResource(R.string.pictures_layout), stringResource(if (!peoplePhotos || layout == PlayerLayout.LARGE) PlayerLayout.LARGE.label else if (LocalBox.current) R.string.pic_box_people else layout.label)) { open("pictures") }
    }
    SettingsGroup(stringResource(R.string.set_songs)) {
        SettingsValue(stringResource(R.string.song_id_title), songIds.first { it.value == songId }.label) { ask = Ask.SONG_ID }
        SettingsValue(stringResource(R.string.song_lang_short), languages.first { it.value == songLanguage }.label) { ask = Ask.SONG_LANG }
        SettingsSwitch(stringResource(R.string.lyrics_lookup), stringResource(R.string.lyrics_lookup_desc), null, lyricsLookup, best = true, tip = R.string.tip_lyrics) { vm.setSwitch("lyrics_lookup", it) }
        val unavailable = music.available == false
        SettingsSwitch(
            stringResource(R.string.music_insights_title),
            when (music.unavailableReason.takeIf { unavailable }) {
                "crashed" -> stringResource(R.string.music_off_crashed)
                "low_memory" -> stringResource(R.string.music_off_low_memory)
                null -> stringResource(R.string.music_insights_desc)
                else -> stringResource(R.string.music_off_error)
            },
            null, insights && !unavailable, best = true, tip = R.string.tip_insights,
        ) { on -> if (unavailable && music.unavailableReason != "low_memory") { vm.retryMusic(); vm.setMusicInsights(true) } else vm.setMusicInsights(on) }
    }
    SettingsGroup(stringResource(R.string.set_player_window)) {
        SettingsValue(stringResource(R.string.viz_title), stringResource(visualizer.label)) { open("viz") }
        SettingsSwitch(stringResource(R.string.open_player_short), stringResource(R.string.open_player_desc), null, openPlayer, best = true, tip = R.string.tip_open_player) { vm.setOpenPlayer(it) }
    }
    when (ask) {
        Ask.SONG_ID -> ChoiceDialog(stringResource(R.string.song_id_title), songIds, songId, { ask = null }) { vm.setSongIdMode(it) }
        Ask.SONG_LANG -> ChoiceDialog(stringResource(R.string.song_lang_short), languages, songLanguage, { ask = null }) { vm.setSongLanguage(it) }
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundSettings(vm: PlayerViewModel, quality: Quality, levelerOn: Boolean) {
    var ask by remember { mutableStateOf<Ask?>(null) }; var showEq by remember { mutableStateOf(false) }
    val eqBase by vm.eq.collectAsStateWithLifecycle(); val eqOwn by vm.eqOutputs.collectAsStateWithLifecycle(); val output by vm.audioOutput.collectAsStateWithLifecycle()
    val eq = eqOwn[output.key] ?: eqBase; val idle by vm.idleStopMinutes.collectAsStateWithLifecycle()
    val pauses = com.israeliradio.app.data.UserRepository.IDLE_CHOICES.map { m -> ChoiceOption(m, if (m == 0) stringResource(R.string.idle_stop_never) else stringResource(R.string.idle_stop_after_fmt, m), if (m == 0) stringResource(R.string.idle_never_desc) else null, if (m == 30) stringResource(R.string.idle_best) else null) }
    SettingsGroup(stringResource(R.string.set_sound)) {
        SettingsValue(stringResource(R.string.quality_title), qualityOptions().first { it.value == quality }.label) { ask = Ask.QUALITY }
        SettingsValue(stringResource(R.string.eq_title), outputName(output) + ": " + if (eq.enabled) com.israeliradio.app.playback.EqPresets.byId(eq.preset)?.label(isHebrew()) ?: stringResource(R.string.eq_custom) else stringResource(R.string.eq_off)) { showEq = true }
        SettingsSwitch(stringResource(R.string.leveler_short), stringResource(R.string.leveler_desc), null, levelerOn, best = true, tip = R.string.tip_leveler) { vm.setLeveler(it) }
        if (!Here.COMPUTER) SettingsValue(stringResource(R.string.stop_after_pause), pauses.firstOrNull { it.value == idle }?.label.orEmpty()) { ask = Ask.IDLE }
    }
    when (ask) {
        Ask.QUALITY -> ChoiceDialog(stringResource(R.string.quality_title), qualityOptions(), quality, { ask = null }, stringResource(R.string.quality_note)) { vm.setQuality(it) }
        Ask.IDLE -> ChoiceDialog(stringResource(R.string.stop_after_pause), pauses, idle, { ask = null }, stringResource(R.string.idle_note)) { vm.setIdleStopMinutes(it) }
        else -> Unit
    }
    if (showEq) androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showEq = false }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) { EqualizerPanel(vm) }
}

@Composable
private fun LanguageRow(vm: PlayerViewModel) {
    var ask by remember { mutableStateOf(false) }
    val current = remember(ask) { AppCompatDelegate.getApplicationLocales().toLanguageTags() }
    val options = listOf(ChoiceOption("", stringResource(R.string.language_system), best = stringResource(R.string.language_best)), ChoiceOption("iw", stringResource(R.string.language_he)), ChoiceOption("en", stringResource(R.string.language_en)))
    val now = when { current.startsWith("iw") || current.startsWith("he") -> "iw"; current.startsWith("en") -> "en"; else -> "" }
    SettingsGroup(null) { SettingsRow("Language / שפה", options.first { it.value == now }.label, R.drawable.ic_public, chevron = true) { ask = true } }
    Spacer(Modifier.height(Spacing.l))
    if (ask) ChoiceDialog(stringResource(R.string.language_title), options, now, { ask = false }, stringResource(R.string.language_note)) { tag ->
        vm.setAppLanguage(tag)
        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
    }
}

@Composable
private fun HelpGroup(vm: PlayerViewModel, open: (String) -> Unit) {
    SettingsGroup(stringResource(R.string.set_help)) {
        UpdatesRow(vm)
        val check = androidx.compose.ui.platform.LocalContext.current.container.deviceCheck
        if (!Here.COMPUTER) SettingsRow(stringResource(R.string.ck_title), stringResource(R.string.ck_desc), R.drawable.sym_check, chevron = true) { check.open.value = true }
        SettingsRow(stringResource(R.string.diag_send), stringResource(R.string.diagnostics_desc), R.drawable.sym_bug_report, chevron = true) { open("diag") }
        SettingsRow(stringResource(R.string.terms_title), stringResource(R.string.terms_desc), R.drawable.ic_info, chevron = true) { open("terms") }
        SettingsRow(stringResource(R.string.about_onair), stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME), R.drawable.sym_info, chevron = true) { open("about") }
    }
}

/**
 * Every setting by name, with other words people use for it (also the names it had before), and the page it is on.
 * [on]: "p" phones, "b" TV boxes, "c" computers.
 */
private class Findable(val title: Int, val page: String, val place: Int, val words: String = "", val on: String = "pbc")
private val FINDABLE = listOf(
    Findable(R.string.quality_title, "player", R.string.set_player, "sound data saver bitrate mobile internet kbps צליל חיסכון נתונים גלישה איכות"),
    Findable(R.string.eq_title, "player", R.string.set_player, "sound bass treble preset צליל בס טרבל"),
    Findable(R.string.leveler_short, "player", R.string.set_player, "sound volume normalize loud quiet צליל ווליום עוצמה חזק חלש"),
    Findable(R.string.stop_after_pause, "player", R.string.set_player, "battery idle close timer סוללה סגירה טיימר", "pb"),
    Findable(R.string.pictures_title, "pictures", R.string.set_player, "layout cover people faces row tiles arrangement תמונות עטיפה פריסה סידור אנשים שורה אריחים"),
    Findable(R.string.photos_short, "pictures", R.string.pictures_title, "photo artist singer writer host image תמונה אמן זמר יוצר מגיש"),
    Findable(R.string.years_short, "pictures", R.string.pictures_title, "age born birth died גיל לידה פטירה"),
    Findable(R.string.song_id_title, "player", R.string.set_player, "shazam recognise recognize what song שאזאם זיהוי איזה שיר"),
    Findable(R.string.song_lang_short, "player", R.string.set_player, "hebrew english names עברית אנגלית שמות"),
    Findable(R.string.lyrics_lookup, "player", R.string.set_player, "words text karaoke מילים טקסט"),
    Findable(R.string.music_insights_title, "player", R.string.set_player, "analysis mood key tempo bpm instruments ניתוח קצב סולם כלים אווירה"),
    Findable(R.string.viz_title, "viz", R.string.set_player, "visualizer bars ring wheel needles meter piano kaleidoscope mountains tunnel bicycle runner plane motorcycle light scope animation spectrum ויזואלייזר גל עמודות טבעת אנימציה"),
    Findable(R.string.open_player_short, "player", R.string.set_player, "full screen automatically מסך מלא אוטומטי"),
    Findable(R.string.channel_lists, "tv:lists", R.string.tab_tv, "settings m3u m3u8 playlist add link file import google drive dropbox update remove undo הגדרות רשימה הוספה קישור קובץ ייבוא דרייב עדכון הסרה"),
    Findable(R.string.doubles_title, "tv:doubles", R.string.tab_tv, "double duplicate several twice backup links sources כפולים כפילויות גיבוי קישורים מקורות"),
    Findable(R.string.show_backups, "tv:doubles", R.string.tab_tv, "spare links hidden גיבוי קישורים"),
    Findable(R.string.arrange_channels, "tv:order", R.string.tab_tv, "sort order hide hidden show number name own מיון סדר הסתרה הצגה מספר שם"),
    Findable(R.string.group_names, "tv:names", R.string.tab_tv, "category rename קטגוריה שינוי שם"),
    Findable(R.string.tv_guide, "tv:guide", R.string.tab_tv, "epg xmltv schedule programmes שידורים תוכניות לוח"),
    Findable(R.string.guide_shift, "tv:guide", R.string.tab_tv, "hours wrong time zone earlier later שעות הזזה אזור זמן"),
    Findable(R.string.guide_mobile, "tv:guide", R.string.tab_tv, "data wifi internet נתונים גלישה", "pc"),
    Findable(R.string.watching, "tv:watching", R.string.tab_tv, "tv settings watch צפייה"),
    Findable(R.string.live_thumbnails, "tv:watching", R.string.tab_tv, "small pictures thumbnails preview תמונות קטנות"),
    Findable(R.string.start_on_last, "tv:watching", R.string.tab_tv, "last channel opens ערוץ אחרון פתיחה"),
    Findable(R.string.match_refresh, "tv:watching", R.string.tab_tv, "hz judder smooth הרץ חלק", "b"),
    Findable(R.string.screen_off_sound, "tv:watching", R.string.tab_tv, "background lock screen רקע נעילה מסך כבוי", "p"),
    Findable(R.string.auto_pip, "tv:watching", R.string.tab_tv, "mini window picture in picture pip חלון קטן", "p"),
    Findable(R.string.web_clear, "tv:watching", R.string.tab_tv, "web cookies browser privacy עוגיות דפדפן פרטיות"),
    Findable(R.string.check_channels, "tv:test", R.string.tab_tv, "test dead links answer silent בדיקה קישורים מתים"),
    Findable(R.string.language_title, "look", R.string.set_look, "language hebrew english עברית אנגלית שפה"),
    Findable(R.string.look_title, "look", R.string.set_look, "dark light colors night day retro neon wallpaper font צבעים כהה בהיר לילה יום עיצוב", "pc"),
    Findable(R.string.living_bg, "look", R.string.set_look, "background moving mood follows רקע נע אווירה", "pc"),
    Findable(R.string.home_section_title, "home", R.string.set_home, "rows order hide trending recent start שורות סדר הסתרה פופולריות", "pc"),
    Findable(R.string.home_now_on_favs, "home", R.string.set_home, "now playing on favorites מתנגן עכשיו מועדפים", "pc"),
    Findable(R.string.tabs_title, "home", R.string.set_home, "tv tab bottom show לשונית טלוויזיה", "pc"),
    Findable(R.string.android_auto, "car", R.string.set_car, "car screen מכונית רכב מסך", "p"),
    Findable(R.string.car_info_setting, "car", R.string.set_car, "song details tab שיר פרטים", "p"),
    Findable(R.string.car_quality_setting, "car", R.string.set_car, "sound quality bitrate איכות", "p"),
    Findable(R.string.car_photos_setting, "car", R.string.set_car, "photos people artist תמונות אנשים אמן", "p"),
    Findable(R.string.car_writers_setting, "car", R.string.set_car, "writers composers songwriters יוצרים מלחין כותב", "p"),
    Findable(R.string.old_car_title, "car", R.string.set_car, "bluetooth letters hebrew latin בלוטות׳ אותיות", "p"),
    Findable(R.string.set_computer, "computer", R.string.set_computer, "tray close start windows media keys shortcuts keyboard מגש חלון קיצורים מקלדת הפעלה", "c"),
    Findable(R.string.backup_row, "data", R.string.set_backup, "export import save file phone new שמירה שחזור קובץ טלפון חדש"),
    Findable(R.string.keep_lists, "data", R.string.set_backup, "tv lists google account private m3u רשימות טלוויזיה חשבון גוגל", "pb"),
    Findable(R.string.reset_favorites_short, "data", R.string.set_backup, "favorites delete start over מועדפים מחיקה"),
    Findable(R.string.updates_row, "data", R.string.set_backup, "version new download help גרסה חדשה הורדה עזרה"),
    Findable(R.string.news_all, "news", R.string.tab_settings, "what new changed changes versions release notes מה חדש שינויים גרסאות"),
    Findable(R.string.ck_title, "data", R.string.set_backup, "test check device problem report screenshots בדיקה מכשיר תקלה דוח צילומי מסך", "pb"),
    Findable(R.string.diag_send, "diag", R.string.set_backup, "problem bug log diagnostics help תקלה בעיה דוח עזרה"),
    Findable(R.string.terms_title, "terms", R.string.set_backup, "bitrate buffer hls codec resolution מונחים הסבר"),
    Findable(R.string.about_onair, "about", R.string.set_backup, "credits sources license קרדיטים מקורות"),
)

@Composable
private fun SettingsSearch(isBox: Boolean, words: androidx.compose.runtime.MutableState<String>, onBack: () -> Unit, open: (String) -> Unit) {
    var q by words; val word = q.trim().lowercase(); val here = if (Here.COMPUTER) 'c' else if (isBox) 'b' else 'p'
    val channels by androidx.compose.ui.platform.LocalContext.current.container.tvChannels.all.collectAsStateWithLifecycle(); val pages = remember(channels) { channels.any { ch -> ch.sources.any { it.web != null } } }
    // (That row is only there for who has such channels.)
    val all = FINDABLE.filter { here in it.on && (it.title != R.string.web_clear || pages) }.map { it to stringResource(it.title) }
    // (By its name, by other words for it, or by the place it is in: "tv" shows everything about TV.)
    val found = if (word.isEmpty()) all else { val places = all.associate { (f, _) -> f.place to stringResource(f.place).lowercase() }; all.filter { (f, t) -> word.split(' ').all { w -> w in t.lowercase() || f.words.split(' ').any { it.startsWith(w) } || places[f.place].orEmpty().split(' ').any { it.startsWith(w) } } } }
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(R.string.search_settings), onBack)
        SearchField(q, { q = it }, stringResource(R.string.search_settings), Modifier.padding(horizontal = 16.dp).readyToWrite())
        if (found.isEmpty()) MessageBox(stringResource(R.string.nothing_found))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = Spacing.s)) { for ((f, t) in found) SettingsRow(t, stringResource(f.place), null, chevron = true) { open(f.page) } }
    }
}

/** Tabs and the order of the sections on Home. */
@Composable
private fun HomeLayoutPage(vm: PlayerViewModel) {
    val tvOn by vm.tvTab.collectAsStateWithLifecycle()
    val hidden by vm.homeHidden.collectAsStateWithLifecycle()
    val order by vm.homeOrder.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.tabs_title)) {
        SettingsSwitch(stringResource(R.string.show_tv_tab), stringResource(R.string.tab_tv_desc), R.drawable.ic_tv, tvOn, tip = R.string.show_tv_tab_desc) { vm.setSwitch("tab_tv", it) }
    }
    val labels = mapOf(
        HomeSection.ARTISTS_ON to R.string.home_artists_on, HomeSection.JUMP_BACK to R.string.jump_back_in, HomeSection.ON_TV to R.string.on_tv_now, HomeSection.FAVORITES to R.string.tab_favorites,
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
        SettingsNote(stringResource(R.string.short_home_desc))
        SettingsButtons { TextButton(onClick = { vm.resetHome() }) { Text(stringResource(R.string.home_reset)) } }
    }
}

@Composable
private fun CarPage(vm: PlayerViewModel) {
    val carInfo by vm.carInfoTab.collectAsStateWithLifecycle()
    val carQ by vm.carQuality.collectAsStateWithLifecycle()
    val carP by vm.carPhotos.collectAsStateWithLifecycle()
    val writers by vm.carWriters.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.android_auto)) {
        SettingsSwitch(stringResource(R.string.car_info_setting), stringResource(R.string.car_info_setting_desc), R.drawable.sym_info, carInfo, best = true, tip = R.string.tip_car_info) { vm.setCarInfoTab(it) }
        SettingsSwitch(stringResource(R.string.car_quality_setting), stringResource(R.string.car_quality_setting_desc), R.drawable.ic_wifi, carQ, tip = R.string.tip_car_quality) { vm.setCarQuality(it) }
        SettingsSwitch(stringResource(R.string.car_photos_setting), stringResource(R.string.car_photos_setting_desc), R.drawable.sym_photo_library, carP, tip = R.string.tip_car_photos) { vm.setCarPhotos(it) }
        SettingsSwitch(stringResource(R.string.car_writers_setting), stringResource(R.string.car_writers_setting_desc), R.drawable.sym_edit, writers, tip = R.string.tip_car_writers) { vm.setSwitch("car_writers", it) }
    }
    OlderCarRadio(vm)
    SettingsGroup(stringResource(R.string.car_setup_title)) { SettingsNote(stringResource(R.string.car_steps)) }
}

/** A Bluetooth car radio without Hebrew letters: which device, what it shows, and how many letters fit. */
@Composable
private fun OlderCarRadio(vm: PlayerViewModel) {
    val output by vm.audioOutput.collectAsStateWithLifecycle()
    val marked by vm.latinDevices.collectAsStateWithLifecycle()
    val mode by vm.carLine.collectAsStateWithLifecycle()
    val letters by vm.carLetters.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Int?>(null) }
    val connected = output.name?.takeIf { output.kind == com.israeliradio.app.playback.AudioOutput.Kind.BLUETOOTH }
    val modes = listOf(
        ChoiceOption(com.israeliradio.app.playback.CarLineMode.ROTATE, stringResource(R.string.car_line_rotate), stringResource(R.string.car_line_rotate_desc), stringResource(R.string.car_line_best)),
        ChoiceOption(com.israeliradio.app.playback.CarLineMode.ARTIST_TITLE, stringResource(R.string.car_line_both), stringResource(R.string.car_line_both_desc)),
        ChoiceOption(com.israeliradio.app.playback.CarLineMode.TITLE, stringResource(R.string.car_line_title), stringResource(R.string.car_line_title_desc)),
    )
    SettingsGroup(stringResource(R.string.old_car_title)) {
        SettingsNote(stringResource(R.string.old_car_desc))
        val devices = (listOfNotNull(connected) + marked).distinct()
        if (connected == null) SettingsNote(stringResource(R.string.old_car_connect))
        for (d in devices) SettingsSwitch(d, stringResource(if (d == connected) R.string.connected_now else R.string.not_connected), R.drawable.sym_directions_car, d in marked, tip = R.string.tip_latin) { vm.setLatinDevice(d, it) }
        if (marked.isNotEmpty()) {
            SettingsRow(stringResource(R.string.car_line_mode), modes.first { it.value == mode }.label, R.drawable.sym_translate) { ask = "mode" }
            SettingsRow(stringResource(R.string.car_letters), letters.toString(), R.drawable.sym_tag) { ask = "letters" }
            SettingsButtons { OutlinedButton(onClick = { note = if (vm.testCarDisplay()) R.string.car_test_running else R.string.car_test_play_first }) { Text(stringResource(R.string.car_test)) } }
            SettingsNote(stringResource(note ?: R.string.car_test_desc))
        }
    }
    when (ask) {
        "mode" -> ChoiceDialog(stringResource(R.string.car_line_mode), modes, mode, { ask = "" }) { vm.setCarLine(it) }
        "letters" -> ChoiceDialog(stringResource(R.string.car_letters), (8..40 step 2).map { ChoiceOption(it, it.toString()) }, letters, { ask = "" }, stringResource(R.string.car_letters_note)) { vm.setCarLetters(it) }
    }
}

@Composable
private fun DataPage(vm: PlayerViewModel) {
    var confirmReset by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(R.string.backup_group)) {
        BackupSection(vm)
        val repo = androidx.compose.ui.platform.LocalContext.current.container.tvChannels; val tv by repo.prefs.collectAsStateWithLifecycle()
        if (!Here.COMPUTER) SettingsSwitch(stringResource(R.string.keep_lists), stringResource(R.string.keep_lists_desc), R.drawable.ic_tv, tv.keepLists == true, best = true, tip = R.string.keep_lists_tip) { on -> repo.edit { it.copy(keepLists = on) } }
    }
    SettingsGroup(stringResource(R.string.favorites_section)) {
        SettingsRow(stringResource(R.string.reset_favorites_short), null, R.drawable.ic_star_border, danger = true) { confirmReset = true }
    }
    val n = vm.user.collectAsStateWithLifecycle().value.favorites.size
    if (confirmReset) AskFirst(stringResource(R.string.reset_confirm_fmt, n), stringResource(R.string.reset_replace), { confirmReset = false }, stringResource(R.string.reset_favorites_short)) { vm.resetFavorites() }
}

@Composable
private fun DiagnosticsPage(vm: PlayerViewModel) {
    val diagOn by vm.diagOn.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var off by remember { mutableStateOf(false) }
    if (off) AskFirst(stringResource(R.string.diag_off_ask), stringResource(R.string.diag_off_btn), { off = false }) { vm.setDiag(false) }
    SettingsGroup(null) {
        SettingsSwitch(stringResource(R.string.diag_keep), stringResource(R.string.diag_keep_desc), R.drawable.sym_bug_report, diagOn, best = true, tip = R.string.tip_log) { if (it) vm.setDiag(true) else off = true }
        SettingsNote(stringResource(R.string.diag_holds))
        SettingsButtons {
            FilledTonalButton(onClick = {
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
                    android.widget.Toast.makeText(ctx, if (ok) ctx.getString(R.string.diag_saved_fmt, f.name) else ctx.getString(R.string.not_saved), android.widget.Toast.LENGTH_LONG).show()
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
        if (Here.COMPUTER) SettingsNote(stringResource(R.string.credits_computer))
    }
}

/** The app version, with "Check for updates" or the update's progress, in one row. */
@Composable
private fun UpdatesRow(vm: PlayerViewModel) {
    val st by vm.updateState.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val line = when (val s = st) {
        com.israeliradio.app.data.Updates.State.Idle -> stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME) + ". " + stringResource(R.string.updates_row_check)
        com.israeliradio.app.data.Updates.State.Checking -> stringResource(R.string.update_checking)
        com.israeliradio.app.data.Updates.State.UpToDate -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
        is com.israeliradio.app.data.Updates.State.Available -> stringResource(R.string.update_available_fmt, s.release.versionName)
        is com.israeliradio.app.data.Updates.State.Downloading -> stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt())
        is com.israeliradio.app.data.Updates.State.Ready -> stringResource(R.string.update_ready_fmt, s.release.versionName)
        is com.israeliradio.app.data.Updates.State.Failed -> stringResource(if (s.checking) R.string.update_failed else R.string.update_not_installed) + " " + stringResource(plainReason(s.message))
    }
    Column {
        SettingsRow(stringResource(R.string.updates_row), line, R.drawable.sym_system_update) {
            when (val s = st) {
                is com.israeliradio.app.data.Updates.State.Available -> scope.launch { vm.installUpdate(s.release) }
                is com.israeliradio.app.data.Updates.State.Ready -> vm.openInstaller(s)
                is com.israeliradio.app.data.Updates.State.Failed -> scope.launch { s.release?.let { vm.installUpdate(it) } ?: vm.checkForUpdate() }
                com.israeliradio.app.data.Updates.State.Checking, is com.israeliradio.app.data.Updates.State.Downloading -> Unit
                else -> scope.launch { vm.checkForUpdate() }
            }
        }
        (st as? com.israeliradio.app.data.Updates.State.Downloading)?.let {
            androidx.compose.material3.LinearProgressIndicator(progress = { it.fraction }, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs))
        }
        when (st) {
            is com.israeliradio.app.data.Updates.State.Available, is com.israeliradio.app.data.Updates.State.Ready -> SettingsButtons {
                Button(onClick = {
                    when (val s = st) {
                        is com.israeliradio.app.data.Updates.State.Available -> scope.launch { vm.installUpdate(s.release) }
                        is com.israeliradio.app.data.Updates.State.Ready -> vm.openInstaller(s)
                        else -> Unit
                    }
                }) { Text(stringResource(if (st is com.israeliradio.app.data.Updates.State.Ready) R.string.update_install_ready else R.string.update_install)) }
            }.also { SettingsNote(stringResource(R.string.update_what_happens)) }
            else -> Unit
        }
    }
}

/** Back up to a file / restore from a file (favorites, settings, saved songs, TV choices). */
@Composable
private fun BackupSection(vm: PlayerViewModel) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<com.israeliradio.app.data.Backup.Contents?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var withTv by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val tvLists by vm.tvLists.collectAsStateWithLifecycle()
    val failed = stringResource(R.string.backup_failed_fmt)
    val saved = stringResource(R.string.backup_saved)
    val tooBig = stringResource(R.string.backup_too_big)
    val restored = stringResource(R.string.backup_restored)
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = runCatching { vm.writeBackup(uri, withTv) }.fold({ saved }, { if (it is com.israeliradio.app.data.Backup.TooBig) tooBig else failed.format(ctx.getString(plainReason(it.message))) })
            busy = false
        }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { vm.readBackup(uri) }.fold({ pending = it; message = null }, { message = failed.format(ctx.getString(plainReason(it.message))) })
            busy = false
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.backup_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tvLists.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).toggleable(withTv, role = androidx.compose.ui.semantics.Role.Checkbox) { withTv = it }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Checkbox(withTv, null); Spacer(Modifier.width(12.dp))
            Column { Text(stringResource(R.string.backup_tv_links)); Text(stringResource(R.string.backup_tv_links_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedButton(enabled = !busy, onClick = { save.tryLaunch(ctx, "OnAir-backup-${java.time.LocalDate.now()}.json") }) { Text(stringResource(R.string.backup_save)) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(enabled = !busy, onClick = { open.tryLaunch(ctx, arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }) { Text(stringResource(R.string.backup_restore)) }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
    }
    pending?.let { c ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_confirm_title)) },
            text = { Text(
                // Every part that will be replaced is named, and the one that won't.
                stringResource(R.string.backup_confirm_fmt, c.createdAt.replace('T', ' '), c.favorites, c.myStations, c.savedSongs) + (if (c.hasTv) " " + stringResource(R.string.backup_confirm_tv) else "") +
                    (if (c.hasTvLists) " " + stringResource(R.string.backup_confirm_lists_fmt, androidx.compose.ui.res.pluralStringResource(R.plurals.channels_n, c.tvChannels, c.tvChannels)) else if (tvLists.isNotEmpty()) " " + stringResource(R.string.backup_confirm_no_lists) else "") + "\n\n" + stringResource(R.string.backup_no_undo),
            ) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        busy = true
                        message = runCatching { vm.restoreBackup(c) }.fold({ restored }, { failed.format(ctx.getString(plainReason(it.message))) })
                        busy = false
                    }
                }) { Text(stringResource(R.string.backup_restore_button)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

