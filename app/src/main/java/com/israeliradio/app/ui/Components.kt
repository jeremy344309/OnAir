package com.israeliradio.app.ui

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.flagEmoji

/** The app's theme (kept for callers; see [com.israeliradio.app.ui.theme.OnAirTheme]). */
@Composable
fun RadioTheme(mode: String = "SYSTEM", look: String = "NIGHT", content: @Composable () -> Unit) =
    com.israeliradio.app.ui.theme.OnAirTheme(mode, look, content)

@Composable
fun isHebrew(): Boolean {
    val lang = LocalConfiguration.current.locales[0].language
    return lang == "iw" || lang == "he"
}

/** Station logo: official logo (saved on the phone), bundled tile, remote logo, or initials. */
@Composable
fun StationLogo(station: Station?, size: Dp, modifier: Modifier = Modifier, corner: Dp = size * 0.18f) {
    val ctx = LocalContext.current
    val logos = ctx.container.logos
    val resId = remember(station?.logoRes) {
        station?.logoRes?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) } ?: 0
    }
    val official by produceState(initialValue = station?.let { logos.cachedFile(it) }, station?.id, station?.logo) {
        // produceState keeps its old value when the station changes, so reset it first;
        // otherwise the previous station's logo stays on screen.
        value = station?.let { logos.cachedFile(it) }
        // Keep trying (e.g. if the phone was offline) until the official logo is saved.
        while (value == null && station != null && logos.hasOfficialLogo(station)) {
            value = logos.ensure(station)
            if (value == null) kotlinx.coroutines.delay(100_000)
        }
    }
    var remoteShown by remember(station?.logo) { mutableStateOf(false) }
    val bare = official == null && resId == 0 && !remoteShown
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(corner)).then(if (bare && station != null) Modifier.background(letterTile(station.id)) else Modifier.background(MaterialTheme.colorScheme.secondaryContainer)),
        contentAlignment = Alignment.Center,
    ) {
        val file = official
        when {
            file != null -> AsyncImage(model = file, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            resId != 0 -> Image(painterResource(resId), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> {
                if (!remoteShown) {
                    Text(
                        initials(station),
                        color = if (station != null) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                        fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.34f).toSp() },
                        maxLines = 1,
                    )
                }
                if (station?.logo != null) {
                    AsyncImage(
                        model = station.logo,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().padding(size * 0.08f),
                        contentScale = ContentScale.Fit,
                        onState = { remoteShown = it is AsyncImagePainter.State.Success },
                    )
                }
            }
        }
    }
}

/** A colour of its own for a station without a picture. */
private fun letterTile(id: String): androidx.compose.ui.graphics.Brush {
    val hue = Math.floorMod(id.hashCode(), 360).toFloat()
    return androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color.hsv(hue, .55f, .62f), Color.hsv((hue + 28f) % 360f, .65f, .42f)))
}

private fun initials(st: Station?): String {
    if (st == null) return "♪"
    val words = st.name.split(Regex("[\\s\\-_/]+")).filter { it.isNotBlank() }
    val s = when {
        words.isEmpty() -> "♪"
        words.size == 1 -> words[0].take(3)
        else -> words.take(2).joinToString("") { it.take(1) }
    }
    return s.uppercase()
}

fun stationSubtitle(st: Station): String = buildList {
    st.countryCode?.let { add(flagEmoji(it)) }
    if (st.tags.isNotEmpty()) add(st.tags.take(3).joinToString(", "))
    val quality = listOfNotNull(st.codec?.uppercase(), st.bitrate.takeIf { it > 0 }?.let { "$it kbps" }).joinToString(" ")
    if (quality.isNotBlank()) add(quality)
}.joinToString(" · ")

@Composable
fun StationRow(
    station: Station,
    isFavorite: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val hebrew = isHebrew()
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = clearList(isCurrent),
        leadingContent = { StationLogo(station, 48.dp) },
        headlineContent = { Text(station.displayName(hebrew), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium) },
        supportingContent = {
            val sub = stationSubtitle(station)
            if (sub.isNotBlank()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    painterResource(if (isFavorite) R.drawable.ic_star else R.drawable.ic_star_border),
                    contentDescription = stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
fun NavRow(title: String, iconRes: Int? = null, emoji: String? = null, subtitle: String? = null, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick), colors = clearList(),
        leadingContent = {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    emoji != null -> Text(emoji, fontSize = 20.sp)
                    iconRes != null -> Icon(painterResource(iconRes), null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        },
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = if (subtitle != null) { { Text(subtitle) } } else null,
        trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
    )
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun MessageBox(text: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(1.dp))
    }
}

/** Simple loading state for lists. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Error(val message: String?) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}
