package com.israeliradio.app.desk

import com.israeliradio.app.ui.overPicture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.israeliradio.app.R
import kotlinx.coroutines.launch

// The shared screens ask for lists, rows and sheets by Android's names; the build gives them these instead (see build.gradle.kts):
// lists with a scroll bar, rows with arrows for the mouse, and sheets that stand in the middle of the window.

@Composable
fun barStyle(): ScrollbarStyle { val c = MaterialTheme.colorScheme.onSurface; return ScrollbarStyle(minimalHeight = 36.dp, thickness = 8.dp, shape = RoundedCornerShape(4.dp), hoverDurationMillis = 250, unhoverColor = c.copy(alpha = .16f), hoverColor = c.copy(alpha = .42f)) }

@Composable
fun LazyColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), reverseLayout: Boolean = false, verticalArrangement: Arrangement.Vertical = Arrangement.Top, horizontalAlignment: Alignment.Horizontal = Alignment.Start, userScrollEnabled: Boolean = true, content: LazyListScope.() -> Unit) {
    Box(modifier, propagateMinConstraints = true) {
        androidx.compose.foundation.lazy.LazyColumn(Modifier, state, contentPadding, reverseLayout, verticalArrangement, horizontalAlignment, userScrollEnabled = userScrollEnabled, content = content)
        if (userScrollEnabled && (state.canScrollForward || state.canScrollBackward)) Box(Modifier.matchParentSize()) { VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp), style = barStyle()) }
    }
}
@Composable
fun LazyVerticalGrid(columns: GridCells, modifier: Modifier = Modifier, state: LazyGridState = rememberLazyGridState(), contentPadding: PaddingValues = PaddingValues(0.dp), verticalArrangement: Arrangement.Vertical = Arrangement.Top, horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, content: LazyGridScope.() -> Unit) {
    Box(modifier, propagateMinConstraints = true) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(columns, Modifier, state, contentPadding, verticalArrangement = verticalArrangement, horizontalArrangement = horizontalArrangement, content = content)
        if (state.canScrollForward || state.canScrollBackward) Box(Modifier.matchParentSize()) { VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp), style = barStyle()) }
    }
}
/** A row of cards: arrows at its ends while the mouse is over it, and it can be pulled along. */
@Composable
fun LazyRow(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), reverseLayout: Boolean = false, horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, verticalAlignment: Alignment.Vertical = Alignment.Top, userScrollEnabled: Boolean = true, content: LazyListScope.() -> Unit) {
    val over = remember { MutableInteractionSource() }; val here by over.collectIsHoveredAsState(); val scope = rememberCoroutineScope(); val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.hoverable(over), propagateMinConstraints = true) {
        androidx.compose.foundation.lazy.LazyRow(Modifier.draggable(rememberDraggableState { d -> state.dispatchRawDelta(if (rtl) d else -d) }, Orientation.Horizontal), state, contentPadding, reverseLayout, horizontalArrangement, verticalAlignment, userScrollEnabled = userScrollEnabled, content = content)
        if (userScrollEnabled) Box(Modifier.matchParentSize()) {
            fun go(by: Float) { scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.width * by) } }
            Arrow(here && state.canScrollBackward, false, Modifier.align(Alignment.CenterStart)) { go(-.8f) }; Arrow(here && state.canScrollForward, true, Modifier.align(Alignment.CenterEnd)) { go(.8f) }
        }
    }
}
@Composable
private fun Arrow(on: Boolean, forward: Boolean, modifier: Modifier, go: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    AnimatedVisibility(on, modifier.padding(horizontal = 6.dp), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.size(38.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable(onClick = go), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_chevron_right), androidx.compose.ui.res.stringResource(if (forward) R.string.row_forward else R.string.row_back), Modifier.size(22.dp).rotate(if (forward != rtl) 0f else 180f), tint = MaterialTheme.colorScheme.onSurface) }
    }
}

/** A panel in the middle of the window, over everything; a click beside it or Esc closes it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(onDismissRequest: () -> Unit, modifier: Modifier = Modifier, sheetState: SheetState? = null, shape: Shape = RoundedCornerShape(24.dp), containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        com.israeliradio.app.win.InPane(620.dp) {
            Surface(modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = 860.dp).padding(vertical = 24.dp).overPicture(24.dp), shape = shape, color = containerColor, shadowElevation = 18.dp, tonalElevation = 0.dp) {
                Box { Column(Modifier.padding(top = 18.dp), content = content); Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { com.israeliradio.app.win.Tool(R.drawable.ic_close, androidx.compose.ui.res.stringResource(R.string.close), size = 34.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onDismissRequest) } } }
        }
    }
}

/** Something longer than its place, with a scroll bar beside it. */
@Composable
fun Scrolls(state: ScrollState, modifier: Modifier = Modifier) { if (state.maxValue in 1 until Int.MAX_VALUE) VerticalScrollbar(rememberScrollbarAdapter(state), modifier.fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp), style = barStyle()) }

/** A window over the page: Esc closes the newest one first, wherever the keys are. */
@Composable
fun Dialog(onDismissRequest: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) { androidx.activity.compose.BackHandler(onBack = onDismissRequest); androidx.compose.ui.window.Dialog(onDismissRequest, properties) { Box(Modifier.overPicture(24.dp), propagateMinConstraints = true) { content() } } }
@Composable
fun AlertDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: @Composable (() -> Unit)? = null, icon: @Composable (() -> Unit)? = null, title: @Composable (() -> Unit)? = null, text: @Composable (() -> Unit)? = null) {
    androidx.activity.compose.BackHandler(onBack = onDismissRequest); androidx.compose.material3.AlertDialog(onDismissRequest, confirmButton, modifier.overPicture(28.dp), dismissButton, icon, title, text)
}
