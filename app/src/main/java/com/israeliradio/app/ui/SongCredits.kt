package com.israeliradio.app.ui

import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.israeliradio.app.songinfo.PersonInfo
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.container
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.songinfo.normalizeTitle
import java.time.LocalDate
import kotlin.math.abs

// ------------------------------------------------------------------ what the rows say

/** "(27)" for a living person, "(1903–1967)" for one who has died, "(1982–)", "(1982–1991)" or "(formed 1982)" for a band; null if unknown. */
fun ageTag(info: PersonInfo?, hebrew: Boolean, today: LocalDate = LocalDate.now()): String? {
    val p = info?.let(com.israeliradio.app.songinfo.Lives::of) ?: return null
    val born = p.born ?: return null
    val by = born.take(4).toIntOrNull() ?: return null
    val dy = p.died?.take(4)?.toIntOrNull()
    if (p.isGroup) return "(" + com.israeliradio.app.songinfo.bandYears(by, dy, p.active, hebrew) + ")"
    if (dy != null) return "($by–$dy)"
    // Exact age when the full birth date is known, otherwise from the year.
    val date = runCatching { LocalDate.parse(born.take(10)) }.getOrNull()
    val age = if (date != null) java.time.Period.between(date, today).years else today.year - by
    // Only the birth year known: the age may be one less, so it's shown as approximate.
    return if (age !in 0..120) null else if (date != null) "($age)" else if (hebrew) "(בערך $age)" else "(about $age)"
}

/** [album] marks the album row (tap: its track list). */
data class CreditRow(val label: String, val people: List<SongPerson>, val text: String? = null, val album: Boolean = false)

private data class RowLabels(val artist: String, val lyricsAndMusic: String, val lyrics: String, val music: String, val writtenBy: String, val album: String, val single: String, val albumCredits: String)
private val ROWS_EN = RowLabels("Artist", "Lyrics & music", "Lyrics", "Music", "Written by", "Album", "Single", "Album credits")
private val ROWS_HE = RowLabels("ביצוע", "מילים ולחן", "מילים", "לחן", "כתיבה", "אלבום", "סינגל", "קרדיטים לאלבום")

/**
 * The song's details as labelled rows: who sings it, who wrote the words and the music (one
 * "Lyrics & music" row for people who did both), songwriters when the split isn't known, and
 * the album. Rows with nothing to show are left out.
 */
fun creditRows(song: SongInfo, people: List<SongPerson>, hebrew: Boolean): List<CreditRow> {
    val l = if (hebrew) ROWS_HE else ROWS_EN
    val rows = mutableListOf<CreditRow>()
    val performers = people.filter { it.performer }
    rows += if (performers.isNotEmpty()) CreditRow(l.artist, performers) else CreditRow(l.artist, emptyList(), song.displayArtist(hebrew))
    val both = people.filter { it.words && it.music }
    val words = people.filter { it.words && !it.music }
    val music = people.filter { it.music && !it.words }
    val writers = people.filter { it.writer && !it.words && !it.music }
    if (both.isNotEmpty()) rows += CreditRow(l.lyricsAndMusic, both)
    if (words.isNotEmpty()) rows += CreditRow(l.lyrics, words)
    if (music.isNotEmpty()) rows += CreditRow(l.music, music)
    if (writers.isNotEmpty()) rows += CreditRow(l.writtenBy, writers)
    // Only the album's credits are known (not this song's): shown clearly as the album's.
    if (both.isEmpty() && words.isEmpty() && music.isEmpty() && writers.isEmpty() && (song.albumLyricists.isNotEmpty() || song.albumComposers.isNotEmpty())) {
        val (wl, ml) = if (hebrew) "מילים" to "לחן" else "words" to "music"
        val text = listOfNotNull(
            song.albumLyricists.mapNotNull { it.name(hebrew) }.takeIf { it.isNotEmpty() }?.let { "$wl: ${it.joinToString(", ")}" },
            song.albumComposers.mapNotNull { it.name(hebrew) }.takeIf { it.isNotEmpty() }?.let { "$ml: ${it.joinToString(", ")}" },
        ).joinToString(" · ")
        if (text.isNotBlank()) rows += CreditRow(l.albumCredits, emptyList(), text)
    }
    val album = song.album?.takeIf { it.isNotBlank() && !com.israeliradio.app.songinfo.spacelessHebrew(it) }
    if (album != null) {
        // Only the catalog says what is a single: an album can be named after its title song.
        val single = song.isSingle || album.endsWith(" - Single")
        val name = album.removeSuffix(" - Single").removeSuffix(" - EP")
        val year = song.albumYear?.takeIf { it != song.year }
        val text = when {
            // A single named after the song adds nothing but its year (if different).
            single && normalizeTitle(name) == normalizeTitle(song.title) -> year?.toString()
            else -> name + (year?.let { " ($it)" } ?: "")
        }
        if (text != null) rows += CreditRow(if (single) l.single else l.album, emptyList(), text, album = !single)
    }
    return rows
}

