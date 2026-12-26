package com.israeliradio.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/** What was just done, for a few seconds at the bottom of the screen, with the way back. */
object UndoNotes {
    class Note(val text: String, val undo: (() -> Unit)?)
    val now = MutableStateFlow<Note?>(null)
    fun say(text: String, undo: (() -> Unit)? = null) { now.value = Note(text, undo) }
}

@Composable
fun UndoBar(modifier: Modifier = Modifier, /** false: a remote can't get there in time, so only the words show */ button: Boolean = true) {
    val note by UndoNotes.now.collectAsStateWithLifecycle()
    // (The words stay while the bar fades away.)
    var last by remember { mutableStateOf<UndoNotes.Note?>(null) }; if (note != null) last = note
    val access = LocalContext.current.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    LaunchedEffect(note) { val n = note ?: return@LaunchedEffect
        val ms = if (android.os.Build.VERSION.SDK_INT >= 29) access?.getRecommendedTimeoutMillis(8_000, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS) ?: 8_000 else 8_000
        delay(ms.toLong()); UndoNotes.now.compareAndSet(n, null) }
    AnimatedVisibility(note != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        val n = last ?: return@AnimatedVisibility
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 6.dp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(Modifier.heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(n.text, color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                if (button && n.undo != null) androidx.compose.material3.TextButton(onClick = { UndoNotes.now.value = null; n.undo.invoke() }) { Text(stringResource(R.string.undo), color = MaterialTheme.colorScheme.inversePrimary) }
            }
        }
    }
}
