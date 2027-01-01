package com.israeliradio.app.desk

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll as across
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Indication
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What is held down on a phone is opened with the right button of a mouse too. */
fun Modifier.rightClick(on: (() -> Unit)?): Modifier = if (on == null) this else composed { val now by rememberUpdatedState(on); pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; now() } } } } }

fun Modifier.combinedClickable(enabled: Boolean = true, onClickLabel: String? = null, role: Role? = null, onLongClickLabel: String? = null, onLongClick: (() -> Unit)? = null, onDoubleClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier =
    plainCombined(enabled, onClickLabel, role, onLongClickLabel, onLongClick, onDoubleClick, onClick).rightClick(onLongClick)
fun Modifier.combinedClickable(interactionSource: MutableInteractionSource?, indication: Indication?, enabled: Boolean = true, onClickLabel: String? = null, role: Role? = null, onLongClickLabel: String? = null, onLongClick: (() -> Unit)? = null, onDoubleClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier =
    plainCombined(interactionSource, indication, enabled, onClickLabel, role, onLongClickLabel, onLongClick, onDoubleClick, onClick).rightClick(onLongClick)

/** A page that is longer than the window, with a bar at its side that can be pulled. */
fun Modifier.verticalScroll(state: ScrollState, enabled: Boolean = true, flingBehavior: FlingBehavior? = null, reverseScrolling: Boolean = false): Modifier = composed {
    val c = MaterialTheme.colorScheme.onSurface; val scope = rememberCoroutineScope(); val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; var held by remember { mutableStateOf(false) }; var near by remember { mutableStateOf(false) }
    val bar = drawWithContent {
        drawContent(); val most = state.maxValue; if (!enabled || most <= 0 || most == Int.MAX_VALUE) return@drawWithContent
        val h = size.height; val long = (h * h / (h + most)).coerceAtLeast(36.dp.toPx()); val y = (h - long - 8.dp.toPx()) * state.value / most + 4.dp.toPx(); val w = (if (held || near) 8.dp else 6.dp).toPx(); val x = if (rtl) 2.dp.toPx() else size.width - w - 2.dp.toPx()
        drawRoundRect(c.copy(alpha = if (held) .45f else if (near) .32f else .16f), Offset(x, y), Size(w, long), CornerRadius(w / 2))
    }.pointerInput(rtl) { awaitPointerEventScope { while (true) {
        val e = awaitPointerEvent(PointerEventPass.Initial); val p = e.changes.firstOrNull() ?: continue; val side = 12.dp.toPx(); val at = state.maxValue in 1 until Int.MAX_VALUE && (if (rtl) p.position.x < side else p.position.x > size.width - side) && p.position.x in 0f..size.width.toFloat(); near = at && e.type != PointerEventType.Exit
        if (e.type == PointerEventType.Press && at) { held = true; p.consume(); fun to(y: Float) { val f = (y / size.height).coerceIn(0f, 1f); scope.launch { state.scrollTo((f * state.maxValue).toInt()) } }; to(p.position.y); while (true) { val n = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: break; n.consume(); if (!n.pressed) break; to(n.position.y) }; held = false }
    } } }
    bar.scrolls(state, enabled, flingBehavior, reverseScrolling)
}

/** A row that is longer than its place: a mouse pulls it along or turns the wheel over it, and a thin line shows that there is more. */
fun Modifier.horizontalScroll(state: ScrollState, enabled: Boolean = true, flingBehavior: FlingBehavior? = null, reverseScrolling: Boolean = false): Modifier = composed {
    val c = MaterialTheme.colorScheme.onSurface; val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    drawWithContent {
        drawContent(); val most = state.maxValue; if (!enabled || most <= 0 || most == Int.MAX_VALUE) return@drawWithContent
        val w = size.width; val long = (w * w / (w + most)).coerceAtLeast(36.dp.toPx()); val x = (w - long) * state.value / most; drawRoundRect(c.copy(alpha = .22f), Offset(if (rtl) w - long - x else x, size.height - 3.dp.toPx()), Size(long, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
    }.pointerInput(rtl, enabled) { awaitPointerEventScope { while (true) {
        val e = awaitPointerEvent(); if (!enabled || e.type != PointerEventType.Scroll) continue; val d = e.changes.first().scrollDelta; if (d.x != 0f || d.y == 0f || e.changes.any { it.isConsumed }) continue
        // (At its end the wheel goes on to the page.)
        if (if (d.y > 0) state.canScrollForward else state.canScrollBackward) { state.dispatchRawDelta(d.y * 60.dp.toPx()); e.changes.forEach { it.consume() } }
    } } }.draggable(rememberDraggableState { d -> state.dispatchRawDelta(if (rtl) d else -d) }, Orientation.Horizontal, enabled).across(state, enabled, flingBehavior, reverseScrolling)
}