/** Pictures the phone couldn't decode. */
// (Watched by the screen: whatever showed one of them draws itself again without it.)
private val badPhotos = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

/** [url], unless its picture is known to be unreadable. */
fun readablePhoto(url: String?): String? = url?.takeIf { it !in badPhotos }

/** A photo that couldn't be shown is noted in the diagnostic report (which site, and why). */
fun photoFailed(url: String?, e: Throwable?) {
    // The phone can't read this picture (an odd format): not asked for again until the app restarts.
    if (url != null && e?.javaClass?.simpleName?.contains("Decode") == true) { if (badPhotos.size > 200) badPhotos.clear(); if (badPhotos.put(url, true) != null) return }
    val host = runCatching { java.net.URI(url).host }.getOrNull() ?: "?"
    com.israeliradio.app.Diag.log("photo", "couldn't show a photo from $host: ${e?.javaClass?.simpleName ?: ""} ${e?.message?.take(80) ?: ""}")
}

/** The same picture in another format or size, for when the first can't be opened. */
internal fun otherFormat(url: String): String? = when {
    "glz.co.il/media/" in url -> url.substringBefore('?') + "?format=png&width=480"
    "wikimedia.org" in url && "/thumb/" in url -> url.replace(Regex("/\\d+px-"), "/330px-").takeIf { it != url }
    else -> null
}

/** One or two letters of a name, for whoever has no picture. */
internal fun personInitials(name: String): String = name.split(' ').filter { w -> w.any { it.isLetterOrDigit() } }.let { w -> if (w.isEmpty()) "" else if (w.size == 1) w[0].take(1) else w.first().take(1) + w.last().take(1) }.uppercase()

/**
 * Someone's picture. While it loads, and when it can't be opened in any format, their initials: never
 * an empty circle.
 */
@Composable
fun PersonPicture(name: String, picture: Any?, modifier: Modifier, alignment: Alignment = Alignment.Center, description: String? = null) {
    val links = remember(picture) { if (picture is String) listOfNotNull(picture, otherFormat(picture)) else listOfNotNull(picture) }
    var at by remember(picture) { androidx.compose.runtime.mutableIntStateOf(0) }; var seen by remember(picture) { mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, maxHeight)
        if (!seen) Text(remember(name) { personInitials(name) }, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold, fontSize = with(LocalDensity.current) { (size * .36f).toSp() }, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
        links.getOrNull(at)?.let { p -> AsyncImage(p, description, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = alignment, onSuccess = { seen = true }, onError = { if (at == links.lastIndex) photoFailed(picture as? String, it.result.throwable); at++ }) }
    }
}

