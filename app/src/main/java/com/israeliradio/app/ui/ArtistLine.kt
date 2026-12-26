package com.israeliradio.app.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.israeliradio.app.R
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.songinfo.yearsLine

/**
 * The artist under the song title, shown once: small round photo(s), the name, and below it
 * the years and any songwriting roles (when the singer also wrote the song).
 */
@Composable
fun ArtistLine(
    text: String, performers: List<SongPerson>, photos: Boolean, years: Boolean,
    /** A picture to show when nobody here has a photo (e.g. the show's own picture from the station). */
    fallbackImage: String? = null,
    /** Tapping a photo opens it full screen. */
    onOpen: ((String) -> Unit)? = null,
    /** Small version with a label above the name (the show's host under a playing song). */
    compactLabel: String? = null,
) {
    val compact = compactLabel != null
    val people = if (photos) performers.filter { it.info?.imageUrl != null }.take(3) else emptyList()
    val withPhoto: List<Pair<String, String>> = people.map { it.info!!.imageUrl!! to it.name }
        .ifEmpty { if (photos && fallbackImage != null) listOf(fallbackImage to text) else emptyList() }
    val first = performers.firstOrNull()
    val extra = buildList {
        // "Band · formed 1982" rather than a bare year.
        if (years && performers.size == 1 && first?.info?.isGroup == true) add(stringResource(R.string.people_band))
        if (first != null) {
            when {
                first.words && first.music -> add(stringResource(R.string.people_words_music))
                first.words -> add(stringResource(R.string.people_words))
                first.music -> add(stringResource(R.string.people_music))
                first.writer -> add(stringResource(R.string.people_writer))
            }
        }
        if (years && performers.size == 1) first?.info?.let { yearsLine(it, isHebrew()) }?.let { add(it) }
    }.joinToString(" · ")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (compact) Arrangement.Start else Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (withPhoto.isNotEmpty()) {
            val size = if (compact) 36.dp else 56.dp
            val step = if (compact) 24.dp else 36.dp
            Box(Modifier.width(size + step * (withPhoto.size - 1)).height(size)) {
                withPhoto.forEachIndexed { i, (url, name) ->
                    AsyncImage(
                        model = url,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.offset(x = step * i).size(size).clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .then(if (onOpen != null) Modifier.clickable { onOpen(url) } else Modifier),
                        onError = { photoFailed(url, it.result.throwable) },
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(horizontalAlignment = if (withPhoto.isEmpty() && !compact) Alignment.CenterHorizontally else Alignment.Start) {
            if (compactLabel != null) {
                Text(compactLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (text.isNotEmpty()) Text(
                text, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = if (withPhoto.isEmpty() && !compact) TextAlign.Center else TextAlign.Start,
            )
            if (extra.isNotEmpty()) {
                Text(extra, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
