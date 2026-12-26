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
class PlayerRoom(val width: Dp, val height: Dp, /** the phone's text size */ val text: Float, /** a visualizer strip under the cover */ val strip: Boolean, /** a file of yours: the seek bar needs room too */ val file: Boolean)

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

/** Sizes for the row under the title: everything down to the tabs stays in sight, on small phones too. */
class RowSizes(val cover: Dp, val photo: Dp, val people: Dp)
fun rowSizes(room: PlayerRoom, n: Int, list: Boolean): RowSizes {
    val t = room.text; var photo = if (n in 1..2) 96.dp else min(80.dp, (room.width - 42.dp) / 4 - 8.dp)
    // (The room kept for the people is the same for two and for four, so the cover never changes its size between songs.)
    fun people(): Dp = if (list) 16.dp + maxOf(72.dp, 44.dp * t) * (if (t <= 1.15f) 2 else 4) else 16.dp + min(80.dp, (room.width - 42.dp) / 4 - 8.dp) + 8.dp + 48.dp * t
    fun cover(strip: Dp, people: Dp) = room.height - strip - 12.dp - (56.dp * t) - 12.dp - people - 56.dp - (if (room.file) 96.dp else 0.dp) - 36.dp
    var p = people(); var s = min(min(room.width * .58f, room.width - 64.dp), cover(if (room.strip) 34.dp else 0.dp, p))
    if (s < COVER_LEAST) { if (!list && n > 2) { photo = min(photo, 64.dp) }; if (n in 1..2) photo = 80.dp; s = COVER_LEAST; p = people() }
    return RowSizes(s, photo, p)
}
/** The buttons on the cover need this much. */
internal val COVER_LEAST = 177.dp

/**
 * @param cover draws the cover in a size, with the play buttons on it or not
 * @param buttons previous, play and next, beside the cover
 */
@Composable
fun CoverAndPeople(
    layout: PlayerLayout, room: PlayerRoom, faces: List<Face>, searching: Boolean, he: Boolean,
    cover: @Composable (Dp, Boolean) -> Unit, buttons: @Composable () -> Unit, title: @Composable () -> Unit, onOpen: (Face) -> Unit,
) {
    val n = faces.size
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // (Decided for as many as may come, so the cover keeps its size when they do.)
        when (val l = layoutFor(layout, room, if (n == 0 && searching) layout.places else n)) {
            PlayerLayout.LARGE -> { cover(min(room.width - 64.dp, room.height - 216.dp - 66.dp * room.text - (if (room.file) 96.dp else 0.dp)).coerceIn(COVER_LEAST, 340.dp), true); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.ROW, PlayerLayout.LIST -> {
                val z = rowSizes(room, n, l == PlayerLayout.LIST)
                if (n == 0 && !searching) { cover(min(room.width - 64.dp, z.cover + z.people).coerceAtMost(340.dp), true); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(16.dp)) }
                else {
                    cover(z.cover, true); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().heightIn(min = z.people - 16.dp), contentAlignment = Alignment.TopCenter) {
                        if (l == PlayerLayout.ROW) FaceRow(faces, z.photo, room.width, he, onOpen) else FaceList(faces, room, he, onOpen)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            PlayerLayout.AROUND -> if (n == 0 && !searching) { cover((room.width * .467f + 72.dp).coerceAtMost(280.dp), true); Spacer(Modifier.height(24.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else { Around(faces, room, he, cover, buttons, onOpen); Spacer(Modifier.height(10.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.TILES -> if (n == 0 && !searching) { cover((room.width * .64f).coerceAtMost(300.dp), true); Spacer(Modifier.height(24.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else { Tiles(faces, room, he, cover, buttons, onOpen); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(12.dp)) }
            PlayerLayout.DUO -> if (n == 0 && !searching) { cover((room.width * .64f).coerceAtMost(300.dp), true); Spacer(Modifier.height(12.dp)); title(); Spacer(Modifier.height(12.dp)) }
            else {
                val s = min((room.width - 42.dp) / 2, 220.dp)
                Direction(he) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { cover(s, false); if (n > 0) Tile(faces[0], s, he, onOpen) else Box(Modifier.size(s)) } }
                Spacer(Modifier.height(12.dp)); buttons(); Spacer(Modifier.height(10.dp)); title(); Spacer(Modifier.height(12.dp))
            }
        }
    }
}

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

/** The cover in the middle, one or two people on each side of it, the buttons under it. */
@Composable
private fun Around(faces: List<Face>, room: PlayerRoom, he: Boolean, cover: @Composable (Dp, Boolean) -> Unit, buttons: @Composable () -> Unit, onOpen: (Face) -> Unit) {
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
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Side(start)
            Column(horizontalAlignment = Alignment.CenterHorizontally) { cover(c, false); Spacer(Modifier.height(12.dp)); buttons() }
            Side(end)
        }
    }
}

/** Square photos in the space beside and under the cover. */
@Composable
private fun Tiles(faces: List<Face>, room: PlayerRoom, he: Boolean, cover: @Composable (Dp, Boolean) -> Unit, buttons: @Composable () -> Unit, onOpen: (Face) -> Unit) {
    val all = min(room.width - 32.dp, 440.dp); val c = (all - 8.dp) * .667f; val t = (c - 8.dp) / 2
    Direction(he) {
        Column(Modifier.width(all)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cover(c, false)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (f in faces.take(2)) Tile(f, t, he, onOpen) }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                faces.getOrNull(2)?.let { Tile(it, t, he, onOpen); Spacer(Modifier.width(8.dp)) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { buttons() }
            }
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
private fun Picture(f: Face, modifier: Modifier) = AsyncImage(
    model = f.photo, contentDescription = null, contentScale = ContentScale.Crop, alignment = TOWARDS_TOP, modifier = modifier.background(MaterialTheme.colorScheme.secondaryContainer),
    onError = { photoFailed(f.photo as? String, it.result.throwable) },
)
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
    val size = if (faces.size == 1) min(room.width * .56f, room.height * .42f).coerceIn(140.dp, 240.dp) else min((room.width - 60.dp) / 2, room.height * .32f).coerceIn(110.dp, 170.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        for (f in faces) Column(Modifier.width(size).clip(RoundedCornerShape(24.dp)).person(f, he, onOpen), horizontalAlignment = Alignment.CenterHorizontally) {
            Photo(f, size); Spacer(Modifier.height(8.dp))
            Text(f.name, style = MaterialTheme.typography.titleMedium.byContent(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(f.role, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}
