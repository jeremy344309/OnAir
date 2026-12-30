package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.israeliradio.app.R
import com.israeliradio.app.check.CheckResult
import com.israeliradio.app.check.CheckRun
import com.israeliradio.app.check.DeviceCheck
import com.israeliradio.app.check.Verdict
import com.israeliradio.app.container
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The app, and over it "Test this device": its page, or while it runs the bar that says how far it is. */
@Composable
fun CheckHost(vm: PlayerViewModel, content: @Composable () -> Unit) {
    val check = LocalContext.current.container.deviceCheck
    val open by check.open.collectAsStateWithLifecycle(); val at by check.progress.collectAsStateWithLifecycle(); val shooting by check.shooting.collectAsStateWithLifecycle()
    val box = LocalBox.current; val pip by vm.inPip.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        Box(if (open && !box && !pip) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) { content() }
        // (The mini window shows the picture alone.)
        if (pip) return@Box
        if (open && box) Dialog({ check.open.value = false }, DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.padding(horizontal = 48.dp, vertical = 27.dp)) { CheckPage(vm, check) } } }
        else if (open) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.navigationBarsPadding()) { CheckPage(vm, check) } }
        at?.let { p -> if (!shooting) CheckBar(check, p.at, p.of, p.step, Modifier.align(Alignment.TopCenter)) }
    }
}

@Composable
private fun CheckBar(check: DeviceCheck, at: Int, of: Int, step: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme; val says = stringResource(R.string.ck_running_fmt, at, of)
    Surface(modifier.fillMaxWidth().onGloballyPositioned { check.barBottom = it.boundsInWindow().bottom }, color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = if (LocalBox.current) 48.dp else 20.dp, end = 8.dp, top = if (LocalBox.current) 16.dp else 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // (The name of the step isn't in what the test reads: it would find its own words.)
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = says }) {
                    Text(says, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(if (LocalBox.current) stringResource(R.string.ck_box_stop) else step, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (!LocalBox.current) TextButton(onClick = { check.stop() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = c.onPrimaryContainer)) { Text(stringResource(R.string.ck_stop), fontWeight = FontWeight.Bold) }
            }
            LinearProgressIndicator({ at.toFloat() / of.coerceAtLeast(1) }, Modifier.fillMaxWidth().height(3.dp).clearAndSetSemantics {}, color = c.primary, trackColor = c.primaryContainer, drawStopIndicator = {})
        }
    }
}

@Composable
private fun CheckPage(vm: PlayerViewModel, check: DeviceCheck) {
    val run by check.run.collectAsStateWithLifecycle()
    var again by rememberSaveable { mutableStateOf(false) }; var picking by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun close() { if (picking) picking = false else if (again && run != null) again = false else check.open.value = false }
    BackHandler { close() }
    Column(Modifier.fillMaxSize()) {
        OnAirTopBar(stringResource(if (picking) R.string.ck_pick else R.string.ck_title), ::close)
        val r = run
        if (picking) PickChannels(picked) { picked = it }
        else if (r == null || !r.finished || again) Ready(vm, check, picked, { picking = true }) { again = false }
        else Results(vm, check, r) { again = true }
    }
}

// ---------------------------------------------------------------- before

