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

class MainActivity : AppCompatActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val theme by vm.theme.collectAsStateWithLifecycle()
            RadioTheme(theme) { MainScreen(vm) }
        }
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
