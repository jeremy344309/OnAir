package com.israeliradio.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import com.israeliradio.app.data.Station

object MapMarker { fun checkAtStart(c: Context) {}; fun crashedLastTime(c: Context) = false; fun opened(c: Context) {}; fun closed(c: Context) {} }
@Composable
internal fun StationMap(stations: List<Station>, flags: List<MapFlag>, hebrew: Boolean, view: MutableState<String>, onPick: (String) -> Unit, onFlag: (String, List<String>) -> Unit, onEmpty: () -> Unit, onList: (List<String>) -> Unit) {}