@Composable
private fun Ready(vm: PlayerViewModel, check: DeviceCheck, picked: List<String>, onPick: () -> Unit, onStarted: () -> Unit) {
    val c = LocalContext.current.container; val hebrew = isHebrew(); val box = LocalBox.current
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val chosen = remember(picked, channels) { picked.mapNotNull { id -> channels.firstOrNull { it.id == id } } }
    val tvTab by vm.tvTab.collectAsStateWithLifecycle()
    var full by rememberSaveable { mutableStateOf(false) }; var pictures by rememberSaveable { mutableStateOf(true) }
    var why by remember { mutableStateOf(check.cannot()) }; LaunchedEffect(Unit) { while (true) { why = check.cannot(); delay(1_500) } }
    val scroll = androidx.compose.foundation.rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 32.dp)) {
        SettingsNote(stringResource(if (box) R.string.ck_intro_box else R.string.ck_intro))
        SettingsGroup(stringResource(R.string.ck_how_long)) {
            PressRow(RowAct.Choose(!full) { full = false }, Modifier.boxFirst()) { RadioButton(!full, null); Spacer(Modifier.width(14.dp)); ChoiceWords(stringResource(R.string.ck_quick), stringResource(R.string.ck_quick_desc), stringResource(R.string.ck_quick_best)) }
            PressRow(RowAct.Choose(full) { full = true }) { RadioButton(full, null); Spacer(Modifier.width(14.dp)); ChoiceWords(stringResource(R.string.ck_full), stringResource(R.string.ck_full_desc) + ". " + stringResource(R.string.ck_full_when), null) }
        }
        SettingsGroup(stringResource(R.string.tab_tv)) {
            if (channels.isEmpty()) SettingsNote(stringResource(R.string.ck_tv_none)) else if (!box && !tvTab) SettingsNote(stringResource(R.string.ck_tv_off))
            else {
                SettingsRow(stringResource(R.string.ck_pick), if (chosen.isEmpty()) stringResource(R.string.ck_pick_none) else chosen.joinToString(", ") { it.displayName(hebrew) }, R.drawable.ic_tv, chevron = true, onClick = onPick)
                SettingsNote(stringResource(R.string.ck_tv_how))
            }
        }
        SettingsGroup(stringResource(R.string.ck_pictures)) { SettingsSwitch(stringResource(R.string.ck_pictures_on), stringResource(R.string.ck_pictures_desc), null, pictures, best = true, tip = R.string.tip_ck_pictures) { pictures = it } }
        why?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)) }
        Button(onClick = { onStarted(); check.start(vm, full, chosen, pictures) }, enabled = why == null, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp).fillMaxWidth()) { Text(stringResource(R.string.ck_start), Modifier.padding(vertical = 6.dp)) }
        SettingsNote(stringResource(R.string.ck_not))
    }
}

