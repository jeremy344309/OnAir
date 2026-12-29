package com.israeliradio.app.win

import com.israeliradio.app.AppContainer
import com.israeliradio.app.Diag
import com.israeliradio.app.data.LocalFiles
import com.israeliradio.app.playback.isHebrewUi
import com.israeliradio.app.ui.PlayerViewModel
import dev.nucleusframework.media.control.MediaControlEvent
import dev.nucleusframework.media.control.MediaControlService
import dev.nucleusframework.media.control.MediaMetadata
import dev.nucleusframework.media.control.MediaPlaybackState
import dev.nucleusframework.media.control.MediaPlaybackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The media keys of the keyboard and of headphones, and what plays on Windows' own volume panel and lock screen. */
class NowKeys(private val c: AppContainer, private val vm: PlayerViewModel, private val player: RadioPlayer, scope: CoroutineScope) {
    private data class Shown(val title: String?, val artist: String?, val album: String?, val cover: String?, val length: Long?, val plays: Boolean, val there: Boolean)
    private var attached = false
    init {
        scope.launch { WinPrefs.mediaKeys.collectLatest { on ->
            if (!on || !Windows.here) { if (attached) runCatching { MediaControlService.detach() }; attached = false; return@collectLatest }
            val works = runCatching { MediaControlService.configure("org.mpris.MediaPlayer2.onair", "OnAir"); MediaControlService.attach(::press); attached = true; MediaControlService.isAvailable() }.onFailure { Diag.log("keys", "media keys: $it") }.getOrDefault(false)
            Diag.log("keys", "media keys: ${if (works) "ready" else "not here"}"); if (!works) return@collectLatest
            combine(vm.ui, vm.nowPlaying, c.tv.state) { p, n, tv ->
                val ch = tv.channel; val st = p.station; val song = n?.takeIf { it.stationId == st?.id }?.song
                if (ch != null && !p.wantsToPlay) Shown(ch.displayName(isHebrewUi(player.context)), "OnAir", null, ch.logo?.takeIf { it.startsWith("http") }, null, tv.wantsToPlay, true)
                else Shown(p.title, p.subtitle, song?.album, song?.artworkUrl ?: st?.logo?.takeIf { it.startsWith("http") }, player.duration.takeIf { it > 0 && st?.kind == LocalFiles.KIND }, p.wantsToPlay, st != null)
            }.distinctUntilChanged().collect { s -> runCatching {
                if (s.there) MediaControlService.setMetadata(MediaMetadata(s.title, s.artist, s.album, s.cover, s.length))
                MediaControlService.setPlaybackState(MediaPlaybackState(if (!s.there) MediaPlaybackStatus.STOPPED else if (s.plays) MediaPlaybackStatus.PLAYING else MediaPlaybackStatus.PAUSED, s.length?.let { player.currentPosition }))
            }.onFailure { Diag.log("keys", "what plays: ${it.javaClass.simpleName}") } }
        } }
    }
    private val onTv get() = c.tv.state.value.channel != null && !vm.ui.value.wantsToPlay
    private fun press(e: MediaControlEvent) {
        Diag.log("keys", e.javaClass.simpleName); val tv = c.tv; val tvOn = onTv
        when (e) {
            is MediaControlEvent.Play -> if (tvOn) tv.resume() else if (!vm.ui.value.wantsToPlay) vm.togglePlay()
            is MediaControlEvent.Pause, is MediaControlEvent.Stop -> if (tvOn) tv.pause() else if (vm.ui.value.wantsToPlay) vm.togglePlay()
            is MediaControlEvent.Toggle -> if (tvOn) tv.togglePlay() else vm.togglePlay()
            is MediaControlEvent.Next -> if (tvOn) tv.zap(1) else vm.next()
            is MediaControlEvent.Previous -> if (tvOn) tv.zap(-1) else vm.previous()
            is MediaControlEvent.SeekBy -> if (!tvOn) vm.seekBy(e.offsetMs)
            is MediaControlEvent.SetPosition -> if (!tvOn) vm.seekTo(e.positionMs)
            else -> Unit
        }
    }
    fun end() { if (attached) runCatching { MediaControlService.detach() } }
}
