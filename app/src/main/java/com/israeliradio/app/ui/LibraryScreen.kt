package com.israeliradio.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R

/** What is yours, each with its name and one line about it. */
enum class LibraryPage(val title: Int, val about: Int, val icon: Int) {
    SAVED(R.string.saved_songs, R.string.lib_saved, R.drawable.ic_heart_border), ARTISTS(R.string.followed_artists, R.string.lib_artists, R.drawable.sym_person),
    LISTENING(R.string.my_listening, R.string.lib_listening, R.drawable.ic_history), RECORDINGS(R.string.recordings, R.string.lib_recordings, R.drawable.ic_record),
    FILES(R.string.my_files, R.string.lib_files, R.drawable.sym_folder),
    /** Saved songs, what you listened to and whom you follow, on one page. */
    SONGS(R.string.my_songs, R.string.lib_songs, R.drawable.ic_heart_border),
    /** Not shown any more; the name stays for screens Android saved before the update. */
    PODCASTS(R.string.tab_media, R.string.lib_files, R.drawable.sym_folder),
}

/** My media: a plain list of what's in it; each opens its own page. */
@Composable
fun LibraryScreen(vm: PlayerViewModel, player: PlayerUi, state: androidx.compose.runtime.MutableState<LibraryPage?> = rememberSaveable { mutableStateOf(null) }) {
    var open by state
    // (Your files and recordings first: they are what this tab is for.)
    val pages = listOf(LibraryPage.FILES, LibraryPage.RECORDINGS, LibraryPage.SONGS)
    val user by vm.user.collectAsStateWithLifecycle()
    // Each page keeps its place (open folder, search, open show) when you come back to it.
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val songs = listOf(LibraryPage.SAVED, LibraryPage.LISTENING, LibraryPage.ARTISTS)
    var part by rememberSaveable { mutableStateOf(0) }
    val page = open?.let { if (it in songs) LibraryPage.SONGS else it }?.takeIf { it in pages }
    val back = { open = null }
    if (page == null) {
        Column(Modifier.fillMaxSize()) {
            OnAirTopBar(stringResource(R.string.tab_media))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                for (p in pages) LibraryRow(p) { open = p }
            }
        }
        return
    }
    BackHandler(onBack = back)
    holder.SaveableStateProvider(page.name) {
        when (page) {
            LibraryPage.SONGS, LibraryPage.SAVED, LibraryPage.ARTISTS, LibraryPage.LISTENING -> {
                val switch: @Composable () -> Unit = { PillSwitch(listOf(stringResource(R.string.songs_saved_short), stringResource(R.string.songs_heard_short), stringResource(R.string.songs_artists_short)), part, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp)) { part = it } }
                holder.SaveableStateProvider("songs$part") { when (part) {
                    0 -> SavedSongsScreen(vm, user.savedSongs, back, stringResource(R.string.my_songs), switch)
                    1 -> ListeningScreen(vm, back, stringResource(R.string.my_songs), switch)
                    else -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(R.string.my_songs), back); switch(); FollowedArtistsList(vm, user.artists, user.savedSongs) }
                } }
            }
            LibraryPage.RECORDINGS -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(page.title), back); RecordingsList(vm, player) }
            LibraryPage.FILES, LibraryPage.PODCASTS -> Column(Modifier.fillMaxSize()) { OnAirTopBar(stringResource(page.title), back); MyFilesScreen(vm, player) }
        }
    }
}

@Composable
private fun LibraryRow(p: LibraryPage, onClick: () -> Unit) {
    val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).padding(end = style.hardShadow, bottom = style.hardShadow).themedFrame(style, shape, if (style.glow) style.borderColor else null).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(p.icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(p.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(p.about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
