package com.israeliradio.app.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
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

/** Cards for the songwriters who aren't the singer: photo, name, role and years. */
@Composable
fun PeopleRow(people: List<SongPerson>, he: Boolean, photos: Boolean, years: Boolean) {
    if (people.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(people, key = { it.name }) { p -> PersonCard(p, he, photos, years) }
    }
}

/**
 * The artist under the song title, shown once: small round photo(s), the name, and below it
 * the years and any songwriting roles (when the singer also wrote the song).
 */
@Composable
fun ArtistLine(text: String, performers: List<SongPerson>, photos: Boolean, years: Boolean) {
    val withPhoto = if (photos) performers.filter { it.info?.imageUrl != null }.take(3) else emptyList()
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (withPhoto.isNotEmpty()) {
            val size = 56.dp
            val step = 36.dp
            Box(Modifier.width(size + step * (withPhoto.size - 1)).height(size)) {
                withPhoto.forEachIndexed { i, p ->
                    AsyncImage(
                        model = p.info?.imageUrl,
                        contentDescription = p.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.offset(x = step * i).size(size).clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(horizontalAlignment = if (withPhoto.isEmpty()) Alignment.CenterHorizontally else Alignment.Start) {
            Text(
                text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = if (withPhoto.isEmpty()) TextAlign.Center else TextAlign.Start,
            )
            if (extra.isNotEmpty()) {
                Text(extra, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PersonCard(p: SongPerson, he: Boolean, photos: Boolean, years: Boolean) {
    val info = p.info
    val name = (if (he) info?.nameHe else info?.nameEn)?.takeIf { it.isNotBlank() } ?: p.name
    val roles = buildList {
        if (p.performer) add(stringResource(if (info?.isGroup == true) R.string.people_band else R.string.people_artist))
        when {
            p.words && p.music -> add(stringResource(R.string.people_words_music))
            p.words -> add(stringResource(R.string.people_words))
            p.music -> add(stringResource(R.string.people_music))
        }
        if (p.writer && !p.words && !p.music) add(stringResource(R.string.people_writer))
    }.joinToString(" · ")
    Column(Modifier.width(132.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (photos) {
            var failed by remember(info?.imageUrl) { mutableStateOf(false) }
            Box(
                Modifier.size(74.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    initials(name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    fontWeight = FontWeight.Bold,
                )
                if (info?.imageUrl != null && !failed) {
                    AsyncImage(
                        model = info.imageUrl,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onState = { if (it is AsyncImagePainter.State.Error) failed = true },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (roles.isNotEmpty()) {
            Text(roles, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        if (years) {
            info?.let { yearsLine(it, isHebrew()) }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

private fun initials(name: String): String {
    val words = name.split(Regex("[\\s\\-]+")).filter { it.isNotEmpty() }
    return words.take(2).joinToString("") { it.take(1) }.uppercase()
}
