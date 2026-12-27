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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import coil3.compose.AsyncImage
import com.israeliradio.app.R

/**
 * The top of the player's first page in each of its layouts. Nothing here knows where the people come
 * from: it gets pictures, names and roles, and draws them (so the tests can show it with invented ones).
 */
class PlayerRoom(val width: Dp, val height: Dp, /** the phone's text size */ val text: Float, /** the moving picture under the cover */ val moving: VisualizerStyle, /** a file of yours: the seek bar needs room too */ val file: Boolean)

/** The layout that can be shown here: some need more width, or smaller text, than there is. */
fun layoutFor(chosen: PlayerLayout, room: PlayerRoom, people: Int): PlayerLayout {
    val l = when (chosen) {
        PlayerLayout.AROUND -> if (room.width >= 384.dp && room.text < 1.25f) chosen else PlayerLayout.ROW
        PlayerLayout.TILES -> if (room.width >= 384.dp && room.text <= 1.3f) chosen else PlayerLayout.ROW
        PlayerLayout.DUO -> if (room.text <= 1.6f) chosen else PlayerLayout.ROW
        else -> chosen
    }
    return if (l == PlayerLayout.ROW && (room.text > 1.6f || room.text >= 1.3f && people > 2)) PlayerLayout.LIST else l
}

/** The bars need little room; what has details needs more, and its name under it. */
internal val STRIP = 58.dp
internal fun vizFoot(v: VisualizerStyle, text: Float): Dp = if (v.isLarge) 42.dp * maxOf(1f, minOf(text, 1.5f) * .92f) else 0.dp

/** How large the cover, the moving picture under it ([moving], without its line of text) and the photos are. */
class RowSizes(val cover: Dp, val photo: Dp, val people: Dp, val moving: Dp = 0.dp)
/** Shares out [rest] between the cover and the moving picture: a cover is always there, the picture gets the larger part when it is a detailed one. */
internal fun share(rest: Dp, v: VisualizerStyle, text: Float, most: Dp): Pair<Dp, Dp> {
    if (v == VisualizerStyle.OFF) return rest.coerceIn(COVER_LEAST, maxOf(COVER_LEAST, most)) to 0.dp
    if (!v.isLarge) return (rest - STRIP - 10.dp).coerceIn(COVER_LEAST, maxOf(COVER_LEAST, most)) to STRIP
    val both = rest - 10.dp - vizFoot(v, text); val cover = (both * .40f).coerceIn(COVER_LEAST, 190.dp); return cover to (both - cover).coerceIn(136.dp, 300.dp)
}
/** Sizes for the row under the title: everything down to the tabs stays in sight, except on small phones and with large text, where the people go down first. */
fun rowSizes(room: PlayerRoom, n: Int, list: Boolean): RowSizes {
    val t = room.text; val large = room.moving.isLarge; var photo = if (large) 60.dp else if (n in 1..2) 96.dp else min(80.dp, (room.width - 42.dp) / 4 - 8.dp)
    // (The room kept for the people is the same for two and for four, so the cover never changes its size between songs.)
    val people = if (list) 16.dp + maxOf(72.dp, 44.dp * t) * (if (t <= 1.15f) 2 else 4) else 16.dp + (if (large) 60.dp else min(80.dp, (room.width - 42.dp) / 4 - 8.dp)) + 4.dp + 48.dp * t
    val rest = room.height - 12.dp - 56.dp * t - 12.dp - people - 56.dp - (if (room.file) 96.dp else 0.dp) - 12.dp
    val (cover, moving) = share(rest, room.moving, t, min(room.width * .58f, room.width - 64.dp))
    if (!large && cover <= COVER_LEAST) photo = if (n in 1..2) 80.dp else if (!list) min(photo, 64.dp) else photo
    return RowSizes(cover, photo, people, moving)
}
/** The same with nobody to show: the picture and the cover get their room. */
internal fun aloneSizes(room: PlayerRoom): RowSizes { val (c, m) = share(room.height - 12.dp - 56.dp * room.text - 12.dp - 56.dp - (if (room.file) 96.dp else 0.dp) - 30.dp, room.moving, room.text, min(room.width - 64.dp, 340.dp)); return RowSizes(c, 0.dp, 0.dp, m) }
/** Somebody speaks and is the main image: that one gives room too. */
internal fun hostSizes(room: PlayerRoom, n: Int): RowSizes {
    val t = room.text; val fixed = 16.dp + 60.dp * t + 70.dp * t + 56.dp + 30.dp; val v = room.moving; val most = if (n == 1) min(room.width * .56f, room.height * .42f).coerceIn(120.dp, 240.dp) else min((room.width - 60.dp) / 2, room.height * .32f).coerceIn(110.dp, 170.dp); if (v == VisualizerStyle.OFF) return RowSizes(most, 0.dp, 0.dp)
    val (c, m) = share(room.height - fixed, v, t, most); return RowSizes(min(c, most), 0.dp, 0.dp, m)
}
/** On a tablet and on a phone on its side: the column with the cover. */
internal fun sideWidth(width: Dp, low: Boolean): Dp = (width * (if (low) .44f else .42f)).coerceIn(250.dp, 460.dp)
internal fun sideSizes(height: Dp, width: Dp, text: Float, v: VisualizerStyle, box: Boolean, low: Boolean): RowSizes {
    if (low) { val cover = (height * .36f).coerceIn(72.dp, 112.dp); return RowSizes(cover, 0.dp, 0.dp, if (v.isLarge) (height - cover - 14.dp - vizFoot(v, text)).coerceIn(104.dp, 240.dp) else STRIP) }
    val rest = height - (if (box) 78.dp + 74.dp * text else 26.dp + 66.dp * text); if (v == VisualizerStyle.OFF) return RowSizes(rest.coerceIn(120.dp, min(width - 24.dp, 340.dp)), 0.dp, 0.dp)
    if (!v.isLarge) return RowSizes((rest - STRIP - 10.dp).coerceIn(112.dp, min(width - 24.dp, 320.dp)), 0.dp, 0.dp, STRIP)
    val both = rest - 10.dp - vizFoot(v, text); val cover = (both * .44f).coerceIn(100.dp, 260.dp); return RowSizes(cover, 0.dp, 0.dp, (both - cover).coerceIn(104.dp, 330.dp))
}
/** Smaller than this the cover says nothing any more. */
internal val COVER_LEAST = 116.dp

