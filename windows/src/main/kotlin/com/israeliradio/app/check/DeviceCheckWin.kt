package com.israeliradio.app.check

import android.content.Context
import com.israeliradio.app.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow

/** The phone's "Test this device" walks through a phone's screens; here only the parts others look at. */
class DeviceCheck(context: Context, c: AppContainer) { val shooting = MutableStateFlow(false); val open = MutableStateFlow(false); val running = false; fun left() {} }
