package com.israeliradio.app.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvSort
import com.israeliradio.app.tv.TvState

/**
 * The one menu of a channel, the same wherever it is opened: held in a list, "More" while it is watched, on a TV box.
 * What there is no choice about isn't shown. What is seldom needed stands on a page of its own, "Edit channel".
 * @param watching how it is doing, when it is the channel on the screen
 * @param onInfo opens the statistics beside the picture (a TV box); else they open as a page of the menu
 */
@Composable
internal fun ChannelMenu(channel: TvChannel, inFavorites: Boolean = false, watching: TvState? = null, onInfo: (() -> Unit)? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current; val c = ctx.container; val repo = c.tvChannels; val tv = c.tv; val prefs by repo.prefs.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    val ch = remember(channel, prefs, all) { repo.find(channel.id) ?: channel }; val st = watching?.takeIf { it.channel?.id == channel.id }; val web = st?.web
    var page by remember { mutableStateOf("") }; val back = { page = "" }; val toEdit = { page = "edit" }
    when (page) {
        "sound" -> { TrackDialog(st ?: return, subtitles = false, back); return }
        "subtitles" -> { TrackDialog(st ?: return, subtitles = true, back); return }
        "size" -> { ChoiceDialog(stringResource(R.string.picture_size), sizeOptions(), (st ?: return).size, back, stringResource(R.string.size_note)) { tv.setSize(it) }; return }
        "quality" -> { ChoiceDialog(stringResource(R.string.t_quality), heightOptions(st ?: return), st.chosenHeight, back, stringResource(R.string.height_note)) { tv.setHeight(it) }; return }
        "source" -> { ChoiceDialog(stringResource(R.string.link_choice), sourceOptions(st ?: return), st.source, back, stringResource(R.string.source_note)) { tv.useSource(it) }; return }
        "details" -> { val info by tv.info.collectAsStateWithLifecycle(); TvSheet(back) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 32.dp)) { Text(stringResource(R.string.stream_info), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, top = 8.dp)); TvInfoPanel(info, st?.soundOnly == true); if (web == null && st?.soundOnly == false) SettingsRow(stringResource(R.string.sync_title), syncText(tv.sync.of(ch.id)), R.drawable.sym_volume_up, chevron = true) { page = "sync" } } }; return }
        "sync" -> { SoundSyncPage(ch) { page = if (onInfo != null) "edit" else "details" }; return }
        "edit" -> { EditChannel(ch, inFavorites, watched = st != null, onDone = if (st != null) back else onClose, onBack = back) { page = it }; return }
        "guide" -> { GuidePicker(ch, toEdit); return }
        "place" -> { PlaceSheet(ch, toEdit); return }
        "check" -> { LinksSheet(ch, toEdit); return }
        "to" -> { MoveTo(ch, toEdit); return }
    }
    MenuSheet(ch.displayName(isHebrew()), onClose) {
        if (st == null) {
            val fav = ch.id in prefs.favorites
            SettingsRow(stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite), null, if (fav) R.drawable.ic_star else R.drawable.ic_star_border) { repo.toggleFavorite(ch.id); onClose() }
            // (Among your favorites the order is always your own.)
            if (inFavorites) MoveRows(ch, true)
        } else {
            val info by tv.info.collectAsStateWithLifecycle()
            if (web != null && web.step != com.israeliradio.app.web.WebShow.Step.FAILED) {
                SettingsRow(stringResource(if (web.original) R.string.web_clean else R.string.web_original), stringResource(if (web.original) R.string.web_clean_desc else R.string.web_original_desc), R.drawable.ic_public) { tv.web.player.original(!web.original); onClose() }
                SettingsRow(stringResource(R.string.web_again), stringResource(R.string.web_again_desc), R.drawable.ic_replay) { tv.retry(); onClose() }
            }
            if (web == null && !st.soundOnly && (st.heights.size > 1 || st.chosenHeight != null)) SettingsRow(stringResource(R.string.t_quality), st.chosenHeight?.let { ltr("${it}p") } ?: info?.height?.let { stringResource(R.string.quality_auto_now_fmt, ltr("${it}p")) } ?: stringResource(R.string.quality_auto), R.drawable.ic_tune) { page = "quality" }
            if (st.audio.size > 1) SettingsRow(stringResource(R.string.info_sound), (st.audio.firstOrNull { it.selected } ?: st.audio.first()).let { t -> listOfNotNull(trackName(t, st.audio.indexOf(t)), info?.audioChannels?.let { channelsName(it) }).distinct().joinToString(", ") }, R.drawable.sym_volume_up) { page = "sound" }
            if (st.subtitles.isNotEmpty()) SettingsRow(stringResource(R.string.subtitles_word), st.subtitles.withIndex().firstOrNull { it.value.selected }?.let { trackName(it.value, it.index) } ?: stringResource(R.string.off_word), R.drawable.sym_lyrics) { page = "subtitles" }
            val spare = ch.sources.size - 1
            if (spare > 0) SettingsRow(stringResource(R.string.link_choice), (if (st.source == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, st.source)) + ", " + pluralStringResource(R.plurals.backups_n, spare, spare), R.drawable.ic_link) { page = "source" }
            if (web == null && !st.soundOnly) SettingsRow(stringResource(R.string.picture_size), sizeOptions().first { it.value == st.size }.label, R.drawable.ic_fullscreen) { page = "size" }
            SettingsRow(stringResource(R.string.stream_details), info?.let { healthWord(it.health) }, R.drawable.ic_info) { if (onInfo != null) onInfo() else page = "details" }
            if (!LocalBox.current) SettingsRow(stringResource(R.string.last_channel), stringResource(R.string.last_channel_desc), R.drawable.ic_replay) { if (!tv.lastChannel()) android.widget.Toast.makeText(ctx, ctx.getString(R.string.no_last_channel), android.widget.Toast.LENGTH_LONG).show(); onClose() }
        }
        SettingsRow(stringResource(R.string.edit_channel), stringResource(R.string.edit_channel_desc), R.drawable.sym_edit, chevron = true) { page = "edit" }
        if (st != null && !LocalBox.current) SettingsRow(stringResource(R.string.close_channel), stringResource(R.string.close_channel_desc), R.drawable.ic_stop) { tv.stop(); onClose() }
    }
}

