package com.israeliradio.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.GuideStatus
import com.israeliradio.app.tv.LinkResult
import com.israeliradio.app.tv.ListProblem
import com.israeliradio.app.tv.ListResult
import com.israeliradio.app.tv.M3uReader
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What came of adding or updating a list, in words. */
private fun problemText(e: Throwable): Int = when ((e as? ListProblem)?.kind) {
    ListProblem.Kind.NOT_A_LIST -> R.string.list_not_a_list; ListProblem.Kind.NO_CHANNELS -> R.string.list_no_channels; ListProblem.Kind.REFUSED -> R.string.list_refused
    ListProblem.Kind.TOO_BIG -> R.string.list_too_big; else -> R.string.list_not_reached
}

/** "From a file" and "From a link". Used on the empty TV tab, in Settings and on a TV box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddListButtons() {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<ListResult?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    // (In the app's scope: a big list goes on loading if you leave this page.)
    fun add(work: suspend () -> ListResult) {
        busy = true; done = null; problem = null
        val job = c.appScope.launch { val r = runCatching { work() }; withContext(Dispatchers.Main) { r.onSuccess { done = it }.onFailure { problem = problemText(it) }; busy = false } }
        job.invokeOnCompletion { if (it is CancellationException) busy = false }
    }
    var asked by remember { mutableStateOf(0L) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add { c.tvChannels.addFile(uri) }
        // Back at once: a TV box without a file picker only says so and returns.
        else if (android.os.SystemClock.elapsedRealtime() - asked < 900) { problem = R.string.no_file_picker; link = true }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                // Some TV boxes have no file picker: the link is offered instead.
                asked = android.os.SystemClock.elapsedRealtime()
                try { pick.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { problem = R.string.no_file_picker; link = true }
            }) { Text(stringResource(R.string.from_file)) }
            FilledTonalButton(enabled = !busy, onClick = { link = true }) { Text(stringResource(R.string.from_link)) }
        }
        if (busy) LinearProgressIndicator(Modifier.padding(top = 12.dp).fillMaxWidth(.6f))
        done?.let { r ->
            Text(
                pluralStringResource(R.plurals.channels_added, r.channels, r.channels) + (if (r.backups > 0) " " + stringResource(R.string.list_backups_fmt, r.backups) else "") + (if (r.guides > 0) " " + stringResource(R.string.list_guides_note) else ""),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp),
            )
        }
        problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
    }
    if (link) TextDialog(stringResource(R.string.from_link), "", stringResource(R.string.link_hint), KeyboardType.Uri, stringResource(R.string.add_word), { link = false }) { t -> add { c.tvChannels.addLink(t) } }
}

/** One line of text, asked for in a dialog. */
@Composable
internal fun TextDialog(title: String, start: String, hint: String, type: KeyboardType, ok: String, onClose: () -> Unit, note: String? = null, allowEmpty: Boolean = false, onText: (String) -> Unit) {
    var t by rememberSaveable { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = {
            Column {
                note?.let { Text(it, modifier = Modifier.padding(bottom = 8.dp)) }
                OutlinedTextField(t, { t = it }, singleLine = true, placeholder = { Text(hint) }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = type, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (allowEmpty || t.isNotBlank()) { onClose(); onText(t.trim()) } }), modifier = Modifier.fillMaxWidth().boxFirst())
            }
        },
        confirmButton = { TextButton(enabled = allowEmpty || t.isNotBlank(), onClick = { onClose(); onText(t.trim()) }) { Text(ok) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Everything about TV: the lists, the guide, the channels' order, and how it plays. */
@Composable
fun TvSettingsScreen(isBox: Boolean, onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf("") }
    BackHandler { if (page.isEmpty()) onBack() else page = "" }
    val up = { page = "" }
    when (page) {
        "channels" -> Page(stringResource(R.string.channels_order), up, scroll = false) { ChannelOrderPage() }
        "groups" -> Page(stringResource(R.string.group_names), up) { GroupNamesPage() }
        "test" -> Page(stringResource(R.string.test_channels), up, scroll = false) { TestPage() }
        "terms" -> Page(stringResource(R.string.terms_title), up, reading = true) { AllTerms() }
        else -> Page(stringResource(R.string.tv_settings), onBack) { TvSettingsRoot(isBox) { page = it } }
    }
}

@Composable
private fun Page(title: String, onBack: () -> Unit, scroll: Boolean = true, reading: Boolean = false, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(title, onBack)
        val at = rememberScrollState()
        if (scroll) Column(Modifier.fillMaxSize().then(if (reading) Modifier.boxScroll(at) else Modifier).verticalScroll(at).padding(bottom = 32.dp)) { content() } else content()
    }
}