/** Someone without a picture, opened: what is known about them, or that nothing was found. */
@Composable
internal fun PersonDialog(p: SongPerson, hebrew: Boolean, onClose: () -> Unit) {
    val people = androidx.compose.ui.platform.LocalContext.current.container.people
    val known = p.info?.takeIf { it.born != null || it.died != null }
    // (Asked for only now, when somebody wants to know.)
    val dates by androidx.compose.runtime.produceState<com.israeliradio.app.songinfo.PeopleLookup.Dates?>(null, p.name) { value = if (known != null) com.israeliradio.app.songinfo.PeopleLookup.Dates.Known(people.wholeLife(known, p.mbid) ?: known) else people.dates(p) }
    val ctx = androidx.compose.ui.platform.LocalContext.current; val query = p.name + " " + roleText(p, hebrew)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, icon = { PersonPicture(p.name, null, Modifier.size(72.dp).clip(CircleShape)) }, title = { Text(p.name, textAlign = TextAlign.Center) },
        text = { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            roleText(p, isHebrew()).ifEmpty { null }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
            Text(when (val d = dates) {
                null -> androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.person_looking)
                is com.israeliradio.app.songinfo.PeopleLookup.Dates.Known -> (com.israeliradio.app.songinfo.yearsLine(d.info, isHebrew())?.let { it + ". " } ?: "") + androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.person_no_photo)
                com.israeliradio.app.songinfo.PeopleLookup.Dates.NotFound -> androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.person_nothing)
                com.israeliradio.app.songinfo.PeopleLookup.Dates.NotReached -> androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.person_not_reached)
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        } },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.close)) } },
        dismissButton = if (LocalBox.current) null else ({ androidx.compose.material3.TextButton(onClick = { openUrl(ctx, "https://www.google.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")); onClose() }) { Text(androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.person_search)) } }),
    )
}

// ------------------------------------------------------------------ larger pictures

/** A bigger version of a picture link, where the site offers one (Apple, Wikipedia, Deezer). */
fun hiResUrl(url: String): String = when {
    "mzstatic.com" in url -> url.replace(Regex("/\\d+x\\d+bb\\."), "/1500x1500bb.")
    "wikimedia.org" in url && "/thumb/" in url -> {
        // Small versions come from upload.wikimedia.org or (since late 2026) thumb.wikimedia.org; originals are on "upload".
        val m = Regex("^https?://(?:upload|thumb)\\.wikimedia\\.org/wikipedia/([^/]+)/thumb/([^?]+?)/[^/?]+(?:\\?.*)?$").find(url)
        val original = m?.let { "https://upload.wikimedia.org/wikipedia/${it.groupValues[1]}/${it.groupValues[2]}" }
        // Drawings (SVG) can't be shown as photos: keep the ready-made picture for those.
        if (original == null || original.endsWith(".svg", ignoreCase = true)) url else original
    }
    "dzcdn.net" in url || "deezer" in url -> url.replace(Regex("/\\d+x\\d+-"), "/1000x1000-")
    "Special:FilePath" in url -> url.replace(Regex("([?&]width=)\\d+"), "$11280")
    else -> url
}

data class ViewerImage(val url: String, val caption: String, /** someone who can be followed */ val artist: com.israeliradio.app.data.FollowedArtist? = null)

/** The song's pictures for the full-screen viewer: the cover, then each person with a photo. */
fun songImages(song: SongInfo, rows: List<CreditRow>, hebrew: Boolean): List<ViewerImage> = buildList {
    song.artworkUrl?.let { add(ViewerImage(it, listOfNotNull(song.displayTitle(hebrew), song.album?.removeSuffix(" - Single")?.takeIf { a -> normalizeTitle(a) != normalizeTitle(song.title) }).joinToString(" · "))) }
    val seen = HashSet<String>()
    rows.forEach { r ->
        r.people.forEach { p ->
            val url = p.info?.imageUrl ?: return@forEach
            val a = if (p.performer) artistsOf(song).firstOrNull { a -> listOfNotNull(a.name, a.nameHe, a.nameEn).any { com.israeliradio.app.songinfo.normalizeName(it) == com.israeliradio.app.songinfo.normalizeName(p.name) } } else null
            if (seen.add(url)) add(ViewerImage(url, listOfNotNull(p.name + (ageTag(p.info, hebrew)?.let { " $it" } ?: ""), roleText(p, hebrew)).joinToString("\n"), a))
        }
    }
}

// ------------------------------------------------------------------ the rows on screen

