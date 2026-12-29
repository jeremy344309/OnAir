package com.israeliradio.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/** A mouse that moves over a picture brings its buttons back, as a tap does. */
internal fun Modifier.mouseHere(on: () -> Unit): Modifier = composed {
    val now by rememberUpdatedState(on)
    pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Move && e.changes.any { it.type == PointerType.Mouse && !it.pressed && it.position != it.previousPosition }) now() } } }
}
