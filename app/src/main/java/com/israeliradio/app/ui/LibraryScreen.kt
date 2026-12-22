package com.israeliradio.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.israeliradio.app.R

/** The Library tab: podcasts (unless turned off), your own files, and your recordings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: PlayerViewModel, player: PlayerUi, podcastsOn: Boolean) {
    val sections = buildList { if (podcastsOn) add("podcasts"); add("files"); add("recordings") }
    var current by rememberSaveable { mutableStateOf(sections.first()) }
    val shown = current.takeIf { it in sections } ?: sections.first()
    LaunchedEffect(podcastsOn) { if (current !in sections) current = sections.first() }
    // Each section keeps its place (open folder, search, open show) when you switch between them.
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var podcastOpen by rememberSaveable { mutableStateOf(false) }
    val showOpen = podcastOpen && shown == "podcasts"
    Column(Modifier.fillMaxSize()) {
        // An open show has its own title and back arrow: two headers on top of each other left little room for it.
        if (!showOpen) OnAirTopBar(stringResource(R.string.tab_library))
        if (!showOpen) PrimaryTabRow(selectedTabIndex = sections.indexOf(shown).coerceAtLeast(0), containerColor = androidx.compose.ui.graphics.Color.Transparent) {
            sections.forEach { s ->
                Tab(
                    selected = s == shown, onClick = { current = s },
                    text = {
                        // (Gets smaller instead of losing its end in large text.)
                        TabLabel(stringResource(when (s) { "podcasts" -> R.string.tab_podcasts; "files" -> R.string.my_files; else -> R.string.recordings }), androidx.compose.material3.MaterialTheme.typography.titleSmall)
                    },
                )
            }
        }
        holder.SaveableStateProvider(shown) {
            when (shown) {
                "podcasts" -> PodcastsScreen(vm, player, topBar = false, onShowOpen = { podcastOpen = it })
                "files" -> MyFilesScreen(vm, player)
                else -> RecordingsList(vm, player)
            }
        }
    }
}
