package com.israeliradio.app.ui

import androidx.compose.ui.Modifier
import com.israeliradio.app.web.WebStage

/** Something of the app that lies on a channel's picture: a web channel's picture is left out there. */
fun Modifier.overPicture(/** its round corners */ corner: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Hairline): Modifier = WebStage.hole(this, corner)
