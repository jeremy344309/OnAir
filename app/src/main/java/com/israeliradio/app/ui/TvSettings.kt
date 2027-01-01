package com.israeliradio.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.israeliradio.app.Here
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.GuideStatus
import com.israeliradio.app.tv.LinkResult
import com.israeliradio.app.tv.ListPreview
import com.israeliradio.app.tv.ListProblem
import com.israeliradio.app.tv.ListResult
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What came of adding or updating a list, in words. */
internal fun problemText(e: Throwable): Int = when ((e as? ListProblem)?.kind) {
    ListProblem.Kind.NOT_A_LIST -> R.string.list_not_a_list; ListProblem.Kind.ONE_STREAM -> R.string.list_one_stream; ListProblem.Kind.NO_CHANNELS -> R.string.list_no_channels; ListProblem.Kind.REFUSED -> R.string.list_refused
    ListProblem.Kind.TOO_BIG -> R.string.list_too_big; ListProblem.Kind.NOT_SHARED -> R.string.list_not_shared; else -> R.string.list_not_reached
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
    val looked by c.tvChannels.looked.collectAsStateWithLifecycle()
    // Read first, shown, and saved only when you say how.
    fun add(work: suspend () -> ListPreview) {
        busy = true; done = null; problem = null
        scope.launch { try { c.tvChannels.looked.value = "add" to work() } catch (e: CancellationException) { throw e } catch (e: com.israeliradio.app.tv.LockedList) { c.tvChannels.asking.value = "add" to e } catch (e: Exception) { problem = problemText(e) } finally { busy = false } }
    }
    var asked by remember { mutableStateOf(0L) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add { c.tvChannels.previewFile(uri) }
        // Back at once: a TV box without a file picker only says so and returns.
        else if (android.os.SystemClock.elapsedRealtime() - asked < 900) { problem = R.string.no_file_picker; link = true }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val own = com.israeliradio.app.tv.OwnList.LINK; val lists by c.tvChannels.lists.collectAsStateWithLifecycle()
            if (own.isNotEmpty() && lists.none { it.url == own }) Button(enabled = !busy, onClick = { add { c.tvChannels.previewLink(own) } }) { Text(stringResource(R.string.own_list)) }
            Button(enabled = !busy, onClick = { link = true }) { Text(stringResource(R.string.from_link)) }
            FilledTonalButton(enabled = !busy, onClick = {
                // Some TV boxes have no file picker: the link is offered instead.
                asked = android.os.SystemClock.elapsedRealtime()
                try { pick.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { problem = R.string.no_file_picker; link = true }
            }) { Text(stringResource(R.string.from_file)) }
        }
        Text(stringResource(R.string.from_link_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        if (busy) LinearProgressIndicator(Modifier.padding(top = 12.dp).fillMaxWidth(.6f))
        done?.let { r ->
            Text(
                (if (r.updated) stringResource(R.string.list_updated) + ": " + pluralStringResource(R.plurals.channels_n, r.channels, r.channels) + "." else pluralStringResource(R.plurals.channels_added, r.channels, r.channels)) + (if (r.backups > 0) " " + stringResource(R.string.list_backups_fmt, r.backups) else "") + (if (r.guides > 0) " " + stringResource(R.string.list_guides_note) else ""),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp),
            )
        }
        problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
    }
    looked?.takeIf { it.first == "add" }?.second?.let { p -> PreviewDialog(p, onClose = { c.tvChannels.looked.value = null }) { q, update -> c.tvChannels.looked.value = null; busy = true; c.appScope.launch { val r = runCatching { c.tvChannels.apply(q, update) }; withContext(Dispatchers.Main) { r.onSuccess { done = it }.onFailure { problem = R.string.list_not_saved }; busy = false } } } }
    PasswordDialog("add")
    if (link) TextDialog(stringResource(R.string.from_link), "", stringResource(R.string.link_hint), KeyboardType.Uri, stringResource(R.string.read_list), { link = false }, note = stringResource(R.string.link_from_where) + " " + stringResource(R.string.list_read_note)) { t -> add { c.tvChannels.previewLink(t) } }
}

/** Asks for the password of a locked list that was wanted under [tag]; what is in it is then shown as with any list. */
@Composable
fun PasswordDialog(tag: String) {
    val repo = LocalContext.current.container.tvChannels; val asking by repo.asking.collectAsStateWithLifecycle()
    val l = asking?.takeIf { it.first == tag }?.second ?: return
    var t by remember(l.of, l.url) { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var wrong by remember(l) { mutableStateOf(if (l.wrong) R.string.lock_changed else null) }; val scope = rememberCoroutineScope()
    fun open() { if (t.isBlank() || busy) return; busy = true; wrong = null
        scope.launch { try { val p = repo.unlock(l, t); repo.asking.value = null; repo.looked.value = tag to p } catch (e: CancellationException) { throw e } catch (_: com.israeliradio.app.tv.LockedList) { wrong = R.string.lock_wrong } catch (e: Exception) { wrong = problemText(e) } finally { busy = false } } }
    AlertDialog(
        onDismissRequest = { repo.asking.value = null }, title = { Text(stringResource(R.string.lock_ask_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(stringResource(R.string.lock_ask)); PasswordField(t, { t = it }, ::open, !busy); if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()); wrong?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } } },
        confirmButton = { TextButton(enabled = t.isNotBlank() && !busy, onClick = ::open) { Text(stringResource(R.string.lock_open)) } },
        dismissButton = { TextButton(onClick = { repo.asking.value = null }) { Text(stringResource(R.string.cancel)) } },
    )
}
/** What you type stays readable: it is long, and typed once. */
@Composable
private fun PasswordField(t: String, onText: (String) -> Unit, onDone: () -> Unit, enabled: Boolean = true) = OutlinedTextField(t, onText, singleLine = true, enabled = enabled, label = { Text(stringResource(R.string.lock_password)) },
    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }), modifier = Modifier.fillMaxWidth().boxFirst())

