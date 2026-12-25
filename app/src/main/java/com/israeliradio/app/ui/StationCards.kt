package com.israeliradio.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.israeliradio.app.R
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.flagEmoji

/** Header above a Home/Browse row: bold title, optional subtitle and "See all". */
@Composable
fun RowHeader(title: String, subtitle: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = com.israeliradio.app.ui.theme.Spacing.side, end = 8.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val st = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
            val look = st.look
            if (st.capsHeaders) {
                // Studio and Neon: small capitals with spacing.
                Text(
                    title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp),
                    color = if (look == com.israeliradio.app.ui.theme.Look.NEON) androidx.compose.ui.graphics.Color(0xFFFF2BD6) else MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = st.display, fontSize = 19.sp, lineHeight = 26.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (look == com.israeliradio.app.ui.theme.Look.RETRO || look == com.israeliradio.app.ui.theme.Look.BLOCKS) FontWeight.Normal else FontWeight.Bold,
                )
            }
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** Short line under a station card: flag and first genre, or its bitrate. */
fun cardLine(st: Station): String = buildList {
    st.countryCode?.let { add(flagEmoji(it)) }
    val tag = st.tags.firstOrNull { it.length in 2..18 && !it.contains("kbps") }
    when {
        tag != null -> add(tag.replaceFirstChar { it.uppercase() })
        st.bitrate > 0 -> add("${st.bitrate} kbps")
    }
}.joinToString(" ")

/** A square station card (logo, name, one line), long-press to add or remove from favorites. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StationCard(
    station: Station,
    isCurrent: Boolean,
    playing: Boolean,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    size: Dp = 116.dp,
    extraMenu: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val hebrew = isHebrew()
    val playLabel = stringResource(R.string.play)
    val moreLabel = stringResource(R.string.more_options)
    val favLabel = stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite)
    val line0 = cardLine(station)
    val tileSemantics = Modifier.semantics {
        contentDescription = listOfNotNull(station.displayName(hebrew), line0.takeIf { it.isNotBlank() }).joinToString(", ")
        customActions = listOf(CustomAccessibilityAction(favLabel) { onToggleFavorite(); true })
    }
    // Each look's tile shape and frame (circles in Retro, outlines and cut-out shadows in Studio/Retro/Blocks).
    val look = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val tileShape: androidx.compose.ui.graphics.Shape = when {
        look.tiles == com.israeliradio.app.ui.theme.TileStyle.ROUND -> androidx.compose.foundation.shape.CircleShape
        else -> RoundedCornerShape(look.corner.coerceAtMost(16.dp))
    }
    Column(Modifier.width(size)) {
        Box {
            val ring = if (isCurrent) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, if (look.tiles == com.israeliradio.app.ui.theme.TileStyle.ROUND) tileShape else RoundedCornerShape(look.corner.coerceAtMost(16.dp) + 4.dp)) else Modifier
            Box(
                Modifier.size(size).then(ring).padding(if (isCurrent) 4.dp else 0.dp).themedFrame(look, tileShape).clip(tileShape)
                    .combinedClickable(onClickLabel = playLabel, onLongClickLabel = moreLabel, onClick = onPlay, onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }).then(tileSemantics),
            ) {
                StationLogo(station, size = size, modifier = Modifier.fillMaxWidth().height(size), corner = 0.dp)
                if (playing) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp, vertical = 5.dp),
                    ) { Equalizer() }
                } else if (isFavorite) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(50))
                            .background(Color(0x99000000)).padding(4.dp),
                    ) { Icon(painterResource(R.drawable.ic_star), null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite)) },
                    leadingIcon = { Icon(painterResource(if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_border), null) },
                    onClick = { menu = false; onToggleFavorite() },
                )
                extraMenu?.invoke { menu = false }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            station.displayName(hebrew), modifier = Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
        )
        val line = cardLine(station)
        if (line.isNotBlank()) {
            Text(line, modifier = Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A horizontal row of station cards. */
@Composable
fun StationCardRow(
    stations: List<Station>,
    player: PlayerUi,
    favoriteIds: Set<String>,
    vm: PlayerViewModel,
    extraMenu: (@Composable (Station, () -> Unit) -> Unit)? = null,
) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(stations, key = { it.id }) { st ->
            StationCard(
                station = st,
                isCurrent = player.station?.id == st.id,
                playing = player.station?.id == st.id && player.wantsToPlay,
                isFavorite = st.id in favoriteIds,
                onPlay = { vm.play(st) },
                onToggleFavorite = { vm.toggleFavorite(st) },
                extraMenu = extraMenu?.let { m -> { close -> m(st, close) } },
            )
        }
    }
}

/** Grey placeholders while a row loads. */
@Composable
fun PlaceholderRow(size: Dp = 116.dp) {
    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(4) {
            Column {
                Box(Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.width(size * 0.7f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
            }
        }
    }
}

/** A colorful tile used for collections and genres. */
@Composable
fun GradientTile(
    title: String,
    emoji: String,
    from: Long,
    to: Long,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    height: Dp = 96.dp,
    onClick: () -> Unit,
) {
    // Grows with large text instead of cutting it off; the emoji keeps its size whatever the text size.
    val emojiSize = with(androidx.compose.ui.platform.LocalDensity.current) { 34.dp.toSp() }
    Box(
        modifier.heightIn(min = height).themedFrame(com.israeliradio.app.ui.theme.LocalOnAirStyle.current, MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(Color(from), Color(to))))
            .clickable(onClick = onClick),
    ) {
        Text(
            emoji, fontSize = emojiSize,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp),
        )
        // A soft shade behind the words keeps white text readable on light colours.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.38f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 12.dp, top = 44.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
    }
}
