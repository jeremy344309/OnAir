package androidx.media3.common

import android.os.Bundle

object C { const val INDEX_UNSET = -1; const val TIME_UNSET = Long.MIN_VALUE + 1; const val RESULT_END_OF_INPUT = -1 }

class MediaMetadata(val title: CharSequence? = null, val displayTitle: CharSequence? = null, val artist: CharSequence? = null, val subtitle: CharSequence? = null)
class MediaItem private constructor(val mediaId: String, val requestMetadata: RequestMetadata, /** what is opened */ val link: String? = null) {
    class RequestMetadata private constructor(val extras: Bundle?) { class Builder { private var e: Bundle? = null; fun setExtras(b: Bundle?) = apply { e = b }; fun build() = RequestMetadata(e) } }
    class Builder { private var id = ""; private var m = RequestMetadata.Builder().build(); private var u: String? = null; fun setMediaId(s: String) = apply { id = s }; fun setRequestMetadata(r: RequestMetadata) = apply { m = r }; fun setUri(s: String?) = apply { u = s }; fun build() = MediaItem(id, m, u) }
}
class PlaybackException(message: String?, val errorCode: Int) : Exception(message) {
    companion object { const val ERROR_CODE_IO_UNSPECIFIED = 2000; const val ERROR_CODE_IO_NETWORK_CONNECTION_FAILED = 2001; const val ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT = 2002; const val ERROR_CODE_IO_BAD_HTTP_STATUS = 2004; const val ERROR_CODE_IO_FILE_NOT_FOUND = 2005; const val ERROR_CODE_DECODING_FAILED = 4003 }
}
class Timeline(private val n: Int, private val order: List<Int>) {
    val isEmpty: Boolean get() = n == 0
    fun getNextWindowIndex(i: Int, repeat: Int, shuffle: Boolean): Int { if (repeat == Player.REPEAT_MODE_ONE) return i; val at = if (shuffle) order.indexOf(i) else i; if (at < 0) return C.INDEX_UNSET; val next = at + 1; return if (next < n) (if (shuffle) order[next] else next) else if (repeat == Player.REPEAT_MODE_ALL && n > 0) (if (shuffle) order[0] else 0) else C.INDEX_UNSET }
}
/** The radio's player as the screens know it. */
abstract class Player {
    class Events
    interface Listener { fun onEvents(player: Player, events: Events) {} }
    abstract fun addListener(l: Listener); abstract fun removeListener(l: Listener)
    abstract val currentMediaItem: MediaItem?; abstract val mediaItemCount: Int; abstract fun getMediaItemAt(i: Int): MediaItem
    abstract val currentMediaItemIndex: Int; abstract val nextMediaItemIndex: Int; abstract val previousMediaItemIndex: Int
    abstract val mediaMetadata: MediaMetadata; abstract val currentTimeline: Timeline
    abstract val isPlaying: Boolean; abstract var playWhenReady: Boolean; abstract val playbackState: Int; abstract val playerError: PlaybackException?
    abstract var shuffleModeEnabled: Boolean; abstract var repeatMode: Int
    abstract val currentPosition: Long; abstract val duration: Long
    abstract fun setMediaItems(items: List<MediaItem>, start: Int, at: Long)
    fun setMediaItem(i: MediaItem) = setMediaItems(listOf(i), 0, C.TIME_UNSET)
    abstract fun clearMediaItems(); abstract fun prepare(); abstract fun stop()
    fun play() { playWhenReady = true }; fun pause() { playWhenReady = false }
    abstract fun seekTo(ms: Long); abstract fun seekTo(i: Int, ms: Long); fun seekToDefaultPosition(i: Int) = seekTo(i, C.TIME_UNSET)
    abstract fun seekToNextMediaItem(); abstract fun seekToPreviousMediaItem(); abstract fun setPlaybackSpeed(s: Float)
    fun hasNextMediaItem() = nextMediaItemIndex != C.INDEX_UNSET; fun hasPreviousMediaItem() = previousMediaItemIndex != C.INDEX_UNSET
    companion object { const val STATE_IDLE = 1; const val STATE_BUFFERING = 2; const val STATE_READY = 3; const val STATE_ENDED = 4; const val REPEAT_MODE_OFF = 0; const val REPEAT_MODE_ONE = 1; const val REPEAT_MODE_ALL = 2 }
}