/** What a channel's list got wrong, or you want otherwise: where it belongs, its schedule, its links, its place, whether it shows. */
@Composable
private fun EditChannel(ch: TvChannel, inFavorites: Boolean, watched: Boolean, onDone: () -> Unit, onBack: () -> Unit, open: (String) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle(); val scheduled = rememberNowNext()[ch.id] != null
    MenuSheet(stringResource(R.string.edit_channel) + ": " + own(ch.displayName(isHebrew())), onBack) {
        SettingsRow(stringResource(R.string.country_and_category), placeName(ch.country.orEmpty()) + ", " + categoryName(ch.category.orEmpty(), prefs.groupNames), R.drawable.ic_public) { open("place") }
        val picked = prefs.channels[ch.id]?.guideId
        SettingsRow(stringResource(R.string.choose_schedule), stringResource(if (picked == "") R.string.schedule_no else if (picked != null) R.string.picked_by_you else if (scheduled) R.string.schedule_found else R.string.none_word), R.drawable.ic_guide) { open("guide") }
        val dead = ch.sources.isNotEmpty() && ch.sources.all { repo.links[it]?.ok == false }
        // (The check stops the channel, and with it this menu; and a web page can only be tried by opening it.)
        if (!watched && ch.sources.any { it.web == null }) SettingsRow(stringResource(R.string.check_this), if (dead) stringResource(R.string.source_dead) else stringResource(R.string.check_this_desc), R.drawable.sym_check) { open("check") }
        // (On a TV box the details stand beside the picture and hold no buttons: there it is here.)
        if (watched && LocalBox.current && ch.sources.any { it.web == null }) SettingsRow(stringResource(R.string.sync_title), syncText(c.tv.sync.of(ch.id)), R.drawable.sym_volume_up) { open("sync") }
        // (The order of the channels is moved by hand only when it is your own.)
        if (prefs.sorting == TvSort.OWN) MoveRows(ch, false)
        if (!inFavorites) SettingsRow(stringResource(R.string.move_to_place), stringResource(if (prefs.sorting == TvSort.OWN) R.string.move_to_place_note else R.string.move_own_note), R.drawable.ic_swap_vert) { open("to") }
        val hidden = stringResource(R.string.channel_hidden_fmt, own(ch.displayName(isHebrew()))); val box = LocalBox.current
        SettingsRow(stringResource(R.string.hide_channel), stringResource(R.string.hide_channel_desc), R.drawable.ic_close) { repo.setHidden(ch.id, true); if (box) UndoNotes.say(hidden) else UndoNotes.say(hidden) { repo.setHidden(ch.id, false) }; onDone() }
    }
}

