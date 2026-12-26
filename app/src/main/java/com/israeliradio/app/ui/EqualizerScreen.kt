package com.israeliradio.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.EqSettings
import com.israeliradio.app.playback.AudioOutput
import com.israeliradio.app.playback.EqPresets
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/** Turns a horizontal composable on its side (for the vertical EQ sliders). */
private fun Modifier.vertical() = this
    .graphicsLayer { rotationZ = 270f }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints(
                minWidth = constraints.minHeight, maxWidth = constraints.maxHeight,
                minHeight = constraints.minWidth, maxHeight = constraints.maxWidth,
            ),
        )
        layout(placeable.height, placeable.width) {
            placeable.place(-(placeable.width / 2 - placeable.height / 2), -(placeable.height / 2 - placeable.width / 2))
        }
    }

@Composable
fun outputName(o: AudioOutput): String = when (o.kind) {
    AudioOutput.Kind.SPEAKER -> stringResource(R.string.output_speaker)
    AudioOutput.Kind.WIRED -> stringResource(R.string.output_wired)
    AudioOutput.Kind.CAR -> stringResource(R.string.android_auto)
    AudioOutput.Kind.BLUETOOTH -> o.name ?: "Bluetooth"
}

private fun outputIcon(o: AudioOutput) = when (o.kind) {
    AudioOutput.Kind.SPEAKER -> R.drawable.sym_volume_up
    AudioOutput.Kind.WIRED -> R.drawable.sym_headphones
    AudioOutput.Kind.CAR -> R.drawable.sym_directions_car
    AudioOutput.Kind.BLUETOOTH -> R.drawable.sym_earbuds
}

/** Equalizer: on/off, presets and 10 band sliders. */
@Composable
fun EqualizerPanel(vm: PlayerViewModel) {
    val base by vm.eq.collectAsStateWithLifecycle()
    val own by vm.eqOutputs.collectAsStateWithLifecycle()
    val now by vm.audioOutput.collectAsStateWithLifecycle()
    // Opens on what is playing now; any other output can be picked and set in advance.
    var picked by remember(now.key) { androidx.compose.runtime.mutableStateOf(now) }
    val eq = own[picked.key] ?: base
    fun save(s: EqSettings) { vm.setEq(picked.key, s) }
    // Sliders set by hand would go: on a phone there is an Undo, on a TV it is asked first.
    val box = LocalBox.current; var instead by remember { androidx.compose.runtime.mutableStateOf<EqSettings?>(null) }
    fun replace(s: EqSettings) { if (box && eq.preset == "custom") instead = s else vm.setEqPreset(picked.key, eq, s) }
    instead?.let { x -> AskFirst(stringResource(R.string.eq_replace_ask), stringResource(R.string.eq_replace_btn), { instead = null }) { save(x) } }
    val hebrew = isHebrew()
    // Sliders move freely; the setting is saved when a slider is let go.
    val gains = remember(eq) { mutableStateListOf<Float>().apply { addAll(eq.gains) } }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.eq_desc) + " " + stringResource(R.string.eq_best_off), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = eq.enabled, onCheckedChange = { save(eq.copy(enabled = it)) })
        }
        // Each output keeps its own settings.
        val known = remember(own.keys, now) {
            (listOf(now, AudioOutput.SPEAKER, AudioOutput.WIRED, AudioOutput.CAR) + own.keys.filter { it.startsWith("bt:") }.map { AudioOutput.bluetooth(it.removePrefix("bt:")) }).distinctBy { it.key }
        }
        Text(
            stringResource(R.string.eq_output_now_fmt, outputName(now)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            known.forEach { o ->
                FilterChip(
                    selected = picked.key == o.key, onClick = { picked = o }, label = { Text(outputName(o)) },
                    leadingIcon = { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(outputIcon(o)), null, Modifier.size(18.dp)) },
                )
            }
        }
        Text(stringResource(R.string.eq_output_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EqPresets.ALL.forEach { p ->
                FilterChip(
                    selected = eq.preset == p.id,
                    onClick = { replace(EqSettings(enabled = true, preset = p.id, gains = p.gains)) },
                    label = { Text(p.label(hebrew)) },
                )
            }
            if (eq.preset == "custom") androidx.compose.material3.SuggestionChip(onClick = {}, enabled = false, label = { Text(stringResource(R.string.eq_custom)) })
        }
        // When this sound is the right one.
        Text(stringResource(when (eq.preset) { "custom" -> R.string.eq_when_custom; "flat" -> R.string.eq_when_flat; "bass" -> R.string.eq_when_bass; "treble" -> R.string.eq_when_treble; "vocal" -> R.string.eq_when_voice; "car" -> R.string.eq_when_car; "night" -> R.string.eq_when_night; else -> R.string.eq_when_music }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (!box) UndoBar()
        Spacer(Modifier.height(12.dp))
        // A frequency scale (low notes on the left, sliders up = louder) reads the same in every language.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            EqPresets.BANDS.forEachIndexed { i, hz ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    val g = gains.getOrElse(i) { 0f }
                    Text((if (g > 0) "+" else "") + g.roundToInt(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Box(Modifier.height(200.dp), contentAlignment = Alignment.Center) {
                        Slider(
                            value = g,
                            onValueChange = { gains[i] = (it * 2).roundToInt() / 2f },
                            onValueChangeFinished = { save(EqSettings(enabled = true, preset = "custom", gains = gains.toList())) },
                            valueRange = -EqPresets.MAX_DB..EqPresets.MAX_DB,
                            enabled = true,
                            modifier = Modifier.vertical().width(200.dp),
                        )
                    }
                    Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = MaterialTheme.typography.labelSmall)
                }
            }
        } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
            // A headset you no longer have.
            val name = outputName(picked); if (picked.key in own && picked.key.startsWith("bt:") && picked.key != now.key) TextButton(onClick = { vm.forgetEq(picked.key, name); picked = now }) { Text(stringResource(R.string.eq_forget)) }
            TextButton(onClick = { replace(EqSettings(enabled = eq.enabled, preset = "flat", gains = List(10) { 0f })) }) {
                Text(stringResource(R.string.eq_reset))
            }
        }
    }
}
