package com.israeliradio.app.desk

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/** The library's own ones, for those here that carry the same names. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.plainCombined(enabled: Boolean, onClickLabel: String?, role: Role?, onLongClickLabel: String?, onLongClick: (() -> Unit)?, onDoubleClick: (() -> Unit)?, onClick: () -> Unit) = this.combinedClickable(enabled = enabled, onClickLabel = onClickLabel, role = role, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onDoubleClick = onDoubleClick, onClick = onClick)
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.plainCombined(source: MutableInteractionSource?, indication: Indication?, enabled: Boolean, onClickLabel: String?, role: Role?, onLongClickLabel: String?, onLongClick: (() -> Unit)?, onDoubleClick: (() -> Unit)?, onClick: () -> Unit) = this.combinedClickable(interactionSource = source, indication = indication, enabled = enabled, onClickLabel = onClickLabel, role = role, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onDoubleClick = onDoubleClick, onClick = onClick)
internal fun Modifier.scrolls(state: ScrollState, enabled: Boolean, fling: FlingBehavior?, reverse: Boolean) = this.verticalScroll(state, enabled, fling, reverse)
