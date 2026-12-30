package com.israeliradio.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.israeliradio.app.Diag
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.web.WebChannel
import com.israeliradio.app.web.WebFile
import com.israeliradio.app.web.WebList
import com.israeliradio.app.web.WebPlayer
import com.israeliradio.app.web.WebProblem
import com.israeliradio.app.web.WebRules
import com.israeliradio.app.web.WebShow
import com.israeliradio.app.web.WebStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Your own web pages as channels: the lists, and the one page that is being watched. A page of its own beside
 * the app's main one, so nothing of a website can reach the ordinary TV, the radio or the car.
 */
class WebChannelsActivity : AppCompatActivity() {
    internal val store: WebStore by lazy { webStore(this) }
    internal val player: WebPlayer by lazy { WebPlayer(this, assets.open("web/player.js").use { it.readBytes() }.decodeToString()) }
    /** The channel on the screen (or [SAMPLE]). */
    internal var watching by mutableStateOf<String?>(null)
    /** Where the remote and the list return to. */
    internal var last by mutableStateOf<String?>(null)
    /** The list stays where it was while a page is watched. */
    internal val place = androidx.compose.foundation.lazy.LazyListState()
    internal var note by mutableStateOf<Int?>(null)
    internal var found by mutableStateOf<Pair<WebFile, String>?>(null)
    internal var problem by mutableStateOf<WebProblem?>(null)
    internal var keys: ((KeyEvent) -> Boolean)? = null
    private val prefs by lazy { getSharedPreferences("web", Context.MODE_PRIVATE) }
    internal var startMuted by mutableStateOf(false)