/**
 * @param cover draws the cover in a size; true: it stands alone, not between people
 * @param moving draws the moving picture in a height; it always stands under the main image
 */
@Composable
fun CoverAndPeople(
    layout: PlayerLayout, room: PlayerRoom, faces: List<Face>, searching: Boolean, he: Boolean, /** photos came one after another: their size stays as it began */ steady: Boolean = false,
    cover: @Composable (Dp, Boolean) -> Unit, moving: @Composable (Dp) -> Unit, title: @Composable () -> Unit, onOpen: (Face) -> Unit,
) {
    val n = faces.size; val shows = room.moving != VisualizerStyle.OFF
    @Composable fun under(h: Dp, gap: Dp = 10.dp) { if (shows) { Spacer(Modifier.height(gap)); moving(h) } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // (Decided for as many as may come, so the cover keeps its size when they do.)
        when (val l = layoutFor(layout, room, if (n == 0 && searching) layout.places else n)) {
            PlayerLayout.LARGE -> { val z = aloneSizes(room); cover(z.cover, true); under(z.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.ROW, PlayerLayout.LIST -> {
                val z = rowSizes(room, if (n > 0 && (steady || searching)) maxOf(n, 3) else n, l == PlayerLayout.LIST)
                if (n == 0 && !searching) { val a = aloneSizes(room); cover(a.cover, true); under(a.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(16.dp)) }
                else {
                    cover(z.cover, true); under(z.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().heightIn(min = z.people - 16.dp), contentAlignment = Alignment.TopCenter) {
                        if (l == PlayerLayout.ROW) FaceRow(faces, z.photo, room.width, he, onOpen) else FaceList(faces, room, he, onOpen)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            PlayerLayout.AROUND -> if (n == 0 && !searching) { val a = aloneSizes(room); cover(min(a.cover, 280.dp), true); under(a.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else { Around(faces, room, he, cover, onOpen); under(restHeight(room, aroundHeight(room, n))); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.TILES -> if (n == 0 && !searching) { val a = aloneSizes(room); cover(min(a.cover, 300.dp), true); under(a.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else { Tiles(faces, room, he, cover, onOpen); under(restHeight(room, min(room.width - 32.dp, 440.dp) * (if (n > 2) 1f else .667f))); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.DUO -> if (n == 0 && !searching) { val a = aloneSizes(room); cover(min(a.cover, 300.dp), true); under(a.moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else {
                val s = min((room.width - 42.dp) / 2, 220.dp)
                Direction(he) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { cover(s, false); if (n > 0) Tile(faces[0], s, he, onOpen) else Box(Modifier.size(s)) } }
                under(restHeight(room, s)); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** What is left for the moving picture under a block of people and cover that is [taken] high. */
internal fun restHeight(room: PlayerRoom, taken: Dp): Dp = if (!room.moving.isLarge) STRIP else (room.height - taken - 12.dp - 56.dp * room.text - 56.dp - 26.dp - vizFoot(room.moving, room.text) - (if (room.file) 96.dp else 0.dp)).coerceIn(150.dp, 300.dp)
private fun aroundHeight(room: PlayerRoom, n: Int): Dp = if (n > 2) (80.dp + 54.dp * room.text) * 2 else min(room.width, 460.dp) * .467f

/** People read in the direction of the song's own language, as its lines below do. */
@Composable
private fun Direction(he: Boolean, content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(
    androidx.compose.ui.platform.LocalLayoutDirection provides if (he) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr, content = content)

// ---------------------------------------------------------------- the arrangements

/** Up to four round photos side by side, names under them. */
@Composable
fun FaceRow(faces: List<Face>, photo: Dp, width: Dp, he: Boolean, onOpen: (Face) -> Unit) = Direction(he) {
    val col = if (faces.size > 2) (width - 42.dp) / 4 else 140.dp; val round = min(photo, col - 8.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (faces.size > 2) 4.dp else 12.dp, Alignment.CenterHorizontally)) {
        for (f in faces) FaceColumn(f, round, col.coerceAtMost(maxOf(round + 24.dp, 116.dp)), he, onOpen)
    }
}

/** Photo, name and role next to each other: two beside each other, or one under the other when the text is large. */
@Composable
fun FaceList(faces: List<Face>, room: PlayerRoom, he: Boolean, onOpen: (Face) -> Unit, photo: Dp = 64.dp) = Direction(he) {
    val columns = if (room.text <= 1.15f && room.width >= 340.dp) 2 else 1
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        for (pair in faces.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in pair) Row(Modifier.weight(1f).clip(RoundedCornerShape(photo / 2 + 4.dp)).person(f, he, onOpen).heightIn(min = 72.dp).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Photo(f, photo); Spacer(Modifier.width(10.dp))
                var used by remember(f.name) { mutableIntStateOf(1) }
                Column(Modifier.weight(1f)) { Name(f, TextAlign.Start, 2) { used = it }; RoleLine(f, TextAlign.Start, 3 - used) }
            }
            if (pair.size < columns) Spacer(Modifier.weight(1f))
        }
    }
}

/** The cover in the middle, one or two people on each side of it. */
@Composable
private fun Around(faces: List<Face>, room: PlayerRoom, he: Boolean, cover: @Composable (Dp, Boolean) -> Unit, onOpen: (Face) -> Unit) {
    val c = min(room.width, 460.dp) * .467f; val col = (min(room.width, 460.dp) - c) / 2 - 13.dp; val n = faces.size
    val photo = if (n > 2) 76.dp else min(88.dp, col - 4.dp)
    // Three lines for a name and what the person did, whatever their length: the lower photos keep their place.
    val words = 54.dp * room.text; val second = photo + 4.dp + words
    // Who sits where, in the order they come: beginning and end of the first line, then of the second.
    val start = when (n) { 0 -> emptyList(); 1, 2 -> listOf(faces[0]); else -> listOf(faces[0], if (n == 3) faces[1] else faces[2]) }
    val end = when (n) { 0, 1 -> emptyList(); 2 -> listOf(faces[1]); 3 -> listOf(null, faces[2]); else -> listOf(faces[1], faces[3]) }
    @Composable fun Side(l: List<Face?>) = Box(Modifier.width(col).height(if (n > 2) second * 2 else c), contentAlignment = Alignment.TopCenter) {
        if (n <= 2) l.firstOrNull()?.let { Box(Modifier.align(BiasAlignment(0f, .3f))) { FaceColumn(it, photo, col, he, onOpen) } }
        else l.forEachIndexed { i, f -> if (f != null) Box(Modifier.offset(y = if (i == 0) 0.dp else second)) { FaceColumn(f, photo, col, he, onOpen) } }
    }
    Direction(he) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Side(start)
            cover(c, false)
            Side(end)
        }
    }
}

/** Square photos in the space beside and under the cover. */
@Composable
private fun Tiles(faces: List<Face>, room: PlayerRoom, he: Boolean, cover: @Composable (Dp, Boolean) -> Unit, onOpen: (Face) -> Unit) {
    val all = min(room.width - 32.dp, 440.dp); val c = (all - 8.dp) * .667f; val t = (c - 8.dp) / 2
    Direction(he) {
        Column(Modifier.width(all)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cover(c, false)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (f in faces.take(2)) Tile(f, t, he, onOpen) }
            }
            if (faces.size > 2) { Spacer(Modifier.height(8.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { for (f in faces.drop(2).take(2)) Tile(f, t, he, onOpen) } }
        }
    }
}

// ---------------------------------------------------------------- one person

/** One stop for the remote and for a screen reader: "Noa Arbel, artist, words. Picture". */
@Composable
private fun Modifier.person(f: Face, he: Boolean, onOpen: (Face) -> Unit): Modifier {
    val spoken = listOf(f.name, f.role, stringResource(R.string.person_picture)).filter { it.isNotBlank() }.joinToString(", ")
    return this.clickable(role = Role.Button) { onOpen(f) }.clearAndSetSemantics { contentDescription = spoken; role = Role.Image; onClick { onOpen(f); true } }
}

@Composable
private fun FaceColumn(f: Face, photo: Dp, width: Dp, he: Boolean, onOpen: (Face) -> Unit) {
    Column(Modifier.width(width).clip(RoundedCornerShape(18.dp)).person(f, he, onOpen), horizontalAlignment = Alignment.CenterHorizontally) {
        Photo(f, photo); Spacer(Modifier.height(4.dp))
        // Name and role share three lines.
        var used by remember(f.name) { mutableIntStateOf(1) }
        Name(f, TextAlign.Center, 2) { used = it }
        RoleLine(f, TextAlign.Center, 3 - used)
    }
}

@Composable
private fun Name(f: Face, align: TextAlign, lines: Int, onLines: (Int) -> Unit = {}) = Text(
    f.name, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.bodyMedium.fontSize * 1.2f).byContent(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
    textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { onLines(it.lineCount.coerceIn(1, 2)) }, modifier = Modifier.padding(horizontal = 1.dp),
)

@Composable
private fun RoleLine(f: Face, align: TextAlign, lines: Int) = Text(
    f.role, style = MaterialTheme.typography.bodySmall.copy(lineHeight = MaterialTheme.typography.bodySmall.fontSize * 1.2f), color = if (f.onAir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    fontWeight = if (f.onAir) FontWeight.SemiBold else null, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp),
)

/** A round photo, its upper part (where faces are) kept. Whoever is on air has a ring, inside the photo's own size. */
@Composable
private fun Photo(f: Face, size: Dp) = Box(Modifier.size(size).then(if (f.onAir && !LocalBox.current) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(4.dp) else Modifier)) { Picture(f, Modifier.matchParentSize().clip(CircleShape)) }

@Composable
private fun Picture(f: Face, modifier: Modifier) = PersonPicture(f.name, f.photo, modifier, TOWARDS_TOP)
private val TOWARDS_TOP = BiasAlignment(0f, -.7f)

/** A square photo with a strip for the name and the role. */
@Composable
private fun Tile(f: Face, size: Dp, he: Boolean, onOpen: (Face) -> Unit) {
    Box(Modifier.size(size).clip(RoundedCornerShape(18.dp)).person(f, he, onOpen)) {
        Picture(f, Modifier.matchParentSize())
        CappedText(1.15f) {
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = .66f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(f.name, style = MaterialTheme.typography.labelLarge.byContent(), fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(f.role, style = MaterialTheme.typography.labelMedium, color = if (f.onAir) Color(0xFFFFD45C) else Color(0xFFE2E2EA), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Nobody sings: whoever is on air is the picture. One large, two side by side. (Three or more: the row.) */
@Composable
fun HostPictures(faces: List<Face>, room: PlayerRoom, he: Boolean, onOpen: (Face) -> Unit) = Direction(he) {
    val size = hostSizes(room, faces.size).cover
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        for (f in faces) Column(Modifier.width(size).clip(RoundedCornerShape(24.dp)).person(f, he, onOpen), horizontalAlignment = Alignment.CenterHorizontally) {
            Photo(f, size); Spacer(Modifier.height(8.dp))
            Text(f.name, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(f.role, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}
