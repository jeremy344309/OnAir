package com.israeliradio.app.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.Step
import com.israeliradio.app.tv.TvEngine
import com.israeliradio.app.tv.TvProgram
import com.israeliradio.app.tv.TvState
import kotlinx.coroutines.delay

/** What is being tried when the picture stops, in plain words; and what you can do when nothing helped. */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvTrouble(tv: TvEngine, st: TvState, modifier: Modifier = Modifier, buttons: Boolean = true) {
    // A short wait needs no words.
    var late by remember(st.channel?.id, st.step, st.buffering) { mutableStateOf(false) }
    LaunchedEffect(st.channel?.id, st.step, st.buffering) { delay(if (st.step == null) 2_500 else 700); late = true }
    if (st.channel == null || !st.wantsToPlay && !st.gaveUp) return
    val waiting = st.buffering || st.step != null && !st.playing
    if (!waiting && !st.gaveUp) return
    Column(
        modifier.overPicture(20.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = if (late || st.gaveUp) .66f else 0f)).padding(horizontal = 20.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
    ) {
        if (!st.gaveUp) CircularProgressIndicator(Modifier.size(36.dp), color = Color.White, strokeWidth = 3.dp)
        if (st.gaveUp || late) Text(if (st.gaveUp && st.web?.why != null) stringResource(st.web.why) + (if (st.web.code > 0) " (" + ltr("HTTP ${st.web.code}") + ")" else "") else stepText(st.step), color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (st.gaveUp && buttons) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            // The strong button is the one most likely to help: the same link was just tried several times, and a refusal seldom changes.
            // Another link only by your word: after a refusal nothing goes on by itself.
            val acts = listOfNotNull(
                stringResource(R.string.retry) to { tv.retry() }, st.otherLink?.let { o -> stringResource(R.string.try_other_link) to { tv.useSource(o); Unit } }, stringResource(R.string.next_channel) to { tv.zap(1); Unit },
            ).let { l -> if (st.step == Step.REFUSED) l.reversed() else if (st.otherLink != null) listOf(l[1], l[0], l[2]) else l }
            // (Windows 11 has it, and nearly every Windows 10.)
            if (com.israeliradio.app.Here.COMPUTER && st.web?.why == R.string.web_no_webview) { val ctx = LocalContext.current; Button(colors = mainButton(), onClick = { openUrl(ctx, "https://go.microsoft.com/fwlink/p/?LinkId=2124703") }) { Text(stringResource(R.string.get_webview)) } }
            acts.forEachIndexed { i, (word, act) -> if (i == 0) Button(colors = mainButton(), onClick = act, modifier = Modifier.boxFirst()) { Text(word) } else FilledTonalButton(onClick = act) { Text(word) } }
        }
        if (st.gaveUp && buttons && st.otherLink != null) Text(stringResource(R.string.source_note), color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

/** While a web page is building itself the picture's place stays dark: it comes as a picture, not as a page. */
@Composable
internal fun WebCover(st: TvState) { val s = st.web ?: return; if (!s.original && (s.step == com.israeliradio.app.web.WebShow.Step.OPENING || s.step == com.israeliradio.app.web.WebShow.Step.WAITING)) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().overPicture().background(Color.Black)) }

@Composable
fun stepText(s: Step?): String = stringResource(when (s) {
    null -> R.string.tv_loading
    Step.RETRY -> R.string.step_retry; Step.REJOIN -> R.string.step_rejoin; Step.RELOAD -> R.string.step_reload; Step.LOWER -> R.string.step_lower; Step.BACKUP -> R.string.step_backup
    Step.GIVE_UP -> R.string.step_give_up; Step.REFUSED -> R.string.step_refused; Step.WAIT_FOR_INTERNET -> R.string.step_no_internet
})

/** What's on now and next on every channel, renewed as time passes and when the guide changes: one query for every page. */
@Composable
fun rememberNowNext(): Map<String, Pair<TvProgram?, TvProgram?>> {
    val m by LocalContext.current.container.tvGuide.current.collectAsStateWithLifecycle()
    return m
}

/** A clock that ticks every few seconds, for "minutes left" and progress lines. */
@Composable
fun rememberNow(everyMs: Long = 15_000): Long {
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val t by produceState(System.currentTimeMillis()) { life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { value = System.currentTimeMillis(); delay(everyMs) } } }
    return t
}

@Composable
fun minutesLeft(p: TvProgram, now: Long): String = minLeft(p.minutesLeft(now))
/** "14 min left". */
@Composable
fun minLeft(n: Int): String = androidx.compose.ui.res.pluralStringResource(R.plurals.min_left_n, n, n)
