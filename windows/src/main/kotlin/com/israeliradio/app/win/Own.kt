package com.israeliradio.app.win

import com.israeliradio.app.BuildConfig

/** What this program calls itself on the computer. The test app has names of its own everywhere, so it stands beside the real one and touches nothing of it. */
object Own {
    val NAME = if (BuildConfig.TRIAL) "OnAir TEST" else "OnAir"
    /** For Windows' taskbar and media keys. */
    val ID = if (BuildConfig.TRIAL) "OnAir.Test" else "OnAir.Player"
}
