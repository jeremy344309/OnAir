package com.israeliradio.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.data.Station

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoriteTile(
    station: Station,
    nowLine: String?,
    isCurrent: Boolean,
    playing: Boolean,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
    onPlay: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val hebrew = isHebrew()
    val playLabel = stringResource(R.string.play)
    val moreLabel = stringResource(R.string.more_options)
    val earlier = stringResource(R.string.move_earlier); val later = stringResource(R.string.move_later); val removeLabel = stringResource(R.string.remove)
    val name = station.displayName(hebrew)
    // One TalkBack stop per tile: the tappable logo carries the name, the now-playing line and the menu actions.
    val tileSemantics = Modifier.semantics {
        contentDescription = listOfNotNull(name, nowLine?.takeIf { it.isNotBlank() }).joinToString(", ")
        customActions = listOfNotNull(
            if (canMoveEarlier) CustomAccessibilityAction(earlier) { onMove(-1); true } else null,
            if (canMoveLater) CustomAccessibilityAction(later) { onMove(1); true } else null,
            CustomAccessibilityAction(removeLabel) { onRemove(); true },
        )
    }
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val stColor = rememberStationColors(station, enabled = style.glow)?.main
    // Each look draws its tiles its own way: rounded squares, circles (Retro), glowing outlines (Neon).
    val tileShape: androidx.compose.ui.graphics.Shape = when (style.tiles) {
        com.israeliradio.app.ui.theme.TileStyle.ROUND -> androidx.compose.foundation.shape.CircleShape
        else -> RoundedCornerShape(if (style.corner == 0.dp) 2.dp else 18.dp)
    }
    val ringShape: androidx.compose.ui.graphics.Shape = when (style.tiles) {
        com.israeliradio.app.ui.theme.TileStyle.ROUND -> androidx.compose.foundation.shape.CircleShape
        else -> RoundedCornerShape(22.dp)
    }
    val glow = if (style.glow) (stColor ?: MaterialTheme.colorScheme.primary) else null
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            val ring = if (isCurrent) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, ringShape) else Modifier
            val frame = if (style.tiles == com.israeliradio.app.ui.theme.TileStyle.OUTLINE) Modifier.themedFrame(style, tileShape, glow)
                else if (style.border > 0.dp || style.hardShadow > 0.dp) Modifier.themedFrame(style, tileShape)
                else Modifier
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).then(ring).padding(if (isCurrent) 4.dp else 0.dp)
                    .then(frame)
                    .clip(tileShape)
                    .combinedClickable(
                        onClickLabel = playLabel,
                        onLongClickLabel = moreLabel,
                        onClick = onPlay,
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                    ).then(tileSemantics),
            ) {
                if (style.tiles == com.israeliradio.app.ui.theme.TileStyle.OUTLINE) {
                    // Neon: the logo floats on black inside a glowing outline.
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(14.dp), contentAlignment = Alignment.Center) {
                        StationLogo(station, size = 104.dp, modifier = Modifier.fillMaxSize(), corner = 12.dp)
                    }
                } else StationLogo(station, size = 104.dp, modifier = Modifier.fillMaxSize(), corner = 0.dp)
                if (playing) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp, vertical = 5.dp),
                    ) { Equalizer() }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.overPicture()) {
                if (canMoveEarlier) DropdownMenuItem(
                    text = { Text(stringResource(R.string.move_earlier)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arrow_up), null) },
                    onClick = { menu = false; onMove(-1) },
                )
                if (canMoveLater) DropdownMenuItem(
                    text = { Text(stringResource(R.string.move_later)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_arrow_down), null) },
                    onClick = { menu = false; onMove(1) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) },
                    onClick = { menu = false; onRemove() },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            station.displayName(hebrew),
            modifier = Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
        )
        if (!nowLine.isNullOrBlank()) {
            Text(
                nowLine,
                modifier = Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A favorite as a row (Studio, Mediterranean): number or logo, name, what's on, and a play mark. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoriteRow(
    station: Station,
    number: Int,
    nowLine: String?,
    isCurrent: Boolean,
    playing: Boolean,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
    onPlay: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val hebrew = isHebrew()
    val name = station.displayName(hebrew)
    val studio = style.look == com.israeliradio.app.ui.theme.Look.STUDIO
    val earlier = stringResource(R.string.move_earlier); val later = stringResource(R.string.move_later); val removeLabel = stringResource(R.string.remove)
    val shape = RoundedCornerShape(if (studio) 0.dp else 18.dp)
    Box {
        Row(
            Modifier.fillMaxWidth()
                .then(if (studio) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 5.dp))
                .clip(shape)
                .background(if (studio) androidx.compose.ui.graphics.Color.Transparent else cs.secondaryContainer)
                .combinedClickable(
                    onClickLabel = stringResource(R.string.play), onLongClickLabel = stringResource(R.string.more_options),
                    onClick = onPlay, onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = listOfNotNull(name, nowLine?.takeIf { it.isNotBlank() }).joinToString(", ")
                    customActions = listOfNotNull(
                        if (canMoveEarlier) CustomAccessibilityAction(earlier) { onMove(-1); true } else null,
                        if (canMoveLater) CustomAccessibilityAction(later) { onMove(1); true } else null,
                        CustomAccessibilityAction(removeLabel) { onRemove(); true },
                    )
                }
                .padding(horizontal = if (studio) 20.dp else 10.dp, vertical = if (studio) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (studio) {
                Text(
                    "%02d".format(number), style = MaterialTheme.typography.labelMedium.copy(fontFamily = style.mono ?: style.display),
                    color = cs.onSurfaceVariant, modifier = Modifier.width(34.dp),
                )
                StationLogo(station, 36.dp, corner = 2.dp)
            } else {
                StationLogo(station, 48.dp, corner = 24.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!nowLine.isNullOrBlank()) Text(nowLine, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                playing -> Box(Modifier.clip(RoundedCornerShape(8.dp)).background(cs.primary).padding(horizontal = 6.dp, vertical = 5.dp)) { Equalizer() }
                studio -> Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (isCurrent) cs.secondary else cs.onSurface))
                else -> Icon(painterResource(R.drawable.ic_play), null, tint = cs.primary, modifier = Modifier.size(22.dp))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.overPicture()) {
            if (canMoveEarlier) DropdownMenuItem(text = { Text(earlier) }, leadingIcon = { Icon(painterResource(R.drawable.ic_arrow_up), null) }, onClick = { menu = false; onMove(-1) })
            if (canMoveLater) DropdownMenuItem(text = { Text(later) }, leadingIcon = { Icon(painterResource(R.drawable.ic_arrow_down), null) }, onClick = { menu = false; onMove(1) })
            DropdownMenuItem(text = { Text(removeLabel) }, leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null) }, onClick = { menu = false; onRemove() })
        }
    }
    if (studio) androidx.compose.material3.HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
}

/** Small animated "playing" bars. */
@Composable
fun Equalizer(color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onPrimary) {
    val t = rememberInfiniteTransition(label = "eq")
    val bars = listOf(500, 380, 620)
    Row(Modifier.height(12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEach { d ->
            val h by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(d), RepeatMode.Reverse), label = "bar")
            Box(Modifier.width(3.dp).fillMaxHeight(h).background(color, RoundedCornerShape(1.dp)))
        }
    }
}
