package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { error("no context") }
val LocalConfiguration = compositionLocalOf { Configuration() }
val LocalView = staticCompositionLocalOf { View() }
