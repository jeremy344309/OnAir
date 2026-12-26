package com.israeliradio.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.israeliradio.app.ui.theme.Spacing

// The buttons and rows of all pages. On a phone they are Android's own. On a TV there is one rule for
// where the remote is: yellow, with dark words and a white edge.

@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = mainButton(), contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) {
    if (LocalBox.current) BoxButton(onClick, modifier, enabled, colors, null, contentPadding, content) else androidx.compose.material3.Button(onClick, modifier, enabled, colors = colors, contentPadding = contentPadding, content = content)
}

@Composable
fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(), contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) {
    if (LocalBox.current) BoxButton(onClick, modifier, enabled, colors, null, contentPadding, content) else androidx.compose.material3.FilledTonalButton(onClick, modifier, enabled, colors = colors, contentPadding = contentPadding, content = content)
}

@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.outlinedButtonColors(), contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) {
    if (LocalBox.current) BoxButton(onClick, modifier, enabled, colors, ButtonDefaults.outlinedButtonBorder(enabled), contentPadding, content) else androidx.compose.material3.OutlinedButton(onClick, modifier, enabled, colors = colors, contentPadding = contentPadding, content = content)
}

@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.textButtonColors(), contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit) {
    if (LocalBox.current) BoxButton(onClick, modifier, enabled, colors, null, contentPadding, content) else androidx.compose.material3.TextButton(onClick, modifier, enabled, colors = colors, contentPadding = contentPadding, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxButton(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, colors: ButtonColors, border: BorderStroke?, contentPadding: PaddingValues, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }; val here by source.collectIsFocusedAsState(); val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        androidx.compose.material3.Button(
            onClick, modifier, enabled, colors = if (here) ButtonDefaults.buttonColors(c.primary, c.onPrimary) else colors, elevation = null,
            border = if (here) BorderStroke(3.dp, Color.White) else border, // (Yellow around the words needs room.)
            contentPadding = if (contentPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) < 10.dp) PaddingValues(horizontal = 14.dp, vertical = 8.dp) else contentPadding, interactionSource = source, content = content,
        )
    }
}

/** What a row does: opens something, is one of several choices, or is switched on and off. */
sealed interface RowAct { val run: () -> Unit
    class Open(override val run: () -> Unit) : RowAct
    class Choose(val selected: Boolean, override val run: () -> Unit) : RowAct
    class Switch(val on: Boolean, override val run: () -> Unit) : RowAct
}

/** One line of a page or a dialog that can be pressed anywhere. */
@Composable
fun PressRow(act: RowAct, modifier: Modifier = Modifier, enabled: Boolean = true, least: Dp = 56.dp, padding: PaddingValues = PaddingValues(horizontal = Spacing.l, vertical = Spacing.m), content: @Composable RowScope.() -> Unit) {
    val box = LocalBox.current; val source = remember { MutableInteractionSource() }; val focused by source.collectIsFocusedAsState(); val here = box && focused
    val c = MaterialTheme.colorScheme; val shape = RoundedCornerShape(14.dp); val look = if (box) null else LocalIndication.current
    // (Always the same tree: a row that is rebuilt when the remote comes would lose the remote.)
    MaterialTheme(colorScheme = if (!here) c else c.copy(
        primary = c.onPrimary, onPrimary = c.primary, onSurface = c.onPrimary, onSurfaceVariant = c.onPrimary.copy(alpha = .85f), secondaryContainer = c.onPrimary.copy(alpha = .16f), onSecondaryContainer = c.onPrimary,
        surfaceContainerHighest = c.onPrimary.copy(alpha = .16f), outline = c.onPrimary, error = Color(0xFF8C0009),
    )) {
        CompositionLocalProvider(LocalContentColor provides if (here) c.onPrimary else LocalContentColor.current) {
            Row(
                modifier.fillMaxWidth().heightIn(min = least).then(if (here) Modifier.border(3.dp, Color.White, shape).background(c.primary, shape) else Modifier)
                    .then(when (act) {
                        is RowAct.Open -> Modifier.clickable(source, look, enabled = enabled, onClick = act.run)
                        is RowAct.Choose -> Modifier.selectable(act.selected, source, look, enabled, Role.RadioButton, act.run)
                        is RowAct.Switch -> Modifier.toggleable(act.on, source, look, enabled, Role.Switch) { act.run() }
                    }).padding(padding),
                verticalAlignment = Alignment.CenterVertically, content = content,
            )
        }
    }
}
