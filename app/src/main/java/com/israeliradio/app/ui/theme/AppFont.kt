package com.israeliradio.app.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** One of the typefaces that come with the app. (In a place of its own: a computer reads them differently.) */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal fun appFont(res: Int, weight: FontWeight, settings: FontVariation.Settings? = null): Font = if (settings == null) Font(res, weight) else Font(res, weight, variationSettings = settings)
