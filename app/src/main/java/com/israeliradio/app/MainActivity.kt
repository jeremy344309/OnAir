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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val LIGHT_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : AppCompatActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        container.wake()
        if (container.isTvBox) setContent { com.israeliradio.app.ui.BoxTheme { com.israeliradio.app.ui.CheckHost(vm) { com.israeliradio.app.ui.BoxMain(vm) } } }
        else setContent {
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
            RadioTheme(theme, look) { com.israeliradio.app.ui.CheckHost(vm) { MainScreen(vm) } }
        }
        if (savedInstanceState == null) playFrom(intent)
        vm.pip = { enterPip() }
        // Android 12 and newer opens the mini window by itself when you go to the home screen.
        if (android.os.Build.VERSION.SDK_INT >= 31 && vm.canPip) lifecycleScope.launch {
            combine(container.tv.state, container.tvChannels.prefs, container.deviceCheck.progress) { s, p, _ -> Triple(pipWanted(s, p.autoPip), s.videoWidth, s.videoHeight) }.distinctUntilChanged().collect { (on, _, _) ->
                runCatching { setPictureInPictureParams(pipParams().setAutoEnterEnabled(on).build()) }
            }
        }
    }

    private fun pipWanted(s: com.israeliradio.app.tv.TvState, auto: Boolean) = auto && !container.deviceCheck.running && s.channel != null && s.wantsToPlay && s.picture && !s.soundOnly && !container.isTvBox

    private fun pipParams() = android.app.PictureInPictureParams.Builder().apply {
        val s = container.tv.state.value
        val shape = if (s.videoWidth > 0 && s.videoHeight > 0) s.videoWidth.toFloat() / s.videoHeight else 16f / 9f
        // (Android takes shapes between 1:2.39 and 2.39:1.)
        setAspectRatio(android.util.Rational((shape.coerceIn(.42f, 2.38f) * 1000).toInt(), 1000))
    }

    private fun enterPip() { if (vm.canPip) runCatching { enterPictureInPictureMode(pipParams().build()) }.onFailure { Diag.log("tv", "mini window: ${it.javaClass.simpleName}") } }

    /** A TV box: the remote's own keys (channel up, numbers, guide …) go to the screen before the buttons on it. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = checking(event) ?: 
        (container.isTvBox && !(typing() && com.israeliradio.app.ui.isDigitKey(event.keyCode)) && vm.boxKeys.dispatch(event)) || super.dispatchKeyEvent(event)
    /** While the device is tested only the test presses keys; Back on the remote ends it. */
    private fun checking(e: android.view.KeyEvent): Boolean? {
        val check = container.deviceCheck; if (!check.running || check.walker.pressing || !container.isTvBox) return null
        if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK && e.action == android.view.KeyEvent.ACTION_UP) check.stop()
        return true
    }
    /** … and a finger reaches only the bar that says so. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val check = container.deviceCheck
        if (!check.running) return super.dispatchTouchEvent(ev)
        if (ev.y > check.barBottom) return true
        // (While a picture is taken the bar steps aside for a moment: a finger on its button still means "Stop".)
        if (!check.shooting.value) return super.dispatchTouchEvent(ev)
        val rtl = resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP && (if (rtl) ev.x < window.decorView.width * .3f else ev.x > window.decorView.width * .7f)) check.stop()
        return true
    }
    /** A text field is in use: number keys are for it, not for changing the channel. */
    private fun typing(): Boolean = runCatching { currentFocus?.onCheckIsTextEditor() == true }.getOrDefault(false)

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT < 31 && pipWanted(container.tv.state.value, container.tvChannels.prefs.value.autoPip)) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPip.value = isInPictureInPictureMode
        // Closed by its X (not opened to full size): the activity is stopped already.
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) container.tv.dismissed()
    }

    /** A favorite chosen from a long press on the app's icon. */
    private fun playFrom(i: android.content.Intent?) {
        if (i?.action == com.israeliradio.app.tv.TvEngine.ACTION_TV) { i.action = null; vm.openTv(); return }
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

    override fun onDestroy() { if (container.deviceCheck.activity === this) container.deviceCheck.activity = null; super.onDestroy() }

    override fun onStart() {
        super.onStart()
        container.deviceCheck.activity = this
        container.updates.foreground = true; container.tvTest.awaySince = 0
        container.tvChannels.shownIn(resources.configuration.locales[0].language.let { it == "he" || it == "iw" })
        vm.onForeground()
        container.tv.onForeground()
        // (After the first screen: once a day, newer copies of lists from a link.)
        container.appScope.launch { kotlinx.coroutines.delay(6_000); runCatching { container.lookForNewerLists() } }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) container.deviceCheck.left()
        container.updates.foreground = false
        // The screen lets go of a paused player when the app is in the background, so the player
        // can close after a long pause (Settings) instead of being held open by the screen.
        if (!isChangingConfigurations) { container.tvTest.awaySince = System.currentTimeMillis(); vm.onBackground(); container.tv.onBackground(container.isTvBox) }
    }

    override fun onResume() {
        super.onResume()
        // Back from "allow installing updates": carry on with the update that was waiting.
        runCatching { container.updates.resumeIfWaiting() }
    }
}
