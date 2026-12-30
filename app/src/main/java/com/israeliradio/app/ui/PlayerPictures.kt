package com.israeliradio.app.ui

import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R

val PlayerLayout.label: Int get() = when (this) {
    PlayerLayout.ROW -> R.string.pic_row; PlayerLayout.AROUND -> R.string.pic_around; PlayerLayout.TILES -> R.string.pic_tiles
    PlayerLayout.LIST -> R.string.pic_list; PlayerLayout.DUO -> R.string.pic_duo; PlayerLayout.LARGE -> R.string.pic_large
}

/** "Pictures in the player": each arrangement as a small drawing, and the two switches about people. */
/** Everything about how the player looks: where the pictures stand, and what moves to the sound. */
@Composable
fun PlayerLook(vm: PlayerViewModel, modifier: Modifier = Modifier, /** opens with the moving pictures */ moving: Boolean = false) {
    var at by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(if (moving) 1 else 0) }
    Column(modifier.fillMaxWidth()) {
        PillSwitch(listOf(stringResource(R.string.set_pictures), stringResource(R.string.viz_title)), at, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { at = it }
        if (at == 0) Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { PicturesInPlayer(vm, title = false) } else VizChooser(vm, title = false)
    }
}
/** What is chosen now, in a few words. */
@Composable
fun playerLookNow(vm: PlayerViewModel): String { val l by vm.playerLayout.collectAsStateWithLifecycle(); val photos by vm.peoplePhotos.collectAsStateWithLifecycle(); val v by vm.visualizer.collectAsStateWithLifecycle()
    return stringResource(if (!photos || l == PlayerLayout.LARGE) PlayerLayout.LARGE.label else if (LocalBox.current) R.string.pic_box_people else l.label) + ", " + stringResource(v.label) }

@Composable
fun PicturesInPlayer(vm: PlayerViewModel, title: Boolean = true) {
    val chosen by vm.playerLayout.collectAsStateWithLifecycle()
    val photos by vm.peoplePhotos.collectAsStateWithLifecycle(); val years by vm.peopleYears.collectAsStateWithLifecycle()
    PicturesChoice(if (photos) chosen else PlayerLayout.LARGE, photos, LocalBox.current, title) { vm.setPlayerLayout(it) }
    SettingsSwitch(stringResource(R.string.photos_short), stringResource(R.string.people_photos_desc), null, photos, best = true, tip = R.string.tip_photos) { vm.setPeoplePhotos(it) }
    SettingsSwitch(stringResource(R.string.years_short), stringResource(R.string.years_where), null, years, best = true, tip = R.string.tip_years) { vm.setPeopleYears(it) }
}

@Composable
fun PicturesChoice(chosen: PlayerLayout, photos: Boolean, box: Boolean, title: Boolean = true, onPick: (PlayerLayout) -> Unit) {
    // A TV has room for one arrangement: people beside the cover, or not.
    val all = if (box) listOf(PlayerLayout.ROW, PlayerLayout.LARGE) else PlayerLayout.entries
    val now = if (box && chosen != PlayerLayout.LARGE) PlayerLayout.ROW else chosen
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title) Text(stringResource(R.string.pictures_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 4.dp))
        if (!photos) Text(stringResource(R.string.pictures_need_photos), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (pair in all.chunked(2)) Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (l in pair) {
                val on = l == now; val can = photos || l == PlayerLayout.LARGE; val c = MaterialTheme.colorScheme
                Column(
                    Modifier.weight(1f).fillMaxHeight().alpha(if (can) 1f else .45f).clip(RoundedCornerShape(20.dp)).background(if (on) c.secondaryContainer else c.surfaceContainerHigh)
                        .border(if (on) 3.dp else 1.dp, if (on) c.primary else c.outlineVariant, RoundedCornerShape(20.dp)).boxFirst(on)
                        .selectable(on, enabled = can, role = Role.RadioButton) { onPick(l) }.padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerLowest), contentAlignment = Alignment.Center) { Drawing(l) }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(if (box && l == PlayerLayout.ROW) R.string.pic_box_people else l.label), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.Bold else null, textAlign = TextAlign.Center, color = if (on) c.onSecondaryContainer else c.onSurface)
                    if (l == PlayerLayout.ROW) BestMark(Modifier.padding(top = 4.dp))
                    if (!box) Text(stringResource(l.whenTo), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = if (on) c.onSecondaryContainer else c.onSurface, modifier = Modifier.padding(top = 4.dp))
                    if (!box) Text(if (l.places == 0) stringResource(R.string.pic_nobody) else if (l.places == 1) stringResource(R.string.pic_one) else stringResource(R.string.pic_up_to_fmt, l.places), style = MaterialTheme.typography.bodySmall, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** When to choose it. */
private val PlayerLayout.whenTo: Int get() = when (this) { PlayerLayout.ROW -> R.string.pic_when_row; PlayerLayout.AROUND -> R.string.pic_when_around; PlayerLayout.TILES -> R.string.pic_when_tiles; PlayerLayout.LIST -> R.string.pic_when_list; PlayerLayout.DUO -> R.string.pic_when_duo; PlayerLayout.LARGE -> R.string.pic_when_large }

private val ORANGE = Color(0xFFF4A259); private val PEOPLE = listOf(Color(0xFFC75D7B), Color(0xFF5A8F7B), Color(0xFF3F7CB5), Color(0xFF8E6BB0))

/** The arrangement in a few shapes: the cover is orange, people are the other colours. */
@Composable
private fun Drawing(l: PlayerLayout) {
    @Composable fun Cover(s: Dp) = Box(Modifier.size(s).clip(RoundedCornerShape(6.dp)).background(ORANGE))
    @Composable fun Dot(i: Int, s: Dp = 17.dp) = Box(Modifier.size(s).clip(CircleShape).background(PEOPLE[i]))
    @Composable fun Square(i: Int, s: Dp) = Box(Modifier.size(s).clip(RoundedCornerShape(5.dp)).background(PEOPLE[i]))
    @Composable fun Line(w: Dp) = Box(Modifier.width(w).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f)))
    val gap = Arrangement.spacedBy(6.dp)
    when (l) {
        PlayerLayout.ROW -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) { Cover(38.dp); Line(30.dp); Row(horizontalArrangement = gap) { for (i in 0..3) Dot(i) } }
        PlayerLayout.AROUND -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Dot(0); Dot(2) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) { Cover(42.dp); Line(30.dp) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Dot(1); Dot(3) }
        }
        PlayerLayout.TILES -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Cover(48.dp); Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Square(0, 22.dp); Square(3, 22.dp) } }
            Square(1, 22.dp)
        }
        PlayerLayout.LIST -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) {
            Cover(36.dp); Line(30.dp)
            for (r in 0..1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (i in 0..1) Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { Dot(r * 2 + i, 13.dp); Line(20.dp) } }
        }
        PlayerLayout.DUO -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { Cover(50.dp); Square(0, 50.dp) }; Line(34.dp) }
        PlayerLayout.LARGE -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) { Cover(66.dp); Line(34.dp) }
    }
}
