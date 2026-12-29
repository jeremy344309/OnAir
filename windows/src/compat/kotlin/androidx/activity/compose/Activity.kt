package androidx.activity.compose

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** Who listens to "back" (Esc, Alt+Left, the mouse's side button): the one that came last goes first. */
class BackStack {
    private class Entry(val on: () -> Boolean, val go: () -> Unit)
    private val all = ArrayList<Any>()
    internal fun add(on: () -> Boolean, go: () -> Unit): Any = Entry(on, go).also { all += it }
    internal fun remove(k: Any) { all -= k }
    fun back(): Boolean { val e = all.lastOrNull { (it as Entry).on() } as Entry? ?: return false; e.go(); return true }
    val canGo: Boolean get() = all.any { (it as Entry).on() }
}
val LocalBackStack = compositionLocalOf { BackStack() }

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val stack = LocalBackStack.current; val on by rememberUpdatedState(enabled); val go by rememberUpdatedState(onBack)
    DisposableEffect(stack) { val k = stack.add({ on }) { go() }; onDispose { stack.remove(k) } }
}
class BackEventCompat(val progress: Float = 0f)
@Composable
fun PredictiveBackHandler(enabled: Boolean = true, onBack: suspend (Flow<BackEventCompat>) -> Unit) { val s = rememberCoroutineScope(); BackHandler(enabled) { s.launch { onBack(emptyFlow()) } } }

object LocalActivity { val current: Activity? @Composable get() = null }

class ManagedActivityResultLauncher<I, O>(private val ask: (I) -> Unit) { fun launch(input: I) = ask(input) }
@Composable
fun <I, O> rememberLauncherForActivityResult(contract: androidx.activity.result.contract.ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> {
    val done by rememberUpdatedState(onResult)
    return remember(contract::class) { ManagedActivityResultLauncher { i -> contract.ask(i) { done(it) } } }
}
