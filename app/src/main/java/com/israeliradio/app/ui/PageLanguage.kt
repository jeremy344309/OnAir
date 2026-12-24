package com.israeliradio.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/**
 * Shows [content] completely in one language: its texts, its layout direction and the start of its
 * lines. The pages about a song follow the song's language, which can differ from the app's; mixing
 * the two put full stops at the wrong end and turned "95 BPM" around.
 *
 * Bottom sheets start their own window with the app's language again, so call this inside them too.
 */
@Composable
fun PageLanguage(hebrew: Boolean, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val config = LocalConfiguration.current
    val local = remember(base, config, hebrew) {
        val c = Configuration(config).apply { val l = Locale(if (hebrew) "iw" else "en"); setLocale(l); setLayoutDirection(l) }
        c to LanguageContext(base, base.createConfigurationContext(c).resources)
    }
    CompositionLocalProvider(
        LocalConfiguration provides local.first,
        LocalContext provides local.second,
        LocalLayoutDirection provides if (hebrew) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

/** The same screen (so sheets and links keep working) with texts from another language. */
private class LanguageContext(base: Context, private val res: Resources) : ContextWrapper(base) {
    override fun getResources(): Resources = res
}

/** Always left to right, inside a Hebrew line too: "95 BPM", chords, times. */
fun ltr(s: String) = "\u2066$s\u2069"

/** Keeps a name in its own direction inside a sentence of another language: "Next: …". */
fun own(s: String) = "\u2068$s\u2069"

/** Follows its own first letter: a Hebrew show name in the English app, an English file name in the Hebrew app. */
fun TextStyle.byContent(): TextStyle = copy(textDirection = TextDirection.Content)

/** The same, but it stays beside the hour in front of it instead of going to the far side of the screen. */
@androidx.compose.runtime.Composable
fun TextStyle.besideTime(): TextStyle = copy(textDirection = TextDirection.Content, textAlign = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) androidx.compose.ui.text.style.TextAlign.Right else androidx.compose.ui.text.style.TextAlign.Left)