/**
 * The song's details, one labelled row each (Artist, Lyrics, Music, Album…), with a small photo
 * and the person's age or years by each name. Hebrew songs get Hebrew labels, right to left.
 * Tapping a photo or name opens it full screen ([onOpen] gets the picture's link).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongCredits(rows: List<CreditRow>, hebrew: Boolean, showPhotos: Boolean, showYears: Boolean, onOpen: (String) -> Unit, onAlbum: (() -> Unit)? = null, follow: @Composable () -> Unit = {}) {
    CompositionLocalProvider(LocalLayoutDirection provides if (hebrew) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            rows.forEach { row ->
                var expanded by remember(row) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Text(
                        row.label,
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(104.dp).padding(top = if (showPhotos && row.people.isNotEmpty()) 7.dp else 1.dp),
                    )
                    if (row.text != null && row.album && onAlbum != null) {
                        // The album opens its track list.
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onAlbum), verticalAlignment = Alignment.CenterVertically) {
                            Text(row.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f, fill = false))
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(com.israeliradio.app.R.drawable.ic_chevron_right), null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                            )
                        }
                    } else if (row.text != null) {
                        Text(row.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    } else {
                        val shown = if (expanded || row.people.size <= 3) row.people else row.people.take(3)
                        FlowRow(
                            Modifier.weight(1f),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                        ) {
                            shown.forEach { p -> CreditName(p, hebrew, showPhotos, showYears, onOpen) }
                            if (!expanded && row.people.size > 3) {
                                Text(
                                    if (hebrew) "+${row.people.size - 3} נוספים" else "+${row.people.size - 3} more",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { expanded = true }.padding(vertical = 4.dp, horizontal = 2.dp),
                                )
                            }
                        }
                    }
                    // The first row is the artist.
                    if (row === rows.first()) follow()
                }
            }
        }
    }
}

/** What is known about someone, with what may first have to be asked for (a band's last year, somebody's years): null until there is an answer. */
@Composable
internal fun rememberLife(p: PersonInfo?, mbid: String? = null): PersonInfo? = androidx.compose.runtime.key(p) {
    val people = androidx.compose.ui.platform.LocalContext.current.container.people
    val now = remember { p?.let(com.israeliradio.app.songinfo.Lives::of) }; val open = p != null && now != null && (p.mb ?: mbid) != null && com.israeliradio.app.songinfo.Lives.open(now)
    val whole by androidx.compose.runtime.produceState(if (open) null else now) {
        // (Often it is busy; asked again a few times, ever later.)
        if (open) for (i in 1..4) { val w = people.wholeLife(p!!, mbid); value = w ?: p; if (w != null) break; kotlinx.coroutines.delay(30_000L * i) }
    }
    whole
}

