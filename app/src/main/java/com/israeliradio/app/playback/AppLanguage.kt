package com.israeliradio.app.playback

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/**
 * The language chosen inside the app. On Android 13+ the system applies it everywhere; on
 * Android 8–12 it only reaches the app's screens, so the player service, the car and the widget
 * read it from here and wrap their context with it.
 */
object AppLanguage {
    private const val PREFS = "ui"
    private const val KEY = "app_lang"

    fun save(context: Context, tag: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
    }

    /** "" = follow the phone. */
    fun saved(context: Context): String =
        runCatching { context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: "" }.getOrDefault("")

    /** [base] with the app's language applied (only needed before Android 13). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = runCatching { base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: "" }.getOrDefault("")
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }
}
