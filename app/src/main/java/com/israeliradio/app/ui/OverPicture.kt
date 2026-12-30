package com.israeliradio.app.ui

import androidx.compose.ui.Modifier

/** Something of the app that lies on a channel's picture. (On a computer a web channel's picture is left out there; a phone draws one over the other.) */
fun Modifier.overPicture(/** its round corners */ corner: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Hairline): Modifier = this
