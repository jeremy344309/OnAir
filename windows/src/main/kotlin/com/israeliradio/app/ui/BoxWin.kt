package com.israeliradio.app.ui

import androidx.compose.runtime.Composable
import com.israeliradio.app.data.Station
import com.israeliradio.app.tv.TvChannel

/** (A TV box's guide: named by the shared code, never shown here.) */
@Composable
internal fun BoxGuide(tv: Boolean, compact: Boolean, channels: List<TvChannel>, onTv: (TvChannel) -> Unit, onRadio: (Station) -> Unit, onHold: (TvChannel) -> Unit) {}
