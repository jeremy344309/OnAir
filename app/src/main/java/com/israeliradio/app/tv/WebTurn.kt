package com.israeliradio.app.tv

import com.israeliradio.app.Diag
import com.israeliradio.app.web.WebEvents
import com.israeliradio.app.web.WebPane
import com.israeliradio.app.web.WebPlayer
import com.israeliradio.app.web.WebShow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A channel's link that is a web page: this part of the TV player is the same on every device. It says how the page is
 * doing in the words the TV pages know ([TvState]), so a web channel looks and behaves like any other.
 * @param came its picture is there for the first time
 * @param doubt a link that was only taken for a page has no player: true when another link has its turn now
 * @param ended the page can't be shown: the channel's next link has its turn, or that was the last one
 */
class WebTurn(private val scope: CoroutineScope, script: () -> String, browser: (WebEvents) -> WebPane, private val state: MutableStateFlow<TvState>, private val info: MutableStateFlow<TvStreamInfo?>, private val came: () -> Unit, private val doubt: () -> Boolean, private val ended: () -> Unit) {
    private var used = false
    val player by lazy { used = true; WebPlayer(scope, script(), browser) }
    private var guessed = false; private var job: Job? = null; private var openedAt = 0L; private var shownAt = 0L
    val on: Boolean get() = job != null
    /** Its picture has been there since it was opened. */
    val shown: Boolean get() = shownAt > 0
    /** How long the picture has been there, in seconds. */
    val shownFor: Long get() = if (shownAt == 0L) 0 else (System.currentTimeMillis() - shownAt) / 1000

    fun open(s: TvSource, muted: Boolean, volume: Float = 1f) {
        val page = s.web ?: return; close(); player; openedAt = System.currentTimeMillis(); shownAt = 0
        // (Its website stays out of every report, whoever wrote it down.)
        Diag.webWords = (listOf(TvGuide.hostOf(s.url)) + Diag.webWords).distinct().take(1_001)
        player.volume(volume); player.open(s.url, page, muted); guessed = page.guessed; listen()
    }
    /** The app's own test film. */
    fun openSample(film: ByteArray) { close(); openedAt = System.currentTimeMillis(); shownAt = 0; player.openSample(film, false); guessed = false; listen() }
    // (Known before it begins: a page that fails at once ends it from inside.)
    private fun listen() { val j = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { player.state.collect(::said) }; job = j; j.start() }

    private fun said(w: WebShow) {
        val was = state.value; if (was.channel == null) return
        val shown = w.step == WebShow.Step.SHOWN; val waits = w.step == WebShow.Step.OPENING || w.step == WebShow.Step.WAITING || w.step == WebShow.Step.RECONNECTING
        if (shown && shownAt == 0L) { shownAt = System.currentTimeMillis(); if (!w.original) came(); Diag.log("tv", "a web channel: ${if (w.original) "shown as its website shows it" else "first picture"} after ${(shownAt - openedAt) / 100 / 10.0} s") }
        if (w.step == WebShow.Step.FAILED) { if (was.web?.step != WebShow.Step.FAILED) Diag.log("tv", "a web channel: couldn't be shown${if (w.code > 0) " (HTTP ${w.code})" else ""}"); state.update { it.copy(web = w, playing = false, buffering = false) }; info.value = info.value?.copy(health = TvStreamInfo.Health.STOPPED, reason = TvStreamInfo.Reason.GAVE_UP); job?.cancel(); job = null; ended(); return }
        if (guessed && w.original && w.byItself) { guessed = false; if (doubt()) return }
        state.update { it.copy(web = w, playing = shown, buffering = waits, picture = it.picture || shown, wantsToPlay = w.step != WebShow.Step.PAUSED && (it.wantsToPlay || shown), videoWidth = w.width, videoHeight = w.height, step = if (it.step == Step.BACKUP && !shown) it.step else null) }
        val c = was.channel
        info.value = TvStreamInfo(width = w.width.takeIf { it > 0 }, height = w.height.takeIf { it > 0 }, source = was.source + 1, sources = c.sources.size, web = true,
            health = if (shown) TvStreamInfo.Health.STEADY else if (waits) TvStreamInfo.Health.CATCHING_UP else TvStreamInfo.Health.STOPPED,
            reason = if (shown) null else if (waits) TvStreamInfo.Reason.LOADING else if (w.step == WebShow.Step.PAUSED) TvStreamInfo.Reason.PAUSED else null)
    }

    fun close() { if (!used) return; job?.cancel(); job = null; player.close(); shownAt = 0 }
}
