package androidx.appcompat.app

import androidx.core.os.LocaleListCompat

/** The app's own language; the window follows [now]. */
object AppCompatDelegate {
    val now = kotlinx.coroutines.flow.MutableStateFlow(LocaleListCompat.getEmptyLocaleList())
    fun getApplicationLocales(): LocaleListCompat = now.value
    fun setApplicationLocales(l: LocaleListCompat) { now.value = l }
}