@Composable
private fun TvSettingsRoot(isBox: Boolean, open: (String) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val lists by repo.lists.collectAsStateWithLifecycle()
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.channel_lists)) {
        for (l in lists) ListRow(l)
        if (lists.isEmpty()) SettingsNote(stringResource(R.string.tv_empty))
        Column(Modifier.padding(16.dp)) { AddListButtons() }
    }
    if (lists.isNotEmpty()) {
        GuideGroup()
        SettingsGroup(stringResource(R.string.channels_word)) {
            SettingsRow(stringResource(R.string.channels_order), stringResource(R.string.channels_order_desc), R.drawable.sym_drag_handle, chevron = true) { open("channels") }
            if (channels.any { it.group.isNotBlank() }) SettingsRow(stringResource(R.string.group_names), stringResource(R.string.group_names_desc), R.drawable.ic_label, chevron = true) { open("groups") }
            SettingsSwitch(stringResource(R.string.show_backups), stringResource(R.string.show_backups_desc), R.drawable.ic_link, prefs.showBackups) { on -> repo.edit { it.copy(showBackups = on) } }
            SettingsRow(stringResource(R.string.test_channels), stringResource(R.string.test_channels_desc), R.drawable.sym_check, chevron = true) { open("test") }
        }
        SettingsGroup(stringResource(R.string.watching)) {
            SettingsSwitch(stringResource(R.string.start_on_last), stringResource(R.string.start_on_last_desc), R.drawable.ic_replay, prefs.startOnLast) { on -> repo.edit { it.copy(startOnLast = on) } }
            if (isBox) SettingsSwitch(stringResource(R.string.match_refresh), stringResource(R.string.match_refresh_desc), R.drawable.ic_tv, prefs.matchRefresh) { on -> repo.edit { it.copy(matchRefresh = on) } }
            else SettingsSwitch(stringResource(R.string.auto_pip), stringResource(R.string.auto_pip_desc), R.drawable.ic_pip, prefs.autoPip) { on -> repo.edit { it.copy(autoPip = on) } }
        }
    }
    SettingsGroup(stringResource(R.string.help_word)) { SettingsRow(stringResource(R.string.terms_title), stringResource(R.string.terms_desc), R.drawable.ic_info, chevron = true) { open("terms") } }
}

@Composable
private fun ListRow(l: TvList) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }
    var removing by remember { mutableStateOf(false) }
    val n = l.channels.count { it.backupOf == null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(l.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(pluralStringResource(R.plurals.channels_n, n, n) + " · " + stringResource(if (l.url != null) R.string.list_from_link else R.string.list_from_file) + " · " + whenText(l.updatedAt), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = if (it == R.string.list_updated) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (l.url != null) OutlinedButton(enabled = !busy, onClick = {
                busy = true; note = null
                scope.launch { note = try { c.tvChannels.update(l.id); R.string.list_updated } catch (e: CancellationException) { throw e } catch (e: Exception) { problemText(e) }; busy = false }
            }) { Text(stringResource(R.string.update_from_link)) }
            TextButton(onClick = { removing = true }) { Text(stringResource(R.string.remove)) }
        }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false }, text = { Text(stringResource(R.string.remove_list_confirm, l.name)) },
        confirmButton = { TextButton(onClick = { removing = false; c.appScope.launch { c.tvChannels.remove(l.id) } }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun whenText(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).let { dayName(it.toLocalDate()) + " " + clockTime(ms) }

@Composable
private fun GuideGroup() {
    val c = LocalContext.current.container
    val version by c.tvGuide.version.collectAsStateWithLifecycle()
    val updating by c.tvGuide.updating.collectAsStateWithLifecycle()
    val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle()
    val guides by produceState<List<GuideStatus>?>(null, version, updating) { value = withContext(Dispatchers.IO) { runCatching { c.tvGuide.status() }.getOrDefault(emptyList()) } }
    var shifting by remember { mutableStateOf<GuideStatus?>(null) }
    val with by produceState(0, version, channels) { val now = System.currentTimeMillis(); val on = runCatching { c.tvGuide.programs(now, now + 24 * 3600_000L).keys }.getOrDefault(emptySet()); value = channels.count { it.id in on } }
    SettingsGroup(stringResource(R.string.tv_guide)) {
        if (guides?.isEmpty() == true) SettingsNote(stringResource(R.string.no_guides))
        else {
            SettingsNote(stringResource(R.string.guide_coverage_fmt, with, channels.size))
            guides?.forEach { g ->
                val shift = prefs.guideShift[g.key] ?: 0
                val state = when {
                    g.programs == 0 && g.problem == null -> stringResource(R.string.guide_waiting)
                    g.programs == 0 -> stringResource(R.string.guide_failed)
                    else -> stringResource(R.string.guide_ok_fmt, g.channels, whenText(g.until)) + (if (g.problem != null) " " + stringResource(R.string.guide_kept) else "")
                } + if (shift != 0) " " + stringResource(R.string.guide_shifted_fmt, ltr("%+d".format(shift))) else ""
                SettingsRow(ltr(g.host), state, R.drawable.ic_guide) { shifting = g }
            }
            SettingsNote(stringResource(R.string.guide_shift_hint))
        }
        if (updating) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        SettingsButtons { OutlinedButton(enabled = !updating && guides?.isNotEmpty() == true, onClick = { c.tvGuide.refreshNow() }) { Text(stringResource(if (updating) R.string.updating else R.string.update_now)) } }
        SettingsSwitch(stringResource(R.string.guide_mobile), stringResource(R.string.guide_mobile_desc), R.drawable.ic_wifi, prefs.guideOnMobile) { on -> c.tvChannels.edit { it.copy(guideOnMobile = on) } }
    }
    shifting?.let { g ->
        ChoiceDialog(stringResource(R.string.guide_shift), (-12..12).sortedBy { kotlin.math.abs(it) * 2 + if (it < 0) 1 else 0 }.map { ChoiceOption(it, if (it == 0) stringResource(R.string.no_shift) else stringResource(R.string.hours_fmt, ltr("%+d".format(it)))) }, prefs.guideShift[g.key] ?: 0, { shifting = null }) { c.tvGuide.setShift(g.key, it) }
    }
}

/** The channels in order, each with arrows and a switch to hide it. */
@Composable
private fun ChannelOrderPage() {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    val shown = remember(all, prefs) { com.israeliradio.app.tv.TvRepository.visible(all, prefs.copy(hidden = emptySet())) }
    var options by remember { mutableStateOf<TvChannel?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            SettingsNote(stringResource(R.string.channels_order_hint))
            if (prefs.hidden.isNotEmpty()) SettingsButtons { TextButton(onClick = { repo.showAllHidden() }) { Text(stringResource(R.string.show_all_hidden)) } }
        }
        itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(listOfNotNull(c.number?.toString(), c.displayName(isHebrew())).joinToString("  "), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { repo.move(c.id, -1, false, wholeList = true) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.move_up_list)) }
                IconButton(onClick = { repo.move(c.id, 1, false, wholeList = true) }, enabled = i < shown.lastIndex) { Icon(painterResource(R.drawable.ic_arrow_down), stringResource(R.string.move_down_list)) }
                IconButton(onClick = { options = c }) { Icon(painterResource(R.drawable.ic_guide), stringResource(R.string.choose_schedule)) }
                Switch(checked = c.id !in prefs.hidden, onCheckedChange = { repo.setHidden(c.id, !it) })
            }
        }
    }
    options?.let { GuidePicker(it) { options = null } }
}

