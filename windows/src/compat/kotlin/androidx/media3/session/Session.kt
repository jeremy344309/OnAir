package androidx.media3.session

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import com.google.common.util.concurrent.ListenableFuture

class SessionToken(c: Context, n: ComponentName)
/** The screens' hold on the radio's player. On a computer both live in the same program: it is the player itself. */
abstract class MediaController : Player() {
    interface Listener { fun onDisconnected(controller: MediaController) {} }
    val isConnected: Boolean get() = true
    fun release() {}
    class Builder(private val c: Context, t: SessionToken) { fun setListener(l: Listener) = this; fun buildAsync(): ListenableFuture<MediaController> = ListenableFuture(provider(c)) }
    companion object { lateinit var provider: (Context) -> MediaController; fun releaseFuture(f: ListenableFuture<MediaController>) {} }
}
