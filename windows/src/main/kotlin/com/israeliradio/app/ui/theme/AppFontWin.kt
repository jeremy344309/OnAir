package com.israeliradio.app.ui.theme

import android.content.res.Resources
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font as fileFont

/** One of the typefaces that come with the app. */
internal fun appFont(res: Int, weight: FontWeight, settings: FontVariation.Settings? = null): Font =
    if (settings == null) fileFont("own$res-${weight.weight}", Resources.bytes(res), weight, FontStyle.Normal) else fileFont("own$res-${weight.weight}", Resources.bytes(res), weight, FontStyle.Normal, settings)
