package com.israeliradio.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.israeliradio.app.ui.MainScreen
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.RadioTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val LIGHT_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : AppCompatActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val theme by vm.theme.collectAsStateWithLifecycle()
            val look by vm.look.collectAsStateWithLifecycle()
            // The bars' icons follow the app's own look and Light/Dark choice, not just the phone's mode.
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = com.israeliradio.app.ui.theme.Look.of(look).isDark(when (theme) { "LIGHT" -> false; "DARK" -> true; else -> systemDark })
            androidx.compose.runtime.LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = androidx.activity.SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
            }
            RadioTheme(theme, look) { MainScreen(vm) }
        }
        if (savedInstanceState == null) playFrom(intent)
    }

    /** A favorite chosen from a long press on the app's icon. */
    private fun playFrom(i: android.content.Intent?) {
        if (i?.action != com.israeliradio.app.playback.AppShortcuts.ACTION_PLAY) return
        val id = i.getStringExtra(com.israeliradio.app.playback.AppShortcuts.EXTRA_STATION) ?: return
        i.action = null // not again after turning the phone
        vm.playById(id)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        playFrom(intent)
    }

    override fun onStart() {
        super.onStart()
        container.updates.foreground = true
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        container.updates.foreground = false
        // The screen lets go of a paused player when the app is in the background, so the player
        // can close after a long pause (Settings) instead of being held open by the screen.
        if (!isChangingConfigurations) vm.onBackground()
    }

    override fun onResume() {
        super.onResume()
        // Back from "allow installing updates": carry on with the update that was waiting.
        runCatching { container.updates.resumeIfWaiting() }
    }
}