    override fun onCreate(state: Bundle?) {
        enableEdgeToEdge(); super.onCreate(state)
        startMuted = prefs.getBoolean("muted", false)
        // (The overview of open apps shows no picture of what was watched.)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        if (state == null) intent?.data?.let { read(it) }
        if (container.isTvBox) setContent { BoxTheme { Surface(color = MaterialTheme.colorScheme.background) { Screen() } } }
        else setContent {
            val theme by container.user.theme.collectAsStateWithLifecycle(); val look by container.user.look.collectAsStateWithLifecycle()
            val dark = com.israeliradio.app.ui.theme.Look.of(look).isDark(when (theme) { "LIGHT" -> false; "DARK" -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() })
            LaunchedEffect(dark, watching != null) {
                val s = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark || watching != null }; enableEdgeToEdge(s, s)
            }
            RadioTheme(theme, look) { Surface(color = MaterialTheme.colorScheme.background) { Screen() } }
        }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); i.data?.let { read(it) } }

    @Composable private fun Screen() { if (watching != null) WebWatch(this) else WebHome(this) }

    internal fun muted(on: Boolean) { startMuted = on; prefs.edit().putBoolean("muted", on).apply() }

    /** Reads a file you picked; what is in it is shown before anything is saved. Nothing goes online for it. */
    internal fun read(uri: Uri) {
        if (uri.scheme != "content") { problem = WebProblem(WebProblem.Kind.NOT_READ); return }
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val name = runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.trim().orEmpty()
                    (contentResolver.openInputStream(uri) ?: throw WebProblem(WebProblem.Kind.NOT_READ)).use { WebStore.read(it) } to name
                }
            }
            r.onSuccess { found = it }.onFailure { problem = it as? WebProblem ?: WebProblem(WebProblem.Kind.NOT_READ) }
        }
    }

    /** One sound at a time: what plays elsewhere in the app stops before the page is opened. */
    private fun takeOver() {
        val c = container; c.stopWeb = null
        c.tvTest.stop(com.israeliradio.app.tv.ChannelTest.Stopped.CHANNEL_OPENED)
        c.pausePlayer?.invoke(); c.stopTvForRadio()
        c.stopWeb = { runOnUiThread { if (watching != null) { leave(); note = R.string.web_gave_way } } }
        note = null
    }

    internal fun watch(id: String) {
        val (l, ch) = store.find(id) ?: return
        takeOver(); last = id; watching = id
        Diag.webWords = (Diag.webWords + l.allSites().map { it.removePrefix("https://") }).distinct()
        player.open(ch, l.sitesFor(ch), l.players, startMuted)
    }

    internal fun sample() { val page = runCatching { WebPlayer.sample(assets) }.getOrNull() ?: return; takeOver(); last = SAMPLE; watching = SAMPLE; player.openSample(page, false) }

    /** The channel before or after this one, in its list. */
    internal fun step(by: Int) {
        val l = store.find(watching)?.first?.channels ?: return; if (l.size < 2) return
        watch(l[(l.indexOfFirst { it.id == watching } + by + l.size) % l.size].id)
    }

    internal fun leave() { watching = null; player.close(); container.stopWeb = null; awake(false) }
    /** The screen stays on only while there is something to see. */
    internal fun awake(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    /** A page plays only while it is seen: no sound from the background. */
    override fun onStop() { super.onStop(); if (watching != null) leave() }
    override fun onDestroy() { if (watching != null) leave(); super.onDestroy() }
    override fun onStart() { super.onStart(); container.tvChannels.shownIn(resources.configuration.locales[0].language.let { it == "he" || it == "iw" }) }

    /** While a page is watched, the remote's and the headset's play keys are for it, not for the radio. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (watching != null) {
            if (keys?.invoke(e) == true) return true
            if (e.keyCode in MEDIA) return true
        }
        return super.dispatchKeyEvent(e)
    }

    companion object {
        const val SAMPLE = "sample"
        /** Tests only: how long the buttons stay. */
        @Volatile internal var testStay: Long? = null
        private val MEDIA = setOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN)

        /** Opens the page; with [file], a list to look at. */
        fun open(ctx: Context, file: Uri? = null) {
            // (A TV channel would jump into its small window otherwise.)
            ctx.container.stopTvForRadio()
            ctx.startActivity(Intent(ctx, WebChannelsActivity::class.java).setData(file).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
}

private var theStore: WebStore? = null
/** One for the whole app; its folder is left out of Android's backup. */
fun webStore(ctx: Context): WebStore = synchronized(WebStore::class.java) { theStore ?: WebStore(ctx.applicationContext.noBackupFilesDir, ctx.container.appScope).also { theStore = it } }

// ------------------------------------------------------------------ the lists

@Composable
internal fun problemText(p: WebProblem): String = stringResource(when (p.kind) {
    WebProblem.Kind.NOT_READ -> R.string.web_p_read; WebProblem.Kind.NOT_WEB -> R.string.web_p_not_web; WebProblem.Kind.TOO_BIG -> R.string.web_p_big; WebProblem.Kind.BAD_LINE -> R.string.web_p_line
    WebProblem.Kind.BAD_ADDRESS -> R.string.web_p_address; WebProblem.Kind.DOUBLE -> R.string.web_p_double; WebProblem.Kind.NO_ADDRESS -> R.string.web_p_no_address; WebProblem.Kind.EMPTY -> R.string.web_p_empty; WebProblem.Kind.TOO_MANY -> R.string.web_p_many
}) + if (p.line > 0) " " + stringResource(R.string.web_line_fmt, p.line) else ""

@Composable
private fun WebHome(a: WebChannelsActivity) {
    val lists by a.store.lists.collectAsStateWithLifecycle(); val l = lists
    val state = a.place; val lost by a.store.lost.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }; var about by rememberSaveable { mutableStateOf(false) }; var clearing by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<String?>(null) }; var one by remember { mutableStateOf<WebChannel?>(null) }
    var asked by remember { mutableStateOf(0L) }; val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) a.read(uri) else if (android.os.SystemClock.elapsedRealtime() - asked < 900) a.note = R.string.web_no_picker
    }
    // (File managers don't agree on what kind of file a playlist is: every file can be picked, and its text is checked.)
    val choose = { a.note = null; asked = android.os.SystemClock.elapsedRealtime(); try { pick.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { a.note = R.string.web_no_picker } }
    val box = LocalBox.current; val start = a.last?.takeIf { id -> l.orEmpty().any { x -> x.channels.any { it.id == id } } } ?: l?.firstOrNull()?.channels?.firstOrNull()?.id
    // Back on the channel that was watched, also when it was reached with the arrows.
    LaunchedEffect(l == null) {
        val id = a.last ?: return@LaunchedEffect; var i = if (WebPlayer.old()) 0 else -1; if (l == null) return@LaunchedEffect; delay(40)
        for (w in l.orEmpty()) { i++; val n = w.channels.indexOfFirst { it.id == id }; if (n >= 0) { i += n; if (state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem((i - 1).coerceAtLeast(0)); break }; i += w.channels.size }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (box) 40.dp else 0.dp)) {
        OnAirTopBar(stringResource(R.string.web_channels), { a.finish() })
        a.note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
        if (l == null) { LoadingBox(); return@Column }
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 32.dp)) {
            if (l.isEmpty()) item(key = "empty") { Column { if (lost) SettingsNote(stringResource(R.string.web_lost)); SettingsNote(stringResource(R.string.web_empty)) } }
            if (WebPlayer.old()) item(key = "old") { SettingsNote(stringResource(R.string.web_old)) }
            for (w in l) {
                item(key = "h:" + w.id) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(own(w.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                            Text(pluralStringResource(R.plurals.channels_n, w.channels.size, w.channels.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { list = w.id }) { Text(stringResource(R.string.web_about_list)) }
                    }
                }
                items(w.channels, key = { it.id }, contentType = { "channel" }) { ch -> WebRow(ch, Modifier.boxFirst(ch.id == start), onMore = { one = ch }) { a.watch(ch.id) } }
            }
            item(key = "add") {
                SettingsGroup(stringResource(R.string.web_add_group)) {
                    Box(Modifier.boxFirst(start == null)) { SettingsRow(stringResource(R.string.web_import), stringResource(R.string.web_import_desc), R.drawable.sym_folder_open) { choose() } }
                    SettingsRow(stringResource(R.string.web_add), stringResource(R.string.web_add_desc), R.drawable.ic_add) { adding = true }
                }
            }
            item(key = "more") {
                SettingsGroup(stringResource(R.string.web_more_group)) {
                    SettingsSwitch(stringResource(R.string.web_muted), stringResource(R.string.web_muted_desc), R.drawable.sym_volume_up, a.startMuted, best = false, tip = R.string.web_muted_tip) { a.muted(it) }
                    SettingsRow(stringResource(R.string.web_test), stringResource(R.string.web_test_desc), R.drawable.sym_check) { a.sample() }
                    SettingsRow(stringResource(R.string.web_clear), stringResource(if (WebPlayer.apart()) R.string.web_clear_desc else R.string.web_clear_desc_all), R.drawable.ic_delete) { clearing = true }
                    SettingsRow(stringResource(R.string.web_how), stringResource(R.string.web_how_desc), R.drawable.ic_info) { about = true }
                }
            }
        }
    }
    a.found?.let { (f, name) -> ImportDialog(f, name, l.orEmpty(), { a.found = null }) { replace -> a.found = null; scope.launch { a.note = if (runCatching { a.store.save(f, name, replace) }.isSuccess) R.string.web_saved else R.string.list_not_saved } } }
    a.problem?.let { p -> Say(stringResource(R.string.web_p_title), problemText(p) + "\n\n" + stringResource(R.string.web_p_kept)) { a.problem = null } }
    if (adding) AddDialog(l.orEmpty(), { adding = false }) { t, u, to, name -> adding = false; scope.launch { a.note = runCatching { if (a.store.add(t, u, to, name)) R.string.web_saved else R.string.web_there } .getOrDefault(R.string.list_not_saved) } }
    if (about) Say(stringResource(R.string.web_how), stringResource(R.string.web_how_text)) { about = false }
    if (clearing) Ask(stringResource(R.string.web_clear), stringResource(if (WebPlayer.apart()) R.string.web_clear_ask else R.string.web_clear_desc_all), stringResource(R.string.web_clear_btn), { clearing = false }) { a.note = if (WebPlayer.clear(a)) R.string.web_cleared else R.string.web_no_webview }
    list?.let { id -> l?.firstOrNull { it.id == id } }?.let { w -> ListDialog(a, w) { list = null } }
    one?.let { ch -> Ask(own(ch.title), stringResource(R.string.web_remove_ask), stringResource(R.string.remove), { one = null }) { scope.launch { runCatching { a.store.removeChannel(ch.id) } } } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WebRow(ch: WebChannel, modifier: Modifier, onMore: () -> Unit, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).combinedClickable(onLongClickLabel = stringResource(R.string.remove), onLongClick = onMore, onClick = onClick).heightIn(min = 60.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_public), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        Spacer(Modifier.width(14.dp))
        Text(ch.title, style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        // (On a TV, holding OK does the same.)
        if (!LocalBox.current) IconButton(onClick = onMore) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.web_remove_fmt, own(ch.title)), tint = MaterialTheme.colorScheme.onSurfaceVariant) } else Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun Say(title: String, text: String, onClose: () -> Unit) { val s = rememberScrollState(); AlertDialog(onClose, { TextButton(onClose, Modifier.boxFirst()) { Text(stringResource(R.string.close)) } }, title = { Text(title) }, text = { Column(Modifier.boxScroll(s).verticalScroll(s)) { Text(text) } }) }

