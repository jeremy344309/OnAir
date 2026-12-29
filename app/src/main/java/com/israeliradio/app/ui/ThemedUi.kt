package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.israeliradio.app.container
import androidx.compose.ui.graphics.drawscope.translate
import com.israeliradio.app.data.Station
import com.israeliradio.app.ui.theme.LocalOnAirStyle
import com.israeliradio.app.ui.theme.OnAirStyle

// ---------------------------------------------------------------- colours from pictures

/** Colours picked from a cover or logo: [main] (vivid), [second], [third] (darker/muted), [dark] whether it's mostly dark. */
@Immutable
data class ArtColors(val main: Color, val second: Color, val third: Color, val dark: Boolean)

private val artCache = android.util.LruCache<String, ArtColors>(120)

/**
 * The colours of a picture ([model]: a URL, a file or a drawable id, worked out on a background
 * thread), kept in memory. Null while loading, when the picture can't be read, or when not [enabled].
 */
@Composable
fun rememberArtColors(key: String?, enabled: Boolean = true, model: () -> Any?): ArtColors? {
    val ctx = LocalContext.current
    val k = key?.takeIf { enabled }
    // A new key starts from its own cached colours (never the previous picture's).
    val state = remember(k) { androidx.compose.runtime.mutableStateOf(k?.let { artCache.get(it) }) }
    LaunchedEffect(k) {
        if (k == null || state.value != null) return@LaunchedEffect
        state.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val data = model() ?: return@runCatching null
                val bmp = pictureBitmap(ctx, data, 96) ?: return@runCatching null
                val p = androidx.palette.graphics.Palette.from(bmp).maximumColorCount(16).generate()
                fun sw(s: androidx.palette.graphics.Palette.Swatch?) = s?.let { Color(it.rgb) }
                val dominant = sw(p.dominantSwatch) ?: return@runCatching null
                val main = sw(p.vibrantSwatch) ?: sw(p.lightVibrantSwatch) ?: dominant
                val second = sw(p.darkVibrantSwatch) ?: sw(p.mutedSwatch) ?: dominant
                val third = sw(p.darkMutedSwatch) ?: sw(p.mutedSwatch) ?: second
                ArtColors(main, second, third, dominant.luminance() < .4f).also { artCache.put(k, it) }
            }.getOrNull()
        }
    }
    return state.value
}

/** A station's colours, from its logo. */
@Composable
fun rememberStationColors(station: Station?, enabled: Boolean = true): ArtColors? {
    val ctx = LocalContext.current
    return rememberArtColors(station?.let { "st:" + it.id }, enabled && station != null) {
        val st = station ?: return@rememberArtColors null
        ctx.container.logos.cachedFile(st)
            ?: st.logoRes?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) }?.takeIf { it != 0 }
            ?: st.logo
    }
}


/** Readable text on a colour. */
fun onColor(bg: Color): Color = if (bg.luminance() > .5f) Color(0xFF111111) else Color.White

// ---------------------------------------------------------------- frames

/**
 * A look's frame around a card or tile: outline (Studio, Retro, Blocks), an offset "cut-out" shadow
 * (Retro, Blocks) or a neon glow in [glowColor] (Neon). Put it before clip/background.
 */
fun Modifier.themedFrame(style: OnAirStyle, shape: Shape, glowColor: Color? = null): Modifier {
    var m = this
    if (style.hardShadow > 0.dp) {
        val off = style.hardShadow
        val col = style.borderColor
        m = m.drawBehind {
            val outline = shape.createOutline(size, layoutDirection, this)
            val dx = off.toPx() * (if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1)
            translate(dx, off.toPx()) { drawOutline(outline, col) }
        }
    }
    if (style.glow && glowColor != null) {
        m = m.shadow(14.dp, shape, ambientColor = glowColor, spotColor = glowColor, clip = false)
    }
    if (style.border > 0.dp) m = m.border(style.border, if (style.glow && glowColor != null) glowColor else style.borderColor, shape)
    return m
}

/** Section titles: capitals with spacing in Studio and Neon. */
@Composable
fun themedHeader(text: String): String = if (LocalOnAirStyle.current.capsHeaders) text.uppercase() else text
