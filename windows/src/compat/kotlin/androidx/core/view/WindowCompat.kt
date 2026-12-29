package androidx.core.view

import android.view.View
import android.view.Window

object WindowInsetsCompat { object Type { fun systemBars() = 0 } }
class WindowInsetsControllerCompat { fun hide(t: Int) {}; fun show(t: Int) {}; var systemBarsBehavior = 0; companion object { const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2; const val BEHAVIOR_DEFAULT = 1 } }
object WindowCompat { fun getInsetsController(w: Window, v: View): WindowInsetsControllerCompat = WindowInsetsControllerCompat() }