@Composable
private fun MoveRows(ch: TvChannel, inFavorites: Boolean) {
    val repo = LocalContext.current.container.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle()
    val among = if (inFavorites) stringResource(R.string.tab_favorites) else placeName(ch.country.orEmpty()) + ", " + categoryName(ch.category.orEmpty(), prefs.groupNames)
    SettingsRow(stringResource(R.string.move_up_list), stringResource(R.string.move_one_fmt, among) + " (" + placeInList(ch, inFavorites) + ")", R.drawable.ic_arrow_up) { repo.move(ch.id, -1, inFavorites) }
    SettingsRow(stringResource(R.string.move_down_list), stringResource(R.string.move_one_fmt, among), R.drawable.ic_arrow_down) { repo.move(ch.id, 1, inFavorites) }
}

@Composable
private fun MoveTo(ch: TvChannel, onClose: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle(); val moved = stringResource(R.string.moved_fmt, own(ch.displayName(isHebrew())))
    TextDialog(stringResource(R.string.move_to_place), "", stringResource(R.string.move_to_place_note), KeyboardType.Number, stringResource(R.string.ok_word), onClose, stringResource(R.string.move_to_place_note)) { t -> t.toIntOrNull()?.let { val sort = prefs.sort; val was = prefs.order; repo.moveTo(ch.id, it - 1); UndoNotes.say(moved) { repo.putOrder(sort, was) } } }
}

@Composable
private fun MenuSheet(title: String, onClose: () -> Unit, rows: @Composable ColumnScope.() -> Unit) = TvSheet(onClose) {
    Text(title, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
    // (On a TV box the remote starts on the first row, whichever that is.)
    Column(Modifier.boxFirst().focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), content = rows)
}

/** Tries a channel's links now, and shows for each of them what came of it and when. */
@Composable
private fun LinksSheet(c: TvChannel, onClose: () -> Unit) {
    val con = LocalContext.current.container; val repo = con.tvChannels; val book by repo.links.data.collectAsStateWithLifecycle(); val run by con.tvTest.state.collectAsStateWithLifecycle()
    var other by remember { mutableStateOf(false) }
    LaunchedEffect(c.id) { if (run.running) other = true else { con.tv.stop(); con.tvTest.startOne(c) } }
    TvSheet(onClose) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text(c.displayName(isHebrew()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (other) Text(stringResource(R.string.check_other), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        if (run.running && !other) { Text(stringResource(R.string.testing_fmt, run.done, run.total), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)); androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
        c.sources.forEachIndexed { i, s -> if (s.web != null) return@forEachIndexed; val l = book.links[repo.links.key(s)]
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text((if (i == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, i)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(when { l == null -> stringResource(R.string.link_unknown); l.ok -> l.height?.let { stringResource(R.string.link_ok_fmt, ltr("${it}p")) } ?: stringResource(R.string.link_ok); else -> whyText(l.why) } + (l?.let { ". " + stringResource(R.string.checked_when_fmt, whenText(it.at)) } ?: ""), style = MaterialTheme.typography.bodyMedium, color = if (l?.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp).boxFirst()) { Text(stringResource(R.string.done_word)) }
    } }
}

/** Subtitle or sound tracks, as one list. */
@Composable
internal fun TrackDialog(st: TvState, subtitles: Boolean, onClose: () -> Unit) {
    val tv = LocalContext.current.container.tv
    val list = if (subtitles) st.subtitles else st.audio
    val options = (if (subtitles) listOf(ChoiceOption("", stringResource(R.string.off_word), if (list.isEmpty()) stringResource(R.string.no_subtitles) else null)) else emptyList()) +
        list.mapIndexed { i, t -> ChoiceOption(t.id, trackName(t, i)) }
    if (options.isEmpty()) { ChoiceDialog(stringResource(R.string.info_sound), listOf(ChoiceOption("", stringResource(R.string.one_sound))), "", onClose) {}; return }
    ChoiceDialog(stringResource(if (subtitles) R.string.subtitles_word else R.string.info_sound), options, list.firstOrNull { it.selected }?.id ?: "", onClose) { id ->
        val t = list.firstOrNull { it.id == id }
        if (subtitles) tv.setSubtitles(t) else if (t != null) tv.setAudio(t)
    }
}
