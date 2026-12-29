package androidx.compose.ui.text.font

import android.content.res.Resources
import androidx.compose.ui.text.platform.Font as fileFont

/** A typeface that comes with the app. */
fun Font(resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    fileFont("res$resId-${weight.weight}", Resources.bytes(resId), weight, style, variationSettings)
