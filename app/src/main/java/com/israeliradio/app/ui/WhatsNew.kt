package com.israeliradio.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.israeliradio.app.BuildConfig
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.News
import com.israeliradio.app.data.Quiet
import com.israeliradio.app.data.Updates
import com.israeliradio.app.ui.theme.Spacing
import kotlinx.coroutines.launch

/** What changed in each version, as it came with the app. */
@Composable
private fun rememberNews(): List<News.Version> { val ctx = LocalContext.current; val he = isHebrew(); return remember(he) { runCatching { News.parse(ctx.assets.open(if (he) "news/he.txt" else "news/en.txt").use { it.readBytes() }.decodeToString()) }.getOrDefault(emptyList()) } }

/** One change. */
@Composable
private fun Point(text: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
}
@Composable
private fun newsDate(d: String): String = runCatching { java.time.LocalDate.parse(d) }.getOrNull()?.let { dayName(it) }.orEmpty()

/** At the foot of the settings: what this version brought, and the way to the ones before it. */
@Composable
internal fun LatestNews(onAll: () -> Unit) {
    val v = rememberNews().firstOrNull() ?: return
    SettingsGroup(stringResource(R.string.news_in_fmt, ltr(v.name))) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { for (p in v.points.take(LATEST)) Point(p) }
        SettingsRow(stringResource(R.string.news_all), stringResource(R.string.news_all_desc), null, chevron = true, onClick = onAll)
    }
}
private const val LATEST = 5

@Composable
internal fun NewsPage() {
    for (v in rememberNews()) SettingsGroup(null) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(stringResource(R.string.version_fmt, ltr(v.name)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            newsDate(v.date).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.xs)) }
            for (p in v.points) Point(p)
        }
    }
}

/**
 * A newer version, said as soon as the app is opened: what it brings, and one button that installs it. "Later" keeps
 * quiet until the next day; Home and Settings go on saying it.
 * @param may nothing is in the way (a picture that fills the screen, the open player)
 */
@Composable
fun UpdateNotice(vm: PlayerViewModel, may: Boolean) {
    val ctx = LocalContext.current; val updates = ctx.container.updates; val st by vm.updateState.collectAsStateWithLifecycle(); val scope = androidx.compose.runtime.rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE) }
    // Asked whenever the app comes to the screen (not more often than the service likes).
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { runCatching { updates.checkIfDue() } } }
    var later by remember { mutableStateOf(prefs.getString("later", null)?.split('|')?.let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }) }
    var going by remember { mutableStateOf(false) }; /** once on the screen it stays until it is answered */ var open by remember { mutableStateOf(false) }
    val s = st; val r = when (s) { is Updates.State.Available -> s.release; is Updates.State.Downloading -> s.release; is Updates.State.Ready -> s.release; is Updates.State.Failed -> s.release.takeIf { going }; else -> null }
    LaunchedEffect(s is Updates.State.Ready) { if (s is Updates.State.Ready) going = false }
    if (r == null) return
    val failed = s as? Updates.State.Failed
    val quiet = later?.let { (v, at) -> v == r.versionName && System.currentTimeMillis() - at in 0 until QUIET_MS } == true
    if (!going && (s !is Updates.State.Available || quiet || !may && !open || Quiet.on)) return
    LaunchedEffect(Unit) { open = true }
    fun hush() { going = false; open = false; val at = System.currentTimeMillis(); later = r.versionName to at; prefs.edit().putString("later", "${r.versionName}|$at").apply() }
    val he = isHebrew(); val news = remember(r, he) { News.inLanguage(r.notes, he).let { all -> News.since(all, BuildConfig.VERSION_NAME).ifEmpty { all.take(1) } } }
    val at = rememberScrollState()
    AlertDialog(
        onDismissRequest = { hush() }, title = { Text(stringResource(R.string.update_banner_fmt, ltr(r.versionName))) },
        text = {
            // (On a TV box the arrows move the text, when there is more of it than fits.)
            Column(Modifier.heightIn(max = 460.dp).then(if (at.maxValue in 1 until Int.MAX_VALUE) Modifier.boxScroll(at) else Modifier).verticalScroll(at), Arrangement.spacedBy(2.dp)) {
                if (s is Updates.State.Downloading) { Text(stringResource(R.string.update_downloading_fmt, (s.fraction * 100).toInt())); LinearProgressIndicator({ s.fraction }, Modifier.fillMaxWidth().padding(vertical = 10.dp), drawStopIndicator = {}) }
                failed?.let { Text(stringResource(R.string.update_not_installed) + " " + stringResource(plainReason(it.message)), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 6.dp)) }
                for (v in news) { if (news.size > 1) Text(stringResource(R.string.version_fmt, ltr(v.name)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)); for (p in v.points) Point(p) }
                if (!going) Text(stringResource(R.string.update_what_happens), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { if (!going || failed != null) Button(colors = mainButton(), onClick = { going = true; scope.launch { vm.installUpdate(r) } }, modifier = Modifier.boxFirst()) { Text(stringResource(if (failed != null) R.string.retry else R.string.update_now_btn)) } },
        dismissButton = { TextButton(onClick = { if (going && failed == null) going = false else hush() }) { Text(stringResource(if (going && failed == null) R.string.update_hide else R.string.update_later)) } },
    )
}
private const val QUIET_MS = 20 * 3600_000L
