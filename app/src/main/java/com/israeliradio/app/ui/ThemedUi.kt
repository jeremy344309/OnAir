package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import coil3.request.allowHardware
import coil3.toBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.container
import androidx.compose.ui.graphics.drawscope.translate
import com.israeliradio.app.data.Station
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.ui.theme.LocalOnAirStyle
import com.israeliradio.app.ui.theme.Look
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
                val req = coil3.request.ImageRequest.Builder(ctx).data(data).size(96).allowHardware(false).build()
                val img = (coil3.SingletonImageLoader.get(ctx).execute(req) as? coil3.request.SuccessResult)?.image ?: return@runCatching null
                val bmp = img.toBitmap()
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

// ---------------------------------------------------------------- Home's now-playing card

/** The station or song playing now, large, at the top of Home (replaces the small bar there). */
@Composable
fun NowPlayingHero(
    vm: PlayerViewModel,
    player: PlayerUi,
    song: SongInfo?,
    host: String?,
    programImage: String?,
    onOpen: () -> Unit,
) {
    val style = LocalOnAirStyle.current
    val station = player.station ?: return
    val wantsColors = style.look == Look.NIGHT || style.look == Look.DAY
    val art = rememberArtColors(song?.artworkUrl, wantsColors) { song?.artworkUrl }
    val stColors = rememberStationColors(station, wantsColors)
    val cs = MaterialTheme.colorScheme
    val shape: Shape = if (style.corner == 0.dp) RoundedCornerShape(2.dp) else RoundedCornerShape(style.corner)
    // The card's colour: the song's cover, else the station's logo (Night, Day); the look's own otherwise.
    val dyn = art ?: stColors
    val brush: Brush = when {
        style.look == Look.STUDIO -> SolidColor(cs.surface)
        style.look == Look.WALLPAPER -> SolidColor(cs.primaryContainer)
        (style.look == Look.NIGHT || style.look == Look.DAY) && dyn != null ->
            Brush.linearGradient(listOf(dyn.second, dyn.third, if (style.dark) Color(0xFF24163F) else dyn.main))
        else -> style.heroBrush ?: SolidColor(cs.primaryContainer)
    }
    val onCard = when (style.look) {
        Look.WALLPAPER -> cs.onPrimaryContainer
        Look.STUDIO -> cs.onSurface
        else -> style.onHero.takeIf { it != Color.Unspecified } ?: Color.White
    }
    val accent = when (style.look) {
        Look.NIGHT -> Color(0xFFFFD45C); Look.RETRO -> Color(0xFFE3A72F); Look.NEON -> cs.primary
        Look.SEA -> Color(0xFFD9663F); Look.BLOCKS -> Color(0xFFFFD400); Look.STUDIO -> cs.onSurface
        Look.DAY -> Color.White; Look.WALLPAPER -> cs.primary
    }
    val onAccent = if (style.look == Look.DAY) Color(0xFFC23A4A) else onColor(accent)
    val glow = if (style.glow) cs.primary else null
    val desc = listOfNotNull(station.displayName(isHebrew()), player.title, player.subtitle).joinToString(", ")

    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .themedFrame(style, shape, glow)
            .then(if (style.look == Look.STUDIO) Modifier else Modifier.shadow(if (style.dark || style.hardShadow > 0.dp) 0.dp else 10.dp, shape))
            .clip(shape).background(brush)
            .then(if (style.look == Look.STUDIO) Modifier.border(1.5.dp, cs.onSurface, shape) else Modifier)
            .clickable(onClickLabel = stringResource(R.string.open_player), onClick = onOpen)
            .semantics(mergeDescendants = false) { contentDescription = desc },
    ) {
        Column(Modifier.padding(16.dp)) {
            if (style.look == Look.RETRO) { RetroDial(); Spacer(Modifier.height(12.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val artShape = if (style.look == Look.SEA) CircleShape else RoundedCornerShape(if (style.corner == 0.dp) 0.dp else 18.dp)
                Box(Modifier.size(96.dp).then(if (style.border > 0.dp && style.look != Look.STUDIO) Modifier.border(style.border, style.borderColor, artShape) else Modifier).clip(artShape)) {
                    SongArt(song, station, 96.dp, corner = 0.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (player.wantsToPlay) { Equalizer(accent); Spacer(Modifier.width(6.dp)) }
                        Text(
                            station.displayName(isHebrew()).let { if (style.capsHeaders || style.look == Look.NIGHT) it.uppercase() else it },
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                            color = if (style.look == Look.STUDIO || style.look == Look.WALLPAPER) cs.onSurfaceVariant else accent.takeIf { style.look != Look.DAY } ?: onCard.copy(alpha = .9f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        player.title ?: "", style = MaterialTheme.typography.headlineSmall, color = onCard,
                        fontWeight = if (style.look == Look.RETRO || style.look == Look.BLOCKS) FontWeight.Normal else FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    val sub = player.error ?: if (player.buffering) stringResource(R.string.buffering) else player.subtitle
                    if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = onCard.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (host != null) HostChip(vm, host, programImage, onCard)
                }
                val btnShape = if (style.look == Look.STUDIO || style.look == Look.BLOCKS) RoundedCornerShape(if (style.look == Look.BLOCKS) 16.dp else 0.dp) else CircleShape
                Box(
                    Modifier.size(60.dp).themedFrame(style, btnShape, glow).clip(btnShape)
                        .background(if (style.look == Look.NEON) accent.copy(alpha = .15f) else accent)
                        .then(if (style.look == Look.NEON) Modifier.border(2.dp, accent, btnShape) else Modifier)
                        .clickable(onClick = vm::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (player.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(if (player.wantsToPlay) R.string.pause else R.string.play),
                        tint = if (style.look == Look.NEON) accent else onAccent, modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

/** "On air · name" with the host's photo (or the show's picture) on Home's card. */
@Composable
private fun HostChip(vm: PlayerViewModel, host: String, programImage: String?, on: Color) {
    val people by produceState(emptyList<com.israeliradio.app.songinfo.SongPerson>(), host) { value = runCatching { vm.hosts(host) }.getOrDefault(emptyList()) }
    val photo = people.firstNotNullOfOrNull { it.info?.imageUrl } ?: programImage
    Row(
        Modifier.clip(RoundedCornerShape(22.dp)).background(on.copy(alpha = .12f)).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (photo != null) {
            coil3.compose.AsyncImage(photo, null, Modifier.size(30.dp).clip(CircleShape).background(on.copy(alpha = .2f)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Spacer(Modifier.width(8.dp))
        } else Spacer(Modifier.width(8.dp))
        Column {
            Text(stringResource(R.string.on_air_label), style = MaterialTheme.typography.labelSmall, color = on.copy(alpha = .75f))
            Text(host, style = MaterialTheme.typography.labelLarge, color = on, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Retro's tuning scale with a needle (decoration). */
@Composable
private fun RetroDial() {
    val ink = Color(0xFF3B2618)
    Box(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFF1D58A))
            .border(3.dp, ink, RoundedCornerShape(10.dp))
            .drawWithContent {
                drawContent()
                val y0 = size.height * .55f
                var x = 12.dp.toPx()
                var i = 0
                while (x < size.width - 12.dp.toPx()) {
                    val h = if (i % 5 == 0) size.height * .35f else size.height * .2f
                    drawLine(ink, Offset(x, y0), Offset(x, y0 + h), strokeWidth = 2f)
                    x += 9.dp.toPx(); i++
                }
                val nx = size.width * .36f
                drawLine(Color(0xFFC7522A), Offset(nx, 5.dp.toPx()), Offset(nx, size.height - 5.dp.toPx()), strokeWidth = 4.dp.toPx())
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("88", "92", "96", "100", "104", "108").forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = ink, fontWeight = FontWeight.Bold) }
        }
    }
}
