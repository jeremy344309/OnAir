package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.ui.theme.Look
import com.israeliradio.app.ui.theme.Spacing

/** A look's name, a line about it and the colours its little preview shows. */
private data class LookCard(val look: Look, val name: Int, val desc: Int, val bg: Color, val card: Color, val dots: List<Color>)

private val CARDS = listOf(
    LookCard(Look.WALLPAPER, R.string.look_wallpaper, R.string.look_wallpaper_desc, Color(0xFFE7E0EC), Color(0xFF6750A4), listOf(Color(0xFF7D5260), Color(0xFF625B71), Color(0xFFB69DF8))),
    LookCard(Look.NIGHT, R.string.look_night, R.string.look_night_desc, Color(0xFF14122B), Color(0xFF4A2378), listOf(Color(0xFFFFD45C), Color(0xFFFF7A1A), Color(0xFF2FB9B9))),
    LookCard(Look.DAY, R.string.look_day, R.string.look_day_desc, Color(0xFFF5F3FA), Color(0xFFE8641E), listOf(Color(0xFF4A2378), Color(0xFFFF7A1A), Color(0xFFF2C200))),
    LookCard(Look.STUDIO, R.string.look_studio, R.string.look_studio_desc, Color(0xFFFAFAF7), Color(0xFF111111), listOf(Color(0xFF111111), Color(0xFFDDDDD6), Color(0xFFE5341D))),
    LookCard(Look.RETRO, R.string.look_retro, R.string.look_retro_desc, Color(0xFFEFDDB8), Color(0xFF5A3A24), listOf(Color(0xFFC7522A), Color(0xFFE3A72F), Color(0xFF6B7A3A))),
    LookCard(Look.NEON, R.string.look_neon, R.string.look_neon_desc, Color(0xFF05050A), Color(0xFF1A0F2E), listOf(Color(0xFF00F0FF), Color(0xFFFF2BD6), Color(0xFF7CFF6B))),
    LookCard(Look.SEA, R.string.look_sea, R.string.look_sea_desc, Color(0xFFFFFFFF), Color(0xFF0E5A8A), listOf(Color(0xFF3CC2C8), Color(0xFFD9663F), Color(0xFFF4EFE4))),
    LookCard(Look.BLOCKS, R.string.look_blocks, R.string.look_blocks_desc, Color(0xFFFFF6D6), Color(0xFF1F5BFF), listOf(Color(0xFFFF3B30), Color(0xFFFFD400), Color(0xFF2BD67B))),
)

/** The name of a look, for the Settings row. */
@Composable
fun lookName(look: String): String = stringResource(CARDS.firstOrNull { it.look == Look.of(look) }?.name ?: R.string.look_wallpaper)

/** Settings → Appearance → Theme: a preview card per look, then light/dark and the player background. */
@Composable
fun ThemePage(vm: PlayerViewModel) {
    val look by vm.look.collectAsStateWithLifecycle()
    val mode by vm.theme.collectAsStateWithLifecycle()
    val living by vm.livingBackground.collectAsStateWithLifecycle()
    val mood by vm.moodBackground.collectAsStateWithLifecycle()
    val insights by vm.musicInsights.collectAsStateWithLifecycle()
    var askMode by remember { mutableStateOf(false) }
    val current = Look.of(look)

    SettingsNote(stringResource(R.string.look_intro) + " " + stringResource(R.string.look_press))
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l).selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        CARDS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                row.forEach { c -> LookPreview(c, c.look == current, Modifier.weight(1f)) { vm.setLook(c.look.name) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Spacer(Modifier.height(Spacing.l))
    val modeOptions = listOf(
        ChoiceOption("SYSTEM", stringResource(R.string.theme_system), best = stringResource(R.string.theme_system_best)),
        ChoiceOption("LIGHT", stringResource(R.string.theme_light)),
        ChoiceOption("DARK", stringResource(R.string.theme_dark)),
    )
    val backgrounds = listOf(
        ChoiceOption("mood", stringResource(R.string.bg_mood), stringResource(if (insights) R.string.mood_bg_desc else R.string.mood_bg_needs_insights), stringResource(R.string.bg_best)),
        ChoiceOption("on", stringResource(R.string.bg_on), stringResource(R.string.living_bg_desc)),
        ChoiceOption("off", stringResource(R.string.off_word), stringResource(R.string.tip_living)),
    )
    val background = if (!living) "off" else if (mood) "mood" else "on"; var askBack by remember { mutableStateOf(false) }
    SettingsGroup(null) {
        // Only "My wallpaper" can be light or dark; the other looks are one or the other by design.
        if (current == Look.WALLPAPER) {
            SettingsRow(stringResource(R.string.theme_title), modeOptions.firstOrNull { it.value == mode }?.label, R.drawable.sym_dark_mode) { askMode = true }
            SettingsDivider()
        }
        SettingsRow(stringResource(R.string.living_bg), if (background == "mood" && !insights) stringResource(R.string.bg_on) + ". " + stringResource(R.string.mood_bg_needs_insights) else backgrounds.first { it.value == background }.label, R.drawable.ic_graphic_eq) { askBack = true }
    }
    if (askBack) ChoiceDialog(stringResource(R.string.living_bg), backgrounds, background, { askBack = false }) { vm.setLivingBackground(it != "off"); if (it != "off") vm.setMoodBackground(it == "mood") }
    if (askMode) ChoiceDialog(stringResource(R.string.theme_title), modeOptions, mode, { askMode = false }) { vm.setTheme(it) }
}

@Composable
private fun LookPreview(c: LookCard, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onPick)
            .padding(Spacing.s),
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(c.bg)) {
            Box(Modifier.padding(8.dp).fillMaxWidth().height(22.dp).clip(RoundedCornerShape(8.dp)).background(c.card))
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                c.dots.forEach { d ->
                    Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(d).border(0.5.dp, Color(0x33000000), RoundedCornerShape(5.dp)))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(c.name), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            RadioButton(selected = selected, onClick = null)
        }
        Text(stringResource(c.desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, minLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(1.dp))
    }
}
