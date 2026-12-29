package androidx.compose.material3

import android.content.Context

/** Windows' own accent color, where Android has the wallpaper's. */
object Accent { @Volatile var dark: ColorScheme? = null; @Volatile var light: ColorScheme? = null }
fun dynamicDarkColorScheme(c: Context): ColorScheme = Accent.dark ?: darkColorScheme()
fun dynamicLightColorScheme(c: Context): ColorScheme = Accent.light ?: lightColorScheme()