@Composable
private fun Ask(title: String, text: String, yes: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onYes() }) { Text(yes, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClose, Modifier.boxFirst()) { Text(stringResource(R.string.cancel)) } }, title = { Text(title) }, text = { Text(text) },
)

/** Which websites a list may use, one under the other. */
@Composable
private fun Sites(sites: List<String>) { for (s in sites) Text("• " + own(s.removePrefix("https://")), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }

@Composable
private fun ImportDialog(f: WebFile, name: String, lists: List<WebList>, onClose: () -> Unit, onSave: (String?) -> Unit) {
    // (A list of the same name, or with mostly the same pages, is most likely the one this file renews.)
    val same = remember(f) { lists.firstOrNull { it.name == name } ?: lists.firstOrNull { l -> val u = l.channels.mapTo(HashSet()) { it.url }; f.channels.count { it.url in u } * 2 > f.channels.size } }
    var replace by remember(f) { mutableStateOf(same?.id) }
    val sites = remember(f) { WebList("", "", f.sites, f.channels).allSites() }
    val at = rememberScrollState()
    AlertDialog(
        onDismissRequest = onClose, title = { Text(pluralStringResource(R.plurals.web_found, f.channels.size, f.channels.size)) },
        text = {
            Column(Modifier.boxScroll(at).verticalScroll(at), Arrangement.spacedBy(8.dp)) {
                Text(f.channels.take(4).joinToString(", ") { own(it.title) } + if (f.channels.size > 4) "…" else "", style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.web_sites_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold); Sites(sites)
                Text(stringResource(R.string.web_trust), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (lists.isNotEmpty()) Column(Modifier.selectableGroup()) {
                    @Composable fun Into(w: WebList) = PickRow(stringResource(R.string.web_replace_fmt, own(w.name)), replace == w.id, stringResource(R.string.web_replace_desc), if (w.id == same?.id) stringResource(R.string.web_replace_best) else null) { replace = w.id }
                    same?.let { Into(it) }
                    PickRow(stringResource(R.string.web_new_list), replace == null, stringResource(R.string.web_new_list_desc), if (same == null) stringResource(R.string.web_new_best) else null) { replace = null }
                    for (w in lists) if (w.id != same?.id) Into(w)
                }
            }
        },
        confirmButton = { TextButton({ onSave(replace) }) { Text(stringResource(R.string.web_import_btn)) } },
        dismissButton = { TextButton(onClose, Modifier.boxFirst()) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AddDialog(lists: List<WebList>, onClose: () -> Unit, onAdd: (String, String, String?, String) -> Unit) {
    val mine = stringResource(R.string.web_my_pages)
    var title by rememberSaveable { mutableStateOf("") }; var url by rememberSaveable { mutableStateOf("") }; var bad by remember { mutableStateOf<Int?>(null) }
    var to by rememberSaveable { mutableStateOf(lists.firstOrNull { it.name == mine }?.id) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(stringResource(R.string.web_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.web_add_text))
                OutlinedTextField(title, { title = it; bad = null }, singleLine = true, label = { Text(stringResource(R.string.channel_name)) }, modifier = Modifier.fillMaxWidth().boxFirst())
                OutlinedTextField(url, { url = it; bad = null }, singleLine = true, label = { Text(stringResource(R.string.web_address)) }, placeholder = { Text("https://") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
                bad?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                if (lists.any { it.name != mine }) Column(Modifier.selectableGroup()) {
                    Text(stringResource(R.string.web_into), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (lists.none { it.name == mine }) PickRow(mine, to == null, stringResource(R.string.web_into_new), stringResource(R.string.web_into_best)) { to = null }
                    for (w in lists) PickRow(own(w.name), to == w.id, stringResource(R.string.web_into_fmt, (w.sites + w.players).joinToString(", ") { it.removePrefix("https://") }.ifEmpty { stringResource(R.string.web_into_none) }), if (w.name == mine) stringResource(R.string.web_into_best) else null) { to = w.id }
                }
            }
        },
        confirmButton = { TextButton({ val u = url.trim().let { x -> if ("://" in x) x else "https://$x" }; val t = title.trim(); if (!WebRules.titleOk(t)) bad = R.string.web_bad_name else if (WebRules.page(u) == null) bad = R.string.web_bad_address else if (lists.any { l -> l.id == to && l.channels.any { it.url == u } }) bad = R.string.web_there else onAdd(t, u, to, mine) }) { Text(stringResource(R.string.add_channel)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** What a list may use, what you allowed for it, and the way to remove it. */
@Composable
private fun ListDialog(a: WebChannelsActivity, w: WebList, onClose: () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope(); var removing by remember { mutableStateOf(false) }
    if (removing) { Ask(own(w.name), stringResource(R.string.web_remove_list_ask), stringResource(R.string.remove_list), { removing = false; onClose() }) { a.container.appScope.launch { runCatching { a.store.removeList(w.id) } } }; return }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(own(w.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.web_sites_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold); Sites(w.copy(players = emptyList()).allSites())
                if (w.players.isNotEmpty()) {
                    Text(stringResource(R.string.web_players_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    for (s in w.players) Row(verticalAlignment = Alignment.CenterVertically) { Text(own(s.removePrefix("https://")), Modifier.weight(1f), fontWeight = FontWeight.Medium); TextButton({ scope.launch { runCatching { a.store.disallow(w.id, s) } } }) { Text(stringResource(R.string.web_disallow)) } }
                }
                TextButton({ removing = true }) { Text(stringResource(R.string.remove_list), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClose, Modifier.boxFirst()) { Text(stringResource(R.string.close)) } },
    )
}

// ------------------------------------------------------------------ watching

/** One of the player's buttons: an icon and its word. */
@Composable
private fun Act(text: Int, icon: Int, main: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { Icon(painterResource(icon), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(text)) }
    if (main) Button(onClick, modifier, colors = mainButton(), content = c) else FilledTonalButton(onClick, modifier, content = c)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebWatch(a: WebChannelsActivity) {
    val st by a.player.state.collectAsStateWithLifecycle(); val lists by a.store.lists.collectAsStateWithLifecycle()
    val id = a.watching; val place = remember(id, lists) { a.store.find(id) }; val sample = id == WebChannelsActivity.SAMPLE
    val title = if (sample) stringResource(R.string.web_test) else place?.second?.title.orEmpty(); val several = (place?.first?.channels?.size ?: 0) > 1
    var bar by remember { mutableStateOf(true) }; var touched by remember { mutableIntStateOf(0) }
    val rest = remember { FocusRequester() }; val first = remember { FocusRequester() }; val box = LocalBox.current
    val shown = st.step == WebShow.Step.SHOWN && st.asks == null; val quiet = shown && !bar && !st.original
    HideSystemBars()
    BackHandler { when { a.player.leaveFull() -> Unit; st.original -> a.player.original(false); bar && shown && box -> bar = false; else -> a.leave() } }
    LaunchedEffect(id) { bar = true; touched++ }
    // (With a screen reader the buttons stay as long as Android advises.)
    val stay = (androidx.compose.ui.platform.LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(if (box) 7_000 else 5_000, containsIcons = true, containsText = true, containsControls = true) ?: 5_000).let { WebChannelsActivity.testStay ?: it }
    LaunchedEffect(bar, touched, shown) { if (bar && shown && stay < Long.MAX_VALUE) { delay(stay); bar = false } }
    LaunchedEffect(st.step, st.asks) { a.awake(st.asks == null && st.step in setOf(WebShow.Step.OPENING, WebShow.Step.WAITING, WebShow.Step.SHOWN, WebShow.Step.RECONNECTING)) }
    LaunchedEffect(bar, st.step, st.original, st.asks) {
        // The remote always stands on something: a button while there is one, or else the picture.
        if (st.original) return@LaunchedEffect
        repeat(6) { delay(60); if (runCatching { (if (quiet) rest else first).requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    androidx.compose.runtime.DisposableEffect(a) {
        val h: (KeyEvent) -> Boolean = h@{ e ->
            val s = a.player.state.value; val still = s.step == WebShow.Step.SHOWN && s.asks == null && !bar && !s.original
            if (e.action != KeyEvent.ACTION_DOWN) return@h false
            touched++
            // A key that is held counts once (inside a page the arrows may be held).
            if (e.repeatCount > 0 && !s.original && (still || e.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT)) return@h e.keyCode != KeyEvent.KEYCODE_BACK && e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN
            when (e.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_PAGE_UP -> { a.step(1); true }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_PAGE_DOWN -> { a.step(-1); true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { a.player.togglePlay(); true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { a.player.play(); true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { a.player.pause(); true }
                KeyEvent.KEYCODE_MEDIA_STOP -> { a.leave(); true }
                KeyEvent.KEYCODE_MENU -> { bar = true; true }
                KeyEvent.KEYCODE_DPAD_UP -> if (still) { a.step(1); true } else false
                KeyEvent.KEYCODE_DPAD_DOWN -> if (still) { a.step(-1); true } else false
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (still) { bar = true; true } else false
                else -> false
            }
        }
        a.keys = h; onDispose { if (a.keys === h) a.keys = null }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ (a.player.screen.parent as? ViewGroup)?.removeView(a.player.screen); a.player.screen }, Modifier.fillMaxSize())
        val controls = stringResource(R.string.web_picture)
        // (The page underneath gets no touch in this view: a finger shows the app's own buttons.)
        if (!st.original && shown) Box(Modifier.fillMaxSize().focusRequester(rest).focusable(quiet).semantics { contentDescription = controls }.clickable(remember { MutableInteractionSource() }, null, enabled = !box) { bar = !bar; touched++ })
        if (st.original) {
            if (!box) FilledTonalButton({ a.player.original(false) }, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) { Text(stringResource(R.string.web_clean)) }
            else { var hint by remember { mutableStateOf(true) }; LaunchedEffect(Unit) { delay(7_000); hint = false }; if (hint) Text(stringResource(R.string.web_clean_box), color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.TopCenter).padding(top = 27.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .8f)).padding(horizontal = 22.dp, vertical = 12.dp)) }
        } else if (st.asks != null || st.step != WebShow.Step.SHOWN) Cover(a, st, title, place, sample, several, first)
        AnimatedVisibility(bar && shown && !st.original, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(Color(0xFF140F1C).copy(alpha = .88f)).safeDrawingPadding().padding(horizontal = if (box) 48.dp else 16.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
                Column {
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sound = stringResource(when { st.muted -> R.string.web_s_muted; st.heard == true -> R.string.web_s_on; st.heard == false -> R.string.web_s_silent; else -> R.string.web_s_unknown })
                    Text(sound + if (st.height > 0) " · " + own("${st.width}×${st.height}") else "", color = Color.White.copy(alpha = .84f), style = MaterialTheme.typography.bodyMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // (One button whose word changes: the remote stays on it.)
                    val on = st.muted || st.heard == false; val sounds = on || st.canMute || st.heard != null
                    if (sounds) FilledTonalButton({ touched++; if (on) a.player.soundAgain() else a.player.setSound(true) }, Modifier.focusRequester(first)) { Icon(painterResource(R.drawable.sym_volume_up), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(if (st.muted) R.string.web_sound_on else if (on) R.string.web_sound_again else R.string.web_mute)) }
                    if (several) { Act(R.string.web_previous, R.drawable.ic_skip_previous) { a.step(-1) }; Act(R.string.next_channel, R.drawable.ic_skip_next) { a.step(1) } }
                    if (!sample) Act(R.string.web_original, R.drawable.ic_public) { bar = false; a.player.original(true) }
                    Act(R.string.web_again, R.drawable.ic_replay) { a.player.again() }
                    Act(R.string.web_leave, R.drawable.ic_list, modifier = if (!sounds) Modifier.focusRequester(first) else Modifier) { a.leave() }
                }
            }
        }
    }
}

/** Over the page while there is nothing of it to see yet, or something to decide. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Cover(a: WebChannelsActivity, st: WebShow, title: String, place: Pair<WebList, WebChannel>?, sample: Boolean, several: Boolean, first: FocusRequester) {
    val asks = st.asks; val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        @Composable fun Say(t: String) = Text(t, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp))
        @Composable fun Buttons(c: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) { c() }
        val back: @Composable (Modifier) -> Unit = { m -> Act(R.string.web_leave, R.drawable.ic_list, modifier = m) { a.leave() } }
        when {
            asks != null && place != null -> {
                Say(stringResource(R.string.web_asks)); Text(own(asks.removePrefix("https://")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                Text(stringResource(R.string.web_asks_note, own(place.first.name)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp))
                Buttons {
                    Act(R.string.web_allow, R.drawable.sym_check, true, Modifier.focusRequester(first)) { scope.launch { runCatching { a.store.allow(place.first.id, asks) }; a.player.allowed(asks) } }
                    Act(R.string.web_not_now, R.drawable.ic_close) { a.player.notNow() }; back(Modifier)
                }
            }
            st.step == WebShow.Step.FAILED -> {
                Say(stringResource(st.why ?: R.string.web_no_video) + if (st.code > 0) " (${st.code})" else "")
                Buttons { Act(R.string.retry, R.drawable.ic_replay, true, Modifier.focusRequester(first)) { a.player.again() }; if (several) Act(R.string.next_channel, R.drawable.ic_skip_next) { a.step(1) }; back(Modifier) }
            }
            st.step == WebShow.Step.PAUSED -> { Say(stringResource(R.string.web_paused)); Buttons { Act(R.string.web_resume, R.drawable.ic_play, true, Modifier.focusRequester(first)) { a.player.play() }; Act(R.string.web_original, R.drawable.ic_public) { a.player.original(true) }; back(Modifier) } }
            st.step == WebShow.Step.OFFER -> { Say(stringResource(st.why ?: R.string.web_offer)); Buttons { Act(R.string.web_original, R.drawable.ic_public, true, Modifier.focusRequester(first)) { a.player.original(true) }; Act(R.string.retry, R.drawable.ic_replay) { a.player.again() }; back(Modifier) } }
            else -> {
                CircularProgressIndicator(); Say(stringResource(when (st.step) { WebShow.Step.WAITING -> R.string.web_waiting; WebShow.Step.RECONNECTING -> R.string.web_reconnecting; else -> R.string.web_opening }))
                Buttons { if (st.step == WebShow.Step.RECONNECTING) { Act(R.string.web_again, R.drawable.ic_replay, true, Modifier.focusRequester(first)) { a.player.again() }; Act(R.string.web_original, R.drawable.ic_public) { a.player.original(true) }; back(Modifier) } else back(Modifier.focusRequester(first)) }
            }
        }
    }
}
