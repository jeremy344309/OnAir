package com.israeliradio.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.israeliradio.app.ui.MainScreen
import com.israeliradio.app.ui.PlayerViewModel
import com.israeliradio.app.ui.RadioTheme

class MainActivity : AppCompatActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            RadioTheme { MainScreen(vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from "allow installing updates": carry on with the update that was waiting.
        runCatching { container.updates.resumeIfWaiting() }
    }
}
