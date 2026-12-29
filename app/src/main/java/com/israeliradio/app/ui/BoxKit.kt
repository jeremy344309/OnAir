package com.israeliradio.app.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.israeliradio.app.R
import com.israeliradio.app.ui.theme.LocalOnAirStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** True on a TV box: no touch, everything by the remote's arrows. */
val LocalBox = staticCompositionLocalOf { false }

// (Yellow is where the remote is, and how far a programme is; what is only chosen is [secondaryContainer].)
private val BoxColors = darkColorScheme(
    primary = Color(0xFFFFD45C), onPrimary = Color(0xFF241338), primaryContainer = Color(0xFF4A2378), onPrimaryContainer = Color.White,
    secondary = Color(0xFFC9B6F2), onSecondary = Color(0xFF2A1640), secondaryContainer = Color(0xFF4A4566), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF2FB9B9), onTertiary = Color(0xFF04211F), tertiaryContainer = Color(0xFF123F40), onTertiaryContainer = Color(0xFFC9F3F1),
    background = Color(0xFF14122B), onBackground = Color(0xFFF3F0FF), surface = Color(0xFF14122B), onSurface = Color(0xFFF3F0FF), onSurfaceVariant = Color(0xFFC2BBDC),
    surfaceContainerLowest = Color(0xFF0E0C20), surfaceContainerLow = Color(0xFF1B1836), surfaceContainer = Color(0xFF1F1C3D), surfaceContainerHigh = Color(0xFF272347), surfaceContainerHighest = Color(0xFF322D55),
    outline = Color(0xFF8E86AE), outlineVariant = Color(0xFF474167), error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

/** The one look on a TV: dark and calm, larger text, and a bright ring around whatever the remote is on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxTheme(content: @Composable () -> Unit) = RadioTheme("DARK", "NIGHT") {
    val d = LocalDensity.current
    val style = LocalOnAirStyle.current.copy(heroBrush = null, backdrop = null, bar = null, corner = 18.dp, border = 0.dp, hardShadow = 0.dp, glow = false, capsHeaders = false)
    // Read from across a room: nothing under 16 but the words of the menu.
    val t = MaterialTheme.typography
    val type = t.copy(bodySmall = t.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp), labelMedium = t.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp), labelSmall = t.labelSmall.copy(fontSize = 12.2.sp, lineHeight = 15.sp))
    MaterialTheme(colorScheme = BoxColors, typography = type, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(
            LocalBox provides true, androidx.compose.material3.LocalContentColor provides BoxColors.onBackground, LocalOnAirStyle provides style, LocalIndication provides FocusRing, LocalDensity provides Density(d.density, d.fontScale * 1.15f),
            LocalRippleConfiguration provides RippleConfiguration(color = Color.White, rippleAlpha = androidx.compose.material.ripple.RippleAlpha(draggedAlpha = .2f, focusedAlpha = .42f, hoveredAlpha = .1f, pressedAlpha = .3f)),
            content = content,
        )
    }
}

/** Draws a ring around the thing the remote is on. */
private object FocusRing : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Ring(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7

    private class Ring(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private var focus = 0; private var press = 0
        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is FocusInteraction.Focus -> focus++; is FocusInteraction.Unfocus -> focus--
                        is PressInteraction.Press -> press++; is PressInteraction.Release, is PressInteraction.Cancel -> press--
                    }
                    invalidateDraw()
                }
            }
        }
        override fun ContentDrawScope.draw() {
            drawContent()
            if (focus <= 0) return
            val w = 3.dp.toPx(); val r = CornerRadius(minOf(14.dp.toPx(), size.minDimension / 2))
            drawRoundRect(Color.White.copy(alpha = if (press > 0) .28f else .13f), cornerRadius = r)
            drawRoundRect(Color.White, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), r, Stroke(w))
        }
    }
}

/** A card the remote can stand on: yellow with a white edge while it does; only chosen: a yellow bar at its start. OK plays; holding OK opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BoxCard(
    onClick: () -> Unit, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, selected: Boolean = false, shape: Shape = RoundedCornerShape(16.dp), plain: Boolean = false,
    onFocus: () -> Unit = {}, content: @Composable BoxScope.(Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg = when { focused -> c.primary; selected -> c.secondaryContainer; plain -> Color.Transparent; else -> c.surfaceContainerHigh }
    LaunchedEffect(focused) { if (focused) onFocus() }
    val bar = c.primary; val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides if (focused) c.onPrimary else if (selected) c.onSecondaryContainer else c.onSurface) {
        Box(
            modifier.clip(shape).background(bg).then(if (focused) Modifier.border(3.dp, Color.White, shape) else if (selected) Modifier.drawBehind { val w = 4.dp.toPx(); drawRect(bar, Offset(if (rtl) size.width - w else 0f, 0f), Size(w, size.height)) } else Modifier)
                .combinedClickable(source, null, onLongClickLabel = if (onHold != null) stringResource(R.string.more_options) else null, onLongClick = onHold, onClick = onClick),
        ) { content(focused) }
    }
}

/** On a TV box, long text without buttons can be stood on and moved with up and down. Elsewhere it does nothing. */
fun Modifier.boxScroll(state: ScrollableState, onMove: () -> Unit = {}): Modifier = composed {
    if (!LocalBox.current) return@composed Modifier
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 180.dp.toPx() }
    var on by remember { mutableStateOf(false) }
    Modifier.onFocusChanged { on = it.isFocused }
        .onKeyEvent { e ->
            if (!on || e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                Key.DirectionDown -> state.canScrollForward.also { if (it) { onMove(); scope.launch { state.animateScrollBy(step) } } }
                Key.DirectionUp -> state.canScrollBackward.also { if (it) { onMove(); scope.launch { state.animateScrollBy(-step) } } }
                else -> false
            }
        }
        .then(if (on) Modifier.border(2.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(16.dp)) else Modifier)
        .focusable()
}

/** A search box. On a TV box it is a button that opens the keyboard, so passing over it with the arrows doesn't. */
@Composable
fun SearchField(value: String, onValue: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    if (LocalBox.current) {
        var typing by remember { mutableStateOf(false) }
        BoxCard({ typing = true }, modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) { here -> Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_search), null); Spacer(Modifier.width(12.dp))
            Text(value.ifEmpty { hint }, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (here) MaterialTheme.colorScheme.onPrimary else if (value.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        } }
        if (typing) TextDialog(hint, value, hint, KeyboardType.Text, stringResource(R.string.ok_word), { typing = false }, allowEmpty = true) { onValue(it) }
        return
    }
    OutlinedTextField(
        value, onValue, modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onValue("") }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) } },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onDone() }), shape = RoundedCornerShape(28.dp),
    )
}

/** On a TV box: puts the remote on this as soon as it's there (a dialog's first button, a page's main one). */
fun Modifier.boxFirst(first: Boolean = true): Modifier = composed {
    if (!first || !LocalBox.current) return@composed Modifier
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(8) { delay(60); if (runCatching { r.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    Modifier.focusRequester(r)
}

/** Opens a file picker; says so where there is none (some TV boxes) instead of failing. */
fun <I> androidx.activity.compose.ManagedActivityResultLauncher<I, *>.tryLaunch(ctx: android.content.Context, input: I) {
    try { launch(input) } catch (_: android.content.ActivityNotFoundException) { android.widget.Toast.makeText(ctx, ctx.getString(R.string.no_picker_short), android.widget.Toast.LENGTH_LONG).show() }
}
