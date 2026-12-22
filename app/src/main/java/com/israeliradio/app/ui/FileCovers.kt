package com.israeliradio.app.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.israeliradio.app.R
import com.israeliradio.app.data.FileTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Artist, title and cover of your files, read as they scroll into view and kept in memory. */
object FileFacts {
    data class Facts(val artist: String?, val title: String?, val cover: java.io.File?)
    private val cache = LruCache<String, Facts>(1500)
    // Two at a time: opening many files at once makes scrolling stutter.
    private val gate = Semaphore(2)

    fun known(link: String): Facts? = cache.get(link)
    suspend fun of(ctx: Context, link: String): Facts = cache.get(link) ?: gate.withPermit {
        cache.get(link) ?: withContext(Dispatchers.IO) { FileTags.read(ctx, link) }.let { Facts(it?.artist, it?.title, it?.cover) }.also { cache.put(link, it) }
    }
}

@Composable
fun rememberFileFacts(link: String?): FileFacts.Facts? {
    val ctx = LocalContext.current
    val f by produceState(link?.let(FileFacts::known), link) { value = link?.let { FileFacts.of(ctx, it) } }
    return f
}

/** A file's own cover picture, or a note on a coloured tile. */
@Composable
fun FileCover(facts: FileFacts.Facts?, size: Dp, corner: Dp, video: Boolean = false, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (video) R.drawable.sym_album else R.drawable.sym_music_note), null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(size * .5f))
        facts?.cover?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