@Composable
private fun CreditName(p: SongPerson, hebrew: Boolean, showPhotos: Boolean, showYears: Boolean, onOpen: (String) -> Unit) {
    val img = readablePhoto(p.info?.imageUrl)?.takeIf { showPhotos }; var opened by remember(p.name) { mutableStateOf(false) }
    if (opened) PersonDialog(p, hebrew) { opened = false }
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable { if (img != null) onOpen(img) else opened = true }.padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPhotos) { PersonPicture(p.name, img, Modifier.size(34.dp).clip(CircleShape)); Spacer(Modifier.width(6.dp)) }
        val age = ageTag(rememberLife(p.info?.takeIf { showYears }, p.mbid), hebrew)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(p.name) }
                if (age != null) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(" "); append(age) }
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The song's title with its first year: "Beautiful Things (2024)". */
@Composable
fun SongTitle(song: SongInfo, hebrew: Boolean) {
    Text(
        buildAnnotatedString {
            append(song.displayTitle(hebrew))
            song.year?.let { y -> withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(" $y") } }
        },
        style = MaterialTheme.typography.headlineSmall.byContent(), fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

// ------------------------------------------------------------------ full-screen viewer

/**
 * Pictures full screen on black: swipe between them, pinch or double-tap to zoom, and tap,
 * swipe down or Back to return. Shows the small version at once and the large one when it arrives.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewer(images: List<ViewerImage>, start: Int, /** something to press for the picture in sight */ extra: @Composable (ViewerImage) -> Unit = {}, onClose: () -> Unit) {
    if (images.isEmpty()) return
    Dialog(onDismissRequest = onClose, properties = wholeWindow()) {
        val pager = rememberPagerState(initialPage = start.coerceIn(0, images.lastIndex)) { images.size }
        // A finger swipes; a mouse, a keyboard and a remote have arrows, arrow keys and the wheel.
        val scope = rememberCoroutineScope(); val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; val keys = remember { androidx.compose.ui.focus.FocusRequester() }
        fun go(by: Int) { val to = pager.targetPage + by; if (to in images.indices) scope.launch { pager.animateScrollToPage(to) } }
        LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { e -> val side = when (e.key) { Key.DirectionRight -> if (rtl) -1 else 1; Key.DirectionLeft -> if (rtl) 1 else -1; Key.PageDown -> 1; Key.PageUp -> -1; else -> 0 }; if (side != 0 && e.type == KeyEventType.KeyDown) go(side); side != 0 }
            .pointerInput(images.size) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                val d = e.changes.first().scrollDelta; e.changes.forEach { it.consume() }; if (!pager.isScrollInProgress) (if (d.y != 0f) d.y else if (rtl) -d.x else d.x).let { if (it != 0f) go(if (it > 0) 1 else -1) } } } }
            .focusRequester(keys).focusable()) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { images[it].url }) { page ->
                ZoomableImage(images[page], onClose)
            }
            val cur = images.getOrNull(pager.currentPage)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                    .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                cur?.caption?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                cur?.let { extra(it) }
                if (images.size > 1) Text("${pager.currentPage + 1} / ${images.size}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
            }
            if (images.size > 1 && (com.israeliradio.app.Here.COMPUTER || LocalBox.current)) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.fillMaxSize()) { for (right in listOf(false, true)) {
                val by = if (right != rtl) 1 else -1; if (pager.targetPage + by !in images.indices) continue
                Box(Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).padding(16.dp).size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f)).clickable(role = androidx.compose.ui.semantics.Role.Button) { go(by) }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(com.israeliradio.app.R.drawable.ic_chevron_right), androidx.compose.ui.res.stringResource(if (by > 0) com.israeliradio.app.R.string.next_picture else com.israeliradio.app.R.string.previous_picture), Modifier.size(34.dp).graphicsLayer { rotationZ = if (right) 0f else 180f }, tint = Color.White)
                }
            } } }
            FilledTonalButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)) {
                Text(androidx.compose.ui.res.stringResource(com.israeliradio.app.R.string.close))
            }
        }
    }
}

@Composable
private fun ZoomableImage(img: ViewerImage, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val dismissPx = with(LocalDensity.current) { 140.dp.toPx() }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onClose() },
                    onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var vertical = 0f
                    var horizontal = 0f
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (fingers >= 2 || scale > 1.01f) {
                            // Zoomed in (or pinching): the picture moves; the pager doesn't page.
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            // Keep the picture on screen: it can move only as far as it's been enlarged.
                            val maxX = size.width * (scale - 1f) / 2f
                            val maxY = size.height * (scale - 1f) / 2f
                            offset = if (scale > 1.01f) (offset + pan).let { Offset(it.x.coerceIn(-maxX, maxX), it.y.coerceIn(-maxY, maxY)) } else Offset.Zero
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            // One finger at normal size: sideways goes to the pager; straight down closes.
                            vertical += pan.y; horizontal += pan.x
                            if (abs(vertical) > abs(horizontal) * 1.5f) dragY = vertical.coerceAtLeast(0f)
                        }
                    } while (event.changes.any { it.pressed })
                    if (dragY > dismissPx) onClose() else dragY = 0f
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val layer = Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale
            translationX = offset.x; translationY = offset.y + dragY
            alpha = 1f - (dragY / (dismissPx * 3)).coerceIn(0f, 0.6f)
        }
        // Small picture first (usually already loaded), the large one on top when it arrives.
        AsyncImage(model = img.url, contentDescription = null, contentScale = ContentScale.Fit, modifier = layer)
        val big = hiResUrl(img.url)
        if (big != img.url) AsyncImage(model = big, contentDescription = img.caption, contentScale = ContentScale.Fit, modifier = layer)
    }
}