/** Makes a locked copy of a list file, to be put online: pick the file, choose the password, save. */
@Composable
private fun LockListRow() {
    val c = LocalContext.current.container; val ctx = LocalContext.current; val repo = c.tvChannels; val lists by repo.lists.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<Triple<String, String, Int>?>(null) }; var its by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf<Int?>(null) }; var saved by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    // (With several locked lists: the password of the one this file is a newer copy of.)
    val known = its ?: remember(lists) { lists.firstNotNullOfOrNull { it.lock } }; var same by remember(known) { mutableStateOf(known != null) }; var t by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val l = repo.toSave; repo.toSave = null; if (uri == null) return@rememberLauncherForActivityResult; if (l == null) { note = R.string.lock_not_saved; return@rememberLauncherForActivityResult }
        scope.launch { val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(l.toByteArray()) } }.isSuccess }; if (ok) { file = null; t = ""; saved = true; note = null } else note = R.string.lock_not_saved }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch {
        note = null; try { val (text, name) = repo.readFile(uri); if (com.israeliradio.app.tv.ListLock.isLocked(text)) { note = R.string.lock_already; return@launch }; val p = repo.preview(text, name, null); its = lists.filter { it.lock != null }.maxByOrNull { l -> com.israeliradio.app.tv.ChannelLists.overlap(l.channels, p.channels) }?.lock; file = Triple(text, name, p.main) } catch (e: CancellationException) { throw e } catch (e: Exception) { note = problemText(e) } } }
    SettingsRow(stringResource(R.string.lock_list), stringResource(note ?: R.string.lock_list_desc), R.drawable.ic_lock) { note = null; pick.tryLaunch(ctx, arrayOf("*/*")) }
    file?.let { (text, name, n) ->
        val ready = same && known != null || t.trim().length >= com.israeliradio.app.tv.ListLock.SHORTEST
        fun go() { if (!ready || busy) return; busy = true
            scope.launch { repo.toSave = withContext(Dispatchers.Default) { com.israeliradio.app.tv.ListLock.lock(text, if (same && known != null) known else com.israeliradio.app.tv.ListLock.keyOf(t)) }; busy = false; save.tryLaunch(ctx, "$name locked.m3u") } }
        AlertDialog(
            onDismissRequest = { file = null }, title = { Text(stringResource(R.string.lock_list)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(own(name) + ", " + pluralStringResource(R.plurals.channels_n, n, n), style = MaterialTheme.typography.titleMedium)
                if (known != null) Column(Modifier.selectableGroup()) { PickRow(stringResource(R.string.lock_same), same, stringResource(R.string.lock_same_desc), stringResource(R.string.lock_same_best)) { same = true }; PickRow(stringResource(R.string.lock_new), !same, stringResource(R.string.lock_new_desc)) { same = false } }
                if (!same || known == null) { Text(stringResource(R.string.lock_choose)); PasswordField(t, { t = it }, ::go, !busy); TextButton(onClick = { t = com.israeliradio.app.tv.ListLock.suggest() }) { Text(stringResource(R.string.lock_suggest)) }; Text(stringResource(R.string.lock_keep), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()); note?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(enabled = ready && !busy, onClick = ::go) { Text(stringResource(R.string.lock_save)) } },
            dismissButton = { TextButton(onClick = { file = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (saved) AlertDialog(onDismissRequest = { saved = false }, title = { Text(stringResource(R.string.lock_done_title)) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (x in listOf(R.string.lock_done_1, R.string.lock_done_2, R.string.lock_done_3)) Text(stringResource(x)) } }, confirmButton = { TextButton(onClick = { saved = false }) { Text(stringResource(R.string.got_it)) } })
}

/** What a list holds and what it would change, before anything is saved. */
@Composable
fun PreviewDialog(p: ListPreview, onClose: () -> Unit, onApply: (ListPreview, update: Boolean) -> Unit) {
    val he = isHebrew(); val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val same = p.replaces.isNotEmpty(); val sure = same && com.israeliradio.app.tv.ChannelLists.sure(p.replaces, p.url)
    var update by remember(p) { mutableStateOf(sure) }
    var name by rememberSaveable { mutableStateOf(p.name) }
    @Composable fun names(l: List<TvChannel>) = l.take(4).joinToString(", ") { own(it.displayName(he)) } + if (l.size > 4) "…" else ""
    AlertDialog(
        onDismissRequest = onClose, title = { Text(stringResource(if (p.oneStream) R.string.one_channel_title else R.string.list_found_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p.oneStream) { Text(stringResource(R.string.one_channel_text)); OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.channel_name)) }, modifier = Modifier.fillMaxWidth()); return@Column }
                Text(pluralStringResource(R.plurals.channels_n, p.main, p.main) + (if (p.backups > 0) ", " + pluralStringResource(R.plurals.backups_n, p.backups, p.backups) else "") + (if (p.guides.isNotEmpty()) ", " + pluralStringResource(R.plurals.guides_n, p.guides.size, p.guides.size) else ""), style = MaterialTheme.typography.titleMedium)
                if (p.repeated > 0) Text(pluralStringResource(R.plurals.preview_repeated, p.repeated, p.repeated), style = MaterialTheme.typography.bodyMedium)
                if (p.skipped > 0) Text(pluralStringResource(R.plurals.lines_skipped, p.skipped, p.skipped) + (if (p.badLines.isNotEmpty()) " " + stringResource(R.string.lines_which_fmt, p.badLines.take(8).joinToString(", ") + if (p.badLines.size > 8) "…" else "") else ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (same) {
                    val d = p.change!!; val lists = p.replaces.joinToString(", ") { own(it.name) }
                    val old = p.replaces.sumOf { l -> l.channels.count { it.backupOf == null } }
                    // Your favorites are named first among what would go away.
                    val favs = d.gone.filter { it.id in prefs.favorites }; val gone = favs + (d.gone - favs.toSet())
                    @Composable fun line(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 48.dp, end = 8.dp))
                    @Composable fun replace(m: Modifier) { Box(m) { PickRow(stringResource(R.string.list_update_choice), update, stringResource(R.string.list_update_desc, lists), if (sure) stringResource(R.string.list_best_replace) else null) { update = true } }
                        if (update) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            line(pluralStringResource(R.plurals.list_kept, d.kept, d.kept))
                            if (d.added.isNotEmpty()) line(pluralStringResource(R.plurals.list_new, d.added.size, d.added.size) + " " + names(d.added))
                            if (gone.isNotEmpty()) line(pluralStringResource(R.plurals.list_gone, gone.size, gone.size) + " " + names(gone))
                            if (favs.isNotEmpty()) Text(pluralStringResource(R.plurals.list_fav_gone_n, favs.size, favs.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 48.dp))
                            if (gone.size > 5 && gone.size * 10 > old) Text(stringResource(R.string.list_many_gone), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 48.dp, end = 8.dp))
                        } }
                    @Composable fun both(m: Modifier) { Box(m) { PickRow(stringResource(R.string.list_add_choice), !update, stringResource(R.string.list_add_desc), if (!sure) stringResource(R.string.list_best_both) else null) { update = false } }
                        if (!update) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            line(pluralStringResource(R.plurals.list_both_n, old, old))
                            if (d.added.isNotEmpty()) line(pluralStringResource(R.plurals.list_new, d.added.size, d.added.size) + " " + names(d.added))
                        } }
                    // The recommended one stands first.
                    Column(Modifier.selectableGroup().padding(top = 6.dp)) { if (sure) { replace(Modifier.boxFirst()); both(Modifier) } else { both(Modifier.boxFirst()); replace(Modifier) } }
                    Text(stringResource(R.string.list_undo_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(repo.named(p, name), same && update) }, modifier = if (same) Modifier else Modifier.boxFirst()) { Text(stringResource(if (p.oneStream) R.string.add_channel else if (same && update) R.string.list_replace_btn else if (same) R.string.list_keep_both_btn else R.string.list_add_btn)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** One line of text, asked for in a dialog. */
@Composable
internal fun TextDialog(title: String, start: String, hint: String, type: KeyboardType, ok: String, onClose: () -> Unit, note: String? = null, allowEmpty: Boolean = false, onText: (String) -> Unit) {
    var t by rememberSaveable { mutableStateOf(start) }; val fine = (allowEmpty || t.isNotBlank()) && (type != KeyboardType.Number || t.isBlank() || t.trim().toIntOrNull() != null)
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = {
            Column {
                note?.let { Text(it, modifier = Modifier.padding(bottom = 8.dp)) }
                OutlinedTextField(t, { t = it }, singleLine = true, placeholder = { Text(hint) }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = type, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (fine) { onClose(); onText(t.trim()) } }), modifier = Modifier.fillMaxWidth().boxFirst())
            }
        },
        confirmButton = { TextButton(enabled = fine, onClick = { onClose(); onText(t.trim()) }) { Text(ok) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Everything about TV: five pages, each named for what is on it. [start]: the page it opens with (the settings' search), "" the first one. */
@Composable
fun TvSettingsScreen(isBox: Boolean, start: String = "", onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(start) }; var came by rememberSaveable { mutableStateOf("") }
    val up = { if (page == start) onBack() else page = when { page == "names" -> "order"; page == "doubles" || page.startsWith("test:") -> "lists"; else -> "" } }
    BackHandler { up() }
    if (page.startsWith("test:")) Page(stringResource(R.string.check_channels), up, scroll = false) { TestPage(page.substringAfter(':')) }
    else when (page) {
        "lists" -> Page(stringResource(R.string.channel_lists), up) { ListsPage({ page = "doubles" }) { page = "test:$it" } }
        "doubles" -> Page(stringResource(R.string.doubles_title), up, scroll = false) { DoublesPage() }
        "order" -> Page(stringResource(R.string.arrange_channels), up, scroll = false) { ChannelOrderPage { page = "names" } }
        "names" -> Page(stringResource(R.string.group_names), up) { GroupNamesPage() }
        "guide" -> Page(stringResource(R.string.tv_guide), up) { GuideGroup() }
        "watching" -> Page(stringResource(R.string.watching), up) { WatchingPage(isBox) }
        "test" -> Page(stringResource(R.string.check_channels), up, scroll = false) { TestPage() }
        else -> Page(stringResource(R.string.tv_settings), up) { TvSettingsRoot(came) { page = it; came = it } }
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
private fun TvSettingsRoot(came: String, open: (String) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val lists by repo.lists.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle()
    val version by c.tvGuide.version.collectAsStateWithLifecycle(); val run by c.tvTest.state.collectAsStateWithLifecycle()
    val guides by produceState<List<GuideStatus>>(emptyList(), version) { value = withContext(Dispatchers.IO) { runCatching { c.tvGuide.status() }.getOrDefault(emptyList()) } }
    // (Each channel counts once, however many lists it is in.)
    val all by repo.all.collectAsStateWithLifecycle()
    val n = remember(all) { all.count { it.backupOf == null } }; val hidden = remember(all, prefs.hidden) { all.count { it.id in prefs.hidden } }
    val tab by c.user.tvTab.collectAsStateWithLifecycle()
    if (!tab && !LocalBox.current) SettingsGroup(null) { SettingsNote(stringResource(R.string.tv_tab_off)); SettingsButtons { OutlinedButton(onClick = { c.appScope.launch { c.user.setSwitch("tab_tv", true) } }) { Text(stringResource(R.string.show_tv_tab)) } } }
    SettingsGroup(null) {
        Box(Modifier.boxFirst(came == "lists" || came.isEmpty())) { SettingsRow(stringResource(R.string.channel_lists), if (lists.isEmpty()) stringResource(R.string.no_lists_yet) else pluralStringResource(R.plurals.lists_n, lists.size, lists.size) + ", " + pluralStringResource(R.plurals.channels_n, n, n) + ". " + stringResource(R.string.channel_lists_desc), R.drawable.ic_list, chevron = true) { open("lists") } }
        if (lists.isNotEmpty()) {
            Box(Modifier.boxFirst(came == "order")) { SettingsRow(stringResource(R.string.arrange_channels), stringResource(R.string.arrange_channels_desc) + if (hidden > 0) " " + pluralStringResource(R.plurals.hidden_n, hidden, hidden) else "", R.drawable.ic_swap_vert, chevron = true) { open("order") } }
            val at = guides.filter { it.programs > 0 }.maxOfOrNull { it.updatedAt }
            Box(Modifier.boxFirst(came == "guide")) { SettingsRow(stringResource(R.string.tv_guide), if (guides.isEmpty()) stringResource(R.string.no_guides_short) else pluralStringResource(R.plurals.guides_n, guides.size, guides.size) + (if (at != null) ", " + stringResource(R.string.updated_fmt, whenText(at)) else ""), R.drawable.ic_guide, chevron = true) { open("guide") } }
            Box(Modifier.boxFirst(came == "watching")) { SettingsRow(stringResource(R.string.watching), stringResource(if (LocalBox.current) R.string.watching_desc_box else R.string.watching_desc), R.drawable.ic_tv, chevron = true) { open("watching") } }
            Box(Modifier.boxFirst(came == "test")) { SettingsRow(stringResource(R.string.check_channels), when {
                run.running -> stringResource(R.string.testing_fmt, run.done, run.total)
                prefs.checkedAt > 0 -> stringResource(R.string.checked_fmt, (prefs.checkedCount - prefs.silent.size).coerceAtLeast(0), prefs.checkedCount, whenText(prefs.checkedAt))
                else -> stringResource(R.string.test_channels_desc)
            }, R.drawable.sym_check, chevron = true) { open("test") } }
        }
    }
    if (lists.isEmpty()) Column(Modifier.padding(16.dp)) { AddListButtons() }
}

@Composable
private fun ListsPage(onDoubles: () -> Unit, onCheck: (String) -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val lists by repo.lists.collectAsStateWithLifecycle(); val undo by repo.undoable.collectAsStateWithLifecycle()
    DoublesCard(onDoubles)
    SettingsGroup(stringResource(R.string.your_lists)) {
        for (l in lists) ListRow(l) { onCheck(l.id) }
        if (lists.isEmpty()) SettingsNote(stringResource(R.string.tv_empty))
        undo?.let { SettingsRow(stringResource(R.string.undo_lists), stringResource(R.string.undo_lists_fmt, whenText(it)), R.drawable.ic_replay) { c.appScope.launch { c.orSay { repo.undo() } } } }
    }
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    SettingsGroup(stringResource(R.string.add_list)) { Column(Modifier.padding(16.dp)) { AddListButtons() } }
    val online = lists.any { it.url != null }
    if (online || !LocalBox.current) SettingsGroup(stringResource(R.string.lists_online)) {
        if (online) SettingsSwitch(stringResource(R.string.lists_themselves), stringResource(R.string.lists_themselves_desc), R.drawable.ic_replay, prefs.listsByThemselves, best = true) { on -> repo.edit { it.copy(listsByThemselves = on, listsLookedAt = 0) } }
        if (!LocalBox.current) LockListRow()
    }
    // The same channel several times: always there, also when no list repeats another.
    val joined by repo.joined.collectAsStateWithLifecycle(); val n = remember(joined) { joined.doubles.size }
    if (lists.isNotEmpty()) SettingsGroup(stringResource(R.string.doubles_title)) { SettingsRow(stringResource(R.string.see_them), if (n == 0) stringResource(R.string.doubles_none) else pluralStringResource(R.plurals.repeated_n, n, n), R.drawable.ic_link, chevron = true) { onDoubles() } }
}

/** Channels that are in more than one list: that they are shown once, and what can be done about the lists. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoublesCard(onSee: () -> Unit) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val joined by repo.joined.collectAsStateWithLifecycle()
    val n = remember(joined) { com.israeliradio.app.tv.Joined.doublesIn(joined).size }
    if (n == 0) return
    val older = remember(joined) { com.israeliradio.app.tv.Joined.olderLists(joined) }
    var asking by remember { mutableStateOf(false) }
    SettingsGroup(null) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(pluralStringResource(R.plurals.doubles_n, n, n), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.doubles_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.doubles_best), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (older.isNotEmpty()) OutlinedButton(onClick = { asking = true }) { Text(stringResource(R.string.remove_older_lists)) }
                OutlinedButton(onClick = onSee) { Text(stringResource(R.string.see_them)) }
            }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false }, title = { Text(stringResource(R.string.remove_older_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.remove_older_text))
                for (l in older) l.channels.count { it.backupOf == null }.let { k -> Text("• " + own(l.name) + ", " + pluralStringResource(R.plurals.channels_n, k, k) + ", " + whenText(l.updatedAt), style = MaterialTheme.typography.bodyMedium) }
                Text(stringResource(R.string.list_undo_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { asking = false; c.appScope.launch { c.orSay { repo.remove(older.map { it.id }.toSet(), keepGuides = true) } } }) { Text(stringResource(R.string.remove_older_btn), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The channels that are there several times: in several lists, or several times in one. Each with where it is and how many links that makes. */
@Composable
private fun DoublesPage() {
    val repo = LocalContext.current.container.tvChannels; val prefs by repo.prefs.collectAsStateWithLifecycle()
    val joined by repo.joined.collectAsStateWithLifecycle(); val all by repo.all.collectAsStateWithLifecycle()
    val rows = remember(joined, all) {
        val where = HashMap<String, String>(); for (l in joined.of) for (x in l.channels) where[x.id] = l.name
        val by = all.associateBy { it.id }; val lists = com.israeliradio.app.tv.Joined.doublesIn(joined)
        (lists + com.israeliradio.app.tv.Joined.repeatedIn(joined).filter { it !in lists.toSet() }).mapNotNull { id -> by[id]?.let { ch -> ch to joined.copies(id).mapNotNull { where[it] }.groupingBy { it }.eachCount().toList() } }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            SettingsNote(stringResource(R.string.doubles_how))
            SettingsGroup(null) { Box(Modifier.boxFirst()) { SettingsSwitch(stringResource(R.string.show_backups), stringResource(R.string.show_backups_desc), R.drawable.ic_link, prefs.showBackups, best = false) { on -> repo.edit { it.copy(showBackups = on) } } } }
            if (rows.isEmpty()) SettingsNote(stringResource(R.string.doubles_none))
        }
        itemsIndexed(rows, key = { _, r -> r.first.id }) { _, (ch, inLists) ->
            Row(Modifier.fillMaxWidth().then(if (LocalBox.current) Modifier.clickable { } else Modifier).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(ch, 40.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(listOfNotNull(ch.number?.toString(), ch.displayName(isHebrew())).joinToString("  "), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(inLists.joinToString(", ") { (l, k) -> own(l) + if (k > 1) " ×$k" else "" } + " · " + pluralStringResource(R.plurals.links_n, ch.sources.size, ch.sources.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun WatchingPage(isBox: Boolean) {
    val c = LocalContext.current.container; val repo = c.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    SettingsGroup(null) {
        SettingsSwitch(stringResource(R.string.live_thumbnails), stringResource(if (isBox) R.string.live_thumbnails_desc_box else R.string.live_thumbnails_desc), R.drawable.sym_photo_library, prefs.thumbnails, best = true) { on -> repo.edit { it.copy(thumbnails = on) }; if (!on) c.tvThumbs.clear() }
        SettingsNote(stringResource(R.string.live_thumbnails_note))
        SettingsSwitch(stringResource(R.string.start_on_last), stringResource(R.string.start_on_last_desc), R.drawable.ic_replay, prefs.startOnLast, best = if (isBox) null else false, tip = R.string.tip_start_last) { on -> repo.edit { it.copy(startOnLast = on) } }
        if (isBox) SettingsSwitch(stringResource(R.string.match_refresh), stringResource(R.string.match_refresh_desc), R.drawable.ic_tv, prefs.matchRefresh, best = false, tip = R.string.tip_refresh) { on -> repo.edit { it.copy(matchRefresh = on) } }
        else {
            if (!Here.COMPUTER) SettingsSwitch(stringResource(R.string.screen_off_sound), stringResource(R.string.screen_off_sound_desc), R.drawable.sym_headphones, prefs.screenOffSound, best = true) { on -> repo.edit { it.copy(screenOffSound = on) } }
            if (!Here.COMPUTER) SettingsSwitch(stringResource(R.string.auto_pip), stringResource(R.string.auto_pip_desc), R.drawable.ic_pip, prefs.autoPip, best = true, tip = R.string.tip_pip) { on -> repo.edit { it.copy(autoPip = on) } }
        }
    }
    WebPagesGroup()
}

/** Only where channels are web pages: what those pages stored here can be forgotten. */
@Composable
private fun WebPagesGroup() {
    val c = LocalContext.current.container; val ctx = LocalContext.current; val all by c.tvChannels.all.collectAsStateWithLifecycle()
    val any = remember(all) { all.any { ch -> ch.sources.any { it.web != null } } }; var ask by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<Int?>(null) }; val scope = rememberCoroutineScope()
    if (!any) return
    SettingsGroup(stringResource(R.string.web_pages)) { SettingsRow(stringResource(R.string.web_clear), stringResource(note ?: R.string.web_clear_desc), R.drawable.ic_delete) { ask = true } }
    if (ask) AskFirst(stringResource(R.string.web_clear_ask), stringResource(R.string.web_clear_btn), { ask = false }) { c.tv.stop(); scope.launch { note = if (com.israeliradio.app.web.clearWebData(ctx)) R.string.web_cleared else R.string.web_not_cleared } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListRow(l: TvList, onCheck: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }
    var removing by remember { mutableStateOf(false) }
    val looked by c.tvChannels.looked.collectAsStateWithLifecycle()
    val n = l.channels.count { it.backupOf == null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(l.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(pluralStringResource(R.plurals.channels_n, n, n) + " · " + stringResource(if (l.url != null) R.string.list_from_link else R.string.list_from_file) + (if (l.lock != null) ", " + stringResource(R.string.list_locked) else "") + " · " + whenText(l.updatedAt), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = if (it == R.string.list_updated || it == R.string.list_added) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        val newLock by c.tvChannels.newLock.collectAsStateWithLifecycle()
        newLock?.takeIf { it.of == l.id }?.let { n -> Text(stringResource(R.string.lock_changed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error); TextButton(onClick = { c.tvChannels.asking.value = l.id to n }) { Text(stringResource(R.string.lock_type)) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // (A single broadcast has nothing to update.)
            if (l.url != null && l.channels.singleOrNull()?.sources?.firstOrNull()?.url != l.url) OutlinedButton(enabled = !busy, onClick = {
                busy = true; note = null
                scope.launch { note = try { c.tvChannels.previewUpdate(l.id)?.let { c.tvChannels.looked.value = l.id to it }; null } catch (e: CancellationException) { throw e } catch (e: com.israeliradio.app.tv.LockedList) { c.tvChannels.asking.value = l.id to e; null } catch (e: Exception) { problemText(e) }; busy = false }
            }) { Text(stringResource(R.string.update_from_link)) }
            TextButton(onClick = onCheck) { Text(stringResource(R.string.check_list)) }
            TextButton(onClick = { removing = true }) { Text(stringResource(R.string.remove_list)) }
        }
    }
    PasswordDialog(l.id)
    looked?.takeIf { it.first == l.id }?.second?.let { p -> PreviewDialog(p, onClose = { c.tvChannels.looked.value = null }) { q, update -> c.tvChannels.looked.value = null; c.appScope.launch { val r = runCatching { c.tvChannels.apply(q, update) }; withContext(Dispatchers.Main) { note = if (!r.isSuccess) R.string.list_not_saved else if (update) R.string.list_updated else R.string.list_added } } } }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false }, text = { Text(stringResource(R.string.remove_list_confirm, l.name)) },
        confirmButton = { TextButton(onClick = { removing = false; c.appScope.launch { c.orSay { c.tvChannels.remove(l.id) } } }) { Text(stringResource(R.string.remove_list), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun whenText(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).let { dayName(it.toLocalDate()) + " " + clockTime(ms) }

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
    GuideWaits(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    SettingsGroup(null) {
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
        // (A TV box hangs on the home network.)
        if (!LocalBox.current) SettingsSwitch(stringResource(R.string.guide_mobile), stringResource(R.string.guide_mobile_desc), R.drawable.ic_wifi, prefs.guideOnMobile, best = false, tip = R.string.tip_guide_mobile) { on -> c.tvChannels.edit { it.copy(guideOnMobile = on) }; if (on) c.tvGuide.refreshNow(force = false, byHand = false) }
    }
    shifting?.let { g ->
        ChoiceDialog(stringResource(R.string.guide_shift), (-12..12).sortedBy { kotlin.math.abs(it) * 2 + if (it < 0) 1 else 0 }.map { ChoiceOption(it, if (it == 0) stringResource(R.string.no_shift) else kotlin.math.abs(it).let { h -> pluralStringResource(if (it > 0) R.plurals.shift_later else R.plurals.shift_earlier, h, h) }, best = if (it == 0) stringResource(R.string.shift_best) else null) }, prefs.guideShift[g.key] ?: 0, { shifting = null }, stringResource(R.string.shift_note)) { c.tvGuide.setShift(g.key, it) }
    }
}

/** The channels in order, each with a switch to hide it (and arrows, when the order is your own); a tap opens everything else. */
@Composable
private fun ChannelOrderPage(onNames: () -> Unit) {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle(); val by by repo.order.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    // (Put in order away from the screen's own work: a list can hold thousands. Until it is done the old one stays.)
    val shown by produceState(emptyList<TvChannel>(), all, prefs.order, prefs.sorting, prefs.showBackups, by) { value = withContext(Dispatchers.Default) { com.israeliradio.app.tv.TvRepository.visible(all, emptySet(), prefs.order, prefs.showBackups, prefs.sorting, by) } }
    val list by produceState(emptyList<TvChannel>(), shown, q) { value = if (q.isBlank()) shown else withContext(Dispatchers.Default) { com.israeliradio.app.tv.TvBrowse.search(shown, q) } }
    val places = remember(shown) { shown.withIndex().associate { it.value.id to it.index } }
    var options by remember { mutableStateOf<TvChannel?>(null) }; var asking by remember { mutableStateOf(false) }
    val own = prefs.sorting == com.israeliradio.app.tv.TvSort.OWN; val restarted = stringResource(R.string.sort_restarted)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            SettingsGroup(stringResource(R.string.sort_title)) {
                Column(Modifier.selectableGroup()) {
                    Box(Modifier.boxFirst()) { PickRow(stringResource(R.string.sort_number), prefs.sorting == com.israeliradio.app.tv.TvSort.NUMBER, stringResource(R.string.sort_number_desc), stringResource(R.string.sort_number_best)) { repo.sortBy(com.israeliradio.app.tv.TvSort.NUMBER) } }
                    PickRow(stringResource(R.string.sort_name), prefs.sorting == com.israeliradio.app.tv.TvSort.NAME, stringResource(R.string.sort_name_desc)) { repo.sortBy(com.israeliradio.app.tv.TvSort.NAME) }
                    PickRow(stringResource(R.string.sort_own), own, stringResource(if (own) R.string.sort_own_on else R.string.sort_own_desc)) { repo.sortBy(com.israeliradio.app.tv.TvSort.OWN) }
                }
                val isBox = LocalBox.current; var sure by remember { mutableStateOf(false) }; val again = { val sort = prefs.sort; val was = prefs.order; repo.orderByNumbers(); UndoNotes.say(restarted) { repo.putOrder(sort, was) } }
                if (sure) AskFirst(stringResource(R.string.sort_restart_ask), stringResource(R.string.sort_restart), { sure = false }) { again() }
                if (own) SettingsButtons { OutlinedButton(onClick = { if (isBox) sure = true else again() }) { Text(stringResource(R.string.sort_restart)) } }
            }
            SettingsGroup(null) { SettingsRow(stringResource(R.string.group_names), stringResource(R.string.group_names_desc), R.drawable.ic_label, chevron = true) { onNames() } }
            SettingsNote(stringResource(R.string.order_switch_hint))
            SearchField(q, { q = it }, stringResource(R.string.search_channel), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (prefs.hidden.isNotEmpty()) SettingsButtons { TextButton(onClick = { asking = true }) { Text(stringResource(R.string.show_all_hidden)) } }
        }
        itemsIndexed(list, key = { _, c -> c.id }) { _, c ->
            val i = if (q.isBlank() && own) places[c.id] ?: 0 else -1
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { options = c }.padding(vertical = 8.dp)) {
                    Text(listOfNotNull(c.number?.toString(), c.displayName(isHebrew())).joinToString("  "), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(placeChip(c.country.orEmpty()) + ", " + categoryName(c.category.orEmpty(), prefs.groupNames), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (own) {
                    IconButton(onClick = { repo.move(c.id, -1, false, wholeList = true) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.move_up_list)) }
                    IconButton(onClick = { repo.move(c.id, 1, false, wholeList = true) }, enabled = i in 0 until shown.lastIndex) { Icon(painterResource(R.drawable.ic_arrow_down), stringResource(R.string.move_down_list)) }
                }
                Switch(checked = c.id !in prefs.hidden, onCheckedChange = { repo.setHidden(c.id, !it) })
            }
        }
    }
    options?.let { ChannelMenu(it) { options = null } }
    val n = remember(all, prefs.hidden) { all.count { it.id in prefs.hidden } }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false }, title = { Text(pluralStringResource(R.plurals.unhide_n, n, n)) }, text = { Text(stringResource(R.string.unhide_text)) },
        confirmButton = { TextButton(onClick = { asking = false; repo.showAllHidden() }) { Text(stringResource(R.string.unhide_btn)) } },
        dismissButton = { TextButton(onClick = { asking = false }, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun GroupNamesPage() {
    val repo = LocalContext.current.container.tvChannels
    val prefs by repo.prefs.collectAsStateWithLifecycle()
    val all by repo.all.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<String?>(null) }
    SettingsGroup(null) {
        for (g in remember(all) { com.israeliradio.app.tv.TvBrowse(all).categories.map { it.key }.filter { it.isNotEmpty() } }) SettingsRow(categoryName(g, prefs.groupNames), if (g in prefs.groupNames) categoryName(g) else null, R.drawable.sym_edit) { editing = g }
    }
    editing?.let { g -> TextDialog(stringResource(R.string.rename), categoryName(g, prefs.groupNames), categoryName(g), KeyboardType.Text, stringResource(R.string.save_name), { editing = null }, stringResource(R.string.rename_note) + "\n" + stringResource(R.string.group_name_back), allowEmpty = true) { repo.renameGroup(g, it) } }
}

/** "about 4 minutes" */
@Composable
internal fun aboutTime(ms: Long): String { val m = ((ms + 30_000) / 60_000).toInt()
    return if (m < 1) stringResource(R.string.check_less_min) else if (m < 90) pluralStringResource(R.plurals.minutes_n, m, m) else stringResource(R.string.check_hours_fmt, java.text.DecimalFormat("0.#").format(Math.round(m / 30f) / 2f)) }

@Composable
internal fun whyText(w: LinkResult.Why?): String = stringResource(when (w) { LinkResult.Why.REFUSED -> R.string.why_refused; LinkResult.Why.WEB_PAGE -> R.string.why_web_page; LinkResult.Why.NO_BROADCAST -> R.string.why_no_broadcast; else -> R.string.why_not_there })

private enum class CheckWhat { FAVORITES, FAILED, UNCHECKED, COUNTRY, CATEGORY, LIST, ALL }

/** Opens links just far enough to see that they answer, and helps to do something about the ones that don't. */
@Composable
private fun TestPage(ofList: String? = null) {
    val c = LocalContext.current.container; val ctx = LocalContext.current; val repo = c.tvChannels; val test = c.tvTest
    val all by repo.all.collectAsStateWithLifecycle(); val prefs by repo.prefs.collectAsStateWithLifecycle(); val book by repo.links.data.collectAsStateWithLifecycle()
    val run by test.state.collectAsStateWithLifecycle(); val b = rememberBrowse(false)
    val channels = remember(all) { all.filter { it.backupOf == null } }
    val mobile = remember { runCatching { ctx.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered }.getOrDefault(false) }
    val dead = remember(channels, prefs.silent) { channels.filter { it.id in prefs.silent } }
    val best = if (dead.isNotEmpty()) CheckWhat.FAILED else if (prefs.checkedAt == 0L && prefs.favorites.isNotEmpty() && channels.size > 60) CheckWhat.FAVORITES else CheckWhat.ALL
    val lists by repo.lists.collectAsStateWithLifecycle(); var list by rememberSaveable { mutableStateOf(ofList) }
    var picked by rememberSaveable { mutableStateOf(ofList?.let { CheckWhat.LIST.name }) }; val what = picked?.let(CheckWhat::valueOf) ?: best
    var country by rememberSaveable { mutableStateOf<String?>(null) }; var category by rememberSaveable { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf("") }
    val only = when (what) { CheckWhat.FAILED -> if (book.links.isEmpty()) com.israeliradio.app.tv.ChannelTest.Only.ALL else com.israeliradio.app.tv.ChannelTest.Only.FAILED; CheckWhat.UNCHECKED -> com.israeliradio.app.tv.ChannelTest.Only.UNCHECKED; else -> com.israeliradio.app.tv.ChannelTest.Only.ALL }
    // (An older version kept only which channels failed, not which links.)
    fun among(w: CheckWhat): List<TvChannel> = when (w) { CheckWhat.FAILED -> if (book.links.isEmpty()) dead else channels; CheckWhat.FAVORITES -> channels.filter { it.id in prefs.favorites }; CheckWhat.COUNTRY -> channels.filter { it.country.orEmpty() == country }; CheckWhat.CATEGORY -> channels.filter { com.israeliradio.app.tv.TvBrowse.categoryOf(it) == category }
        // What you watch comes first, then the channels in their order.
        else -> channels.sortedBy { it.id !in prefs.favorites } }
    // (A channel of one list may stand under the same channel of another: its links count, not its name.)
    fun links(w: CheckWhat): Set<String>? = if (w != CheckWhat.LIST) null else lists.firstOrNull { it.id == list }?.channels.orEmpty().flatMapTo(HashSet()) { ch -> ch.sources.map(repo.links::key) }
    val size by produceState(0 to 0L, what, country, category, list, channels, book.links.size, run.running) { value = withContext(Dispatchers.Default) { test.size(among(what), only, links(what)) } }
    val again = remember(all, prefs.hidden, book.links) { if (book.links.isEmpty()) emptyList() else all.filter { h -> h.id in prefs.hidden && h.sources.any { repo.links.key(it) in book.hidden } && h.sources.any { repo.links[it]?.ok == true } } }
    val spare = remember(channels, book.links, prefs.silent) { channels.filter { it.id !in prefs.silent }.sumOf { ch -> ch.sources.count { repo.links[it]?.ok == false } } }
    val groups = remember(dead, book.links) { dead.groupBy { ch -> ch.sources.firstNotNullOfOrNull { repo.links[it]?.why } ?: LinkResult.Why.NOT_THERE }.toList().sortedByDescending { it.second.size } }
    var hiddenNow by remember { mutableStateOf<List<String>>(emptyList()) }
    val mostly = dead.size > 5 && dead.size * 2 > prefs.checkedCount
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "top") {
            SettingsNote(stringResource(R.string.check_intro))
            if (run.running) SettingsGroup(null) {
                Text(stringResource(R.string.testing_fmt, run.done, run.total), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                LinearProgressIndicator({ if (run.total == 0) 0f else run.done / run.total.toFloat() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                SettingsNote(if (run.waiting) stringResource(R.string.check_waits_long) else if (run.resting) stringResource(R.string.check_rests) else run.leftMs?.let { if (it < 30_000) stringResource(R.string.check_nearly) else stringResource(R.string.check_left_fmt, aboutTime(it)) } ?: "")
                SettingsButtons { OutlinedButton(onClick = { test.stop() }, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.test_stop)) } }
            } else {
                run.stopped?.let { SettingsNote(stringResource(when (it) { com.israeliradio.app.tv.ChannelTest.Stopped.BY_YOU -> R.string.check_by_you; com.israeliradio.app.tv.ChannelTest.Stopped.RECORDING -> R.string.check_by_recording; com.israeliradio.app.tv.ChannelTest.Stopped.TOO_LONG -> R.string.check_by_time; com.israeliradio.app.tv.ChannelTest.Stopped.OFFLINE -> R.string.check_by_offline })) }
                if (book.waiting.isNotEmpty()) SettingsButtons { Button(colors = mainButton(), onClick = { test.goOn() }, modifier = Modifier.boxFirst()) { Text(pluralStringResource(R.plurals.check_go_on_n, book.waiting.size, book.waiting.size)) } }
                if (prefs.checkedAt > 0) SettingsNote(stringResource(R.string.check_result_fmt, (prefs.checkedCount - dead.size).coerceAtLeast(0), prefs.checkedCount, whenText(prefs.checkedAt)) + if (spare > 0) " " + pluralStringResource(R.plurals.backup_dead_n, spare, spare) else "")
                SettingsGroup(stringResource(R.string.check_what)) {
                    Column(Modifier.selectableGroup()) {
                        @Composable fun row(w: CheckWhat, name: Int, why: Int?, value: String? = null, press: () -> Unit = { picked = w.name }) = PickRow(stringResource(name) + (value?.let { ": $it" } ?: ""), what == w, if (what == w && size.first > 0) pluralStringResource(R.plurals.check_links_n, size.first, size.first, aboutTime(size.second).let { if (size.second < 30_000) it else stringResource(R.string.about_fmt, it) }) else if (what == w && (w != CheckWhat.COUNTRY && w != CheckWhat.CATEGORY && w != CheckWhat.LIST || value != null)) stringResource(R.string.check_none) else if (value == null && (w == CheckWhat.COUNTRY || w == CheckWhat.CATEGORY || w == CheckWhat.LIST)) stringResource(R.string.check_pick) else null, why?.takeIf { w == best }?.let { stringResource(it) }, press)
                        if (dead.isNotEmpty()) row(CheckWhat.FAILED, R.string.check_failed, R.string.check_failed_best)
                        if (prefs.favorites.isNotEmpty()) row(CheckWhat.FAVORITES, R.string.check_favs, R.string.check_favs_best)
                        if (prefs.checkedCount > 0) row(CheckWhat.UNCHECKED, R.string.check_unchecked, null)
                        if (!b.oneCountry) row(CheckWhat.COUNTRY, R.string.check_country, null, country?.let { placeName(it) }) { ask = "country" }
                        if (!b.oneCategory) row(CheckWhat.CATEGORY, R.string.check_category, null, category?.let { categoryName(it, prefs.groupNames) }) { ask = "category" }
                        if (lists.size > 1 || what == CheckWhat.LIST) row(CheckWhat.LIST, R.string.check_one_list, null, lists.firstOrNull { it.id == list }?.let { own(it.name) }) { ask = "list" }
                        row(CheckWhat.ALL, R.string.check_all, R.string.check_all_best)
                    }
                    if (mobile) SettingsNote(stringResource(R.string.test_mobile_fmt, (size.first * 80 / 1024).coerceAtLeast(1)))
                    SettingsButtons { Button(colors = mainButton(), enabled = size.first > 0, onClick = { hiddenNow = emptyList(); test.start(among(what), only, links(what)) }, modifier = if (book.waiting.isEmpty()) Modifier.boxFirst() else Modifier) { Text(pluralStringResource(R.plurals.check_btn_n, size.first, size.first)) } }
                }
            }
            if (again.isNotEmpty()) SettingsGroup(null) { Text(pluralStringResource(R.plurals.hidden_answer_n, again.size, again.size), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)); SettingsButtons { OutlinedButton(onClick = { repo.setHidden(again.map { it.id }, false) }) { Text(stringResource(R.string.show_them_again)) } } }
            if (hiddenNow.isNotEmpty()) { SettingsNote(pluralStringResource(R.plurals.silent_hidden_n, hiddenNow.size, hiddenNow.size)); SettingsButtons { OutlinedButton(onClick = { repo.setHidden(hiddenNow, false); hiddenNow = emptyList() }) { Text(stringResource(R.string.show_them_again)) } } }
            val toHide = dead.filter { it.id !in prefs.favorites && it.id !in prefs.hidden }
            if (!run.running && dead.isNotEmpty()) SettingsGroup(stringResource(R.string.silent_title)) {
                SettingsNote(stringResource(if (mostly) R.string.check_mostly_dead else R.string.silent_note))
                if (!mostly && toHide.isNotEmpty()) SettingsButtons { OutlinedButton(onClick = { hiddenNow = toHide.map { it.id }; repo.links.hid(toHide.flatMap { x -> x.sources.map(repo.links::key) }); c.appScope.launch { repo.links.save() }; repo.setHidden(hiddenNow, true) }) { Text(pluralStringResource(R.plurals.silent_hide_n, toHide.size, toHide.size)) } }
            }
        }
        if (!run.running) for ((why, l) in groups) {
            item(key = "w:$why") { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 4.dp)) { Text(whyText(why), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f)); Text(l.size.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            itemsIndexed(l, key = { _, x -> x.id }) { _, ch -> Row(Modifier.fillMaxWidth().then(if (LocalBox.current) Modifier.clickable { } else Modifier).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(ch, 36.dp); androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) { Text(ch.displayName(isHebrew()), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(placeName(ch.country.orEmpty()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } }
        }
    }
    when (ask) {
        "list" -> ChoiceDialog(stringResource(R.string.check_one_list), lists.map { ChoiceOption<String?>(it.id, own(it.name) + " · " + whenText(it.updatedAt)) }, list, { ask = "" }) { list = it; picked = CheckWhat.LIST.name }
        "country" -> ChoiceDialog(stringResource(R.string.country_word), b.countries.map { ChoiceOption<String?>(it.key, placeChip(it.key) + " " + it.count) }, country, { ask = "" }) { country = it; picked = CheckWhat.COUNTRY.name }
        "category" -> ChoiceDialog(stringResource(R.string.category_word), b.categories.map { ChoiceOption<String?>(it.key, categoryName(it.key, prefs.groupNames) + " " + it.count) }, category, { ask = "" }) { category = it; picked = CheckWhat.CATEGORY.name }
    }
}

/** One line while channels are being checked, or when a locked list waits for its new password: a press leads there. */
@Composable
fun WorkLine(modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    val c = LocalContext.current.container; val run by c.tvTest.state.collectAsStateWithLifecycle(); val locks by c.tvChannels.newLock.collectAsStateWithLifecycle(); val lists by c.tvChannels.lists.collectAsStateWithLifecycle(); val lock = locks?.takeIf { x -> lists.any { it.id == x.of } }
    val check = run.running && run.total > 1; if (!check && lock == null) return
    val col = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().background(col.surfaceContainer).clickable(role = androidx.compose.ui.semantics.Role.Button) { onOpen(if (check) "test" else "lists") }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(if (check) R.drawable.sym_check else R.drawable.ic_lock), null, Modifier.size(18.dp), tint = if (check) col.primary else col.error); Spacer(Modifier.width(12.dp))
            Text(if (check) stringResource(R.string.check_line_fmt, run.done, run.total) else stringResource(R.string.lock_line), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        if (check) LinearProgressIndicator({ if (run.total == 0) 0f else run.done / run.total.toFloat() }, Modifier.fillMaxWidth().height(2.dp))
    }
}

/** The guide was never downloaded because this is mobile data: said where its schedule would be, with a button. */
@Composable
internal fun GuideWaits(modifier: Modifier = Modifier) {
    val c = LocalContext.current.container
    val waiting by c.tvGuide.waiting.collectAsStateWithLifecycle(); val updating by c.tvGuide.updating.collectAsStateWithLifecycle()
    if (!waiting) return
    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.guide_waits_mobile), style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(enabled = !updating, onClick = { c.tvGuide.refreshNow() }) { Text(stringResource(if (updating) R.string.updating else R.string.guide_download_now)) }
        }
    }
}