/** Up to three; your favorites first. */
@Composable
private fun PickChannels(picked: List<String>, onPick: (List<String>) -> Unit) {
    val c = LocalContext.current.container; val hebrew = isHebrew()
    val channels by c.tvChannels.channels.collectAsStateWithLifecycle(); val prefs by c.tvChannels.prefs.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    val list = remember(channels, prefs.favorites, q) { if (q.isNotBlank()) TvBrowse.search(channels, q) else channels.sortedBy { ch: TvChannel -> prefs.favorites.indexOf(ch.id).let { if (it < 0) Int.MAX_VALUE else it } } }
    SearchField(q, { q = it }, stringResource(R.string.search_tv), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    Text(stringResource(R.string.ck_picked_fmt, picked.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(list, key = { it.id }) { ch ->
            val on = ch.id in picked
            PressRow(RowAct.Switch(on) { onPick(if (on) picked - ch.id else picked + ch.id) }, Modifier.padding(horizontal = 8.dp), enabled = on || picked.size < 3) { ChannelLogo(ch, 40.dp); Spacer(Modifier.width(14.dp)); Text(ch.displayName(hebrew), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f)); Checkbox(on, null, enabled = on || picked.size < 3) }
        }
    }
}

// ---------------------------------------------------------------- after

@Composable
private fun Results(vm: PlayerViewModel, check: DeviceCheck, r: CheckRun, onAgain: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }; var big by remember { mutableStateOf<String?>(null) }; val box = LocalBox.current
    big?.let { p -> r.results.firstOrNull { it.picture == p }?.let { PictureDialog(check, it, p) { big = null } } ?: run { big = null } }
    fun pack(use: suspend (java.io.File) -> Unit) { if (busy) return; busy = true; scope.launch { try { runCatching { use(check.pack(vm)) }.onFailure { android.widget.Toast.makeText(ctx, ctx.getString(R.string.not_saved), android.widget.Toast.LENGTH_LONG).show() } } finally { busy = false } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "sum") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                val bad = r.count(Verdict.PROBLEM)
                Text(if (bad == 0) stringResource(if (r.stopped != null) R.string.ck_not_done else R.string.ck_all_fine) else androidx.compose.ui.res.pluralStringResource(R.plurals.ck_problems, bad, bad), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.ck_sum_fmt, r.count(Verdict.OK), r.count(Verdict.UNSURE), r.count(Verdict.SKIPPED), (r.seconds + 59) / 60), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                r.stopped?.let { Text(stringResource(R.string.ck_early_fmt, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
            }
        }
        item(key = "send") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(stringResource(R.string.ck_share_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    val save = @Composable { m: Modifier -> FilledTonalButton(onClick = { pack { f -> val ok = vm.saveReportToDownloads(f) != null; android.widget.Toast.makeText(ctx, if (ok) ctx.getString(R.string.diag_saved_fmt, f.name) else ctx.getString(R.string.not_saved), android.widget.Toast.LENGTH_LONG).show() } }, modifier = m, enabled = !busy) { Text(stringResource(R.string.diag_save)) } }
                    val can = com.israeliradio.app.Here.COMPUTER || android.os.Build.VERSION.SDK_INT >= 29 // (Older ones let nobody write there.)
                    if (box && can) save(Modifier.boxFirst())
                    Button(onClick = { pack { f ->
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".reports", f)
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/zip").putExtra(android.content.Intent.EXTRA_STREAM, uri).putExtra(android.content.Intent.EXTRA_SUBJECT, f.name).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.ck_share)))
                    } }, enabled = !busy) { Text(stringResource(R.string.ck_share)) }
                    if (!box && can) save(Modifier)
                    OutlinedButton(onClick = onAgain, enabled = !busy) { Text(stringResource(R.string.ck_again)) }
                    if (busy) CircularProgressIndicator(Modifier.size(28.dp))
                }
            }
        }
        lines(r, Verdict.PROBLEM, R.string.ck_h_problems); lines(r, Verdict.UNSURE, R.string.ck_h_unsure)
        val pics = r.results.filter { it.picture != null }
        if (pics.isNotEmpty()) {
            item(key = "ph") { Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp)) { Text(stringResource(R.string.ck_pictures), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.ck_pictures_look), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            val n = if (box) 4 else 3; val wide = box || com.israeliradio.app.Here.COMPUTER
            items(pics.chunked(n), key = { "p:" + it.first().picture }) { row ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (x in row) Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.ck_look)) { big = x.picture }.padding(4.dp)) {
                        AsyncImage(check.picture(x.picture!!), null, Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 10f else .5f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Fit)
                        Text(x.title, style = MaterialTheme.typography.labelMedium, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                    }
                    repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        lines(r, Verdict.OK, R.string.ck_h_fine); lines(r, Verdict.SKIPPED, R.string.ck_h_skipped)
        item(key = "end") { Column(Modifier.padding(top = 12.dp)) { SettingsNote(stringResource(R.string.ck_not)); var ask by remember { mutableStateOf(false) }; if (ask) AskFirst(stringResource(R.string.ck_forget_ask), stringResource(R.string.ck_forget), { ask = false }) { check.forget() }; TextButton(onClick = { ask = true }, modifier = Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.ck_forget)) } } }
    }
}

private fun LazyListScope.lines(r: CheckRun, v: Verdict, title: Int) {
    val l = r.results.withIndex().filter { it.value.verdict == v }; if (l.isEmpty()) return
    item(key = "h$v") { Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 4.dp)) }
    items(l, key = { "r${it.index}" }) { (_, x) ->
        val c = MaterialTheme.colorScheme; val dot = when (v) { Verdict.OK -> Color(0xFF3FA66B); Verdict.PROBLEM -> c.error; Verdict.UNSURE -> Color(0xFFE0A030); Verdict.SKIPPED -> c.outline }
        // (On a TV the lines can be stood on, so that the remote can move the page.)
        val stand = if (LocalBox.current) Modifier.clickable {} else Modifier
        Row(Modifier.fillMaxWidth().then(stand).padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(14.dp))
            Column { Text(x.title, style = MaterialTheme.typography.bodyLarge); if (x.text.isNotEmpty()) Text(x.text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        }
    }
}

@Composable
private fun PictureDialog(check: DeviceCheck, x: CheckResult, name: String, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.padding(16.dp), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(x.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
            AsyncImage(check.picture(name), x.title, Modifier.weight(1f, fill = false).clip(RoundedCornerShape(10.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit)
            Text(stringResource(R.string.ck_take_out_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { check.drop(name); onClose() }) { Text(stringResource(R.string.ck_take_out)) }
                FilledTonalButton(onClick = onClose, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.close)) }
            }
        }
    }
}