@Composable
private fun GroupNamesPage() {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<String?>(null) }
    SettingsGroup(null) {
        for (g in all.filter { it.backupOf == null }.map { it.group }.filter { it.isNotBlank() }.distinct()) SettingsRow(prefs.groupNames[g] ?: g, g.takeIf { it in prefs.groupNames }, R.drawable.sym_edit) { editing = g }
    }
    editing?.let { g -> TextDialog(stringResource(R.string.rename), prefs.groupNames[g] ?: g, g, KeyboardType.Text, stringResource(R.string.ok_word), { editing = null }) { repo.renameGroup(g, it) } }
}

/** Tries every link and lists the ones that don't answer. */
@Composable
private fun TestPage() {
    val c = LocalContext.current.container
    val all by c.tvChannels.all.collectAsStateWithLifecycle()
    val channels = remember(all) { all.filter { it.backupOf == null } }
    val total = channels.sumOf { it.sources.size }
    val results = remember { mutableStateListOf<LinkResult>() }
    var run by remember { mutableStateOf(1) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(run) { results.clear(); done = false; c.tvTest.run(channels) { r -> results += r }; done = true }
    val bad = results.filter { !it.ok }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            if (!done) { SettingsNote(stringResource(R.string.testing_fmt, results.size, total)); LinearProgressIndicator({ if (total == 0) 0f else results.size / total.toFloat() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
            else SettingsNote(if (bad.isEmpty()) stringResource(R.string.test_all_ok_fmt, total) else stringResource(R.string.test_bad_fmt, bad.size, total))
        }
        itemsIndexed(bad) { _, r ->
            SettingsRow(listOfNotNull(r.channel.number?.toString(), r.channel.displayName(isHebrew())).joinToString("  "), if (r.source == 0) stringResource(R.string.source_main) else stringResource(R.string.source_backup_fmt, r.source) + if (r.channel.sources[r.source].name == M3uReader.SUBTITLED) " · " + stringResource(R.string.with_subtitles) else "", R.drawable.ic_close) {}
        }
        if (done) item { SettingsButtons { OutlinedButton(onClick = { run++ }) { Text(stringResource(R.string.test_again)) } } }
    }
}
