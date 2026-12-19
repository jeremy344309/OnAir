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
import androidx.compose.material3.TextButton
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
import com.israeliradio.app.playback.EqPresets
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

/** Equalizer: on/off, presets and 10 band sliders. */
@Composable
fun EqualizerPanel(vm: PlayerViewModel) {
    // A frequency scale (low notes on the left, sliders up = louder) reads the same in every language.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        EqualizerPanelLtr(vm)
    }
}

@Composable
private fun EqualizerPanelLtr(vm: PlayerViewModel) {
    val eq by vm.eq.collectAsStateWithLifecycle()
    val hebrew = isHebrew()
    // Sliders move freely; the setting is saved when a slider is let go.
    val gains = remember(eq) { mutableStateListOf<Float>().apply { addAll(eq.gains) } }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.eq_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = eq.enabled, onCheckedChange = { vm.setEq(eq.copy(enabled = it)) })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EqPresets.ALL.forEach { p ->
                FilterChip(
                    selected = eq.preset == p.id,
                    onClick = { vm.setEq(EqSettings(enabled = true, preset = p.id, gains = p.gains)) },
                    label = { Text(p.label(hebrew)) },
                )
            }
            if (eq.preset == "custom") androidx.compose.material3.SuggestionChip(onClick = {}, enabled = false, label = { Text(stringResource(R.string.eq_custom)) })
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            EqPresets.BANDS.forEachIndexed { i, hz ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    val g = gains.getOrElse(i) { 0f }
                    Text((if (g > 0) "+" else "") + g.roundToInt(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Box(Modifier.height(200.dp), contentAlignment = Alignment.Center) {
                        Slider(
                            value = g,
                            onValueChange = { gains[i] = (it * 2).roundToInt() / 2f },
                            onValueChangeFinished = { vm.setEq(EqSettings(enabled = true, preset = "custom", gains = gains.toList())) },
                            valueRange = -EqPresets.MAX_DB..EqPresets.MAX_DB,
                            enabled = true,
                            modifier = Modifier.vertical().width(200.dp),
                        )
                    }
                    Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.setEq(EqSettings(enabled = eq.enabled, preset = "flat", gains = List(10) { 0f })) }) {
                Text(stringResource(R.string.eq_reset))
            }
        }
    }
}
