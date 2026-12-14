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
import androidx.compose.material3.Button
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    vm: PlayerViewModel,
    player: PlayerUi,
    favorites: List<Station>,
    favNow: Map<String, String>,
    onBrowse: () -> Unit,
    onSaved: () -> Unit,
) {
    // Refresh "what's on" under each favorite every minute while this screen is visible.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(favorites) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                runCatching { vm.refreshFavoritesNow(favorites) }
                delay(60_000)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = onSaved) {
                    Icon(painterResource(R.drawable.ic_heart_border), stringResource(R.string.saved_songs))
                }
            },
        )
        if (favorites.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.favorites_empty), textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBrowse) { Text(stringResource(R.string.tab_browse)) }
            }
            return
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(favorites, key = { it.id }) { st ->
                val index = favorites.indexOf(st)
                FavoriteTile(
                    station = st,
                    nowLine = favNow[st.id],
                    isCurrent = player.station?.id == st.id,
                    playing = player.station?.id == st.id && player.wantsToPlay,
                    canMoveEarlier = index > 0,
                    canMoveLater = index < favorites.lastIndex,
                    onPlay = { vm.play(st) },
                    onMove = { d -> vm.moveFavorite(st.id, d) },
                    onRemove = { vm.removeFavorite(st.id) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.favorites_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
    }
}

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
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            val ring = if (isCurrent) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp)) else Modifier
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).then(ring).padding(if (isCurrent) 4.dp else 0.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .combinedClickable(
                        onClick = onPlay,
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                    ),
            ) {
                StationLogo(station, size = 104.dp, modifier = Modifier.fillMaxSize(), corner = 18.dp)
                if (playing) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp, vertical = 5.dp),
                    ) { Equalizer() }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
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
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
        )
        if (!nowLine.isNullOrBlank()) {
            Text(
                nowLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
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
