package com.israeliradio.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R
import com.israeliradio.app.data.LocalFile
import com.israeliradio.app.ui.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Your own music: pick folders on the phone, and play their music files (and the sound of video
 * files), folder by folder, picking up where you left off.
 */
@Composable
fun MyFilesScreen(vm: PlayerViewModel, player: PlayerUi) {
    val lib = vm.localFiles
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { lib.load() }
    val files by lib.files.collectAsStateWithLifecycle()
    val folders by lib.folders.collectAsStateWithLifecycle()
    val lost by lib.lost.collectAsStateWithLifecycle()
    val scanning by lib.scanning.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        // App-wide scope: leaving this screen mid-scan must not lose the folder.
        if (uri != null) vm.inApp { lib.addFolder(uri) }
    }
    var bySound by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = folder != null || bySound) { if (bySound) bySound = false else folder = null }
    if (bySound && files.isNotEmpty()) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { bySound = false }) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
                Text(stringResource(R.string.files_by_sound), style = MaterialTheme.typography.titleMedium)
            }
            FilesBySound(vm, player)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (folders.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.sym_library_music), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.padding(Spacing.s))
                Text(stringResource(R.string.my_files_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(Spacing.s))
                FilledTonalButton(onClick = { pick.tryLaunch(ctx, null) }) { Text(stringResource(R.string.my_files_add)) }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, stringResource(R.string.my_files_search), Modifier.weight(1f))
        }
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.l), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.s),
        ) {
            FilledTonalButton(onClick = { pick.tryLaunch(ctx, null) }) { Text(stringResource(R.string.my_files_add_short)) }
            FilledTonalButton(onClick = { vm.inApp { lib.rescan() } }, enabled = !scanning) { Text(stringResource(R.string.my_files_scan_again)) }
        }
        val limited by lib.limited.collectAsStateWithLifecycle()
        if (limited) Text(stringResource(R.string.scan_limit_fmt, com.israeliradio.app.data.LocalFiles.MAX_FILES), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s))
        if (lost.isNotEmpty() && !scanning) LostFilesNotice(lost.size, onChoose = { pick.tryLaunch(ctx, null) }, onRemove = { vm.inApp { lib.removeLost() } })
        val q = query.trim()
        val shownFolders = remember(files) { lib.byFolder(files) }
        val list: List<LocalFile> = when {
            q.isNotEmpty() -> files.filter { it.name.contains(q, true) || it.folder.contains(q, true) }
            folder != null -> files.filter { it.folderKey == folder }
            shownFolders.size <= 1 -> files
            else -> emptyList()
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            if (q.isEmpty() && folder == null && files.isNotEmpty()) item(key = "bysound") {
                NavRow(stringResource(R.string.files_by_sound), iconRes = R.drawable.sym_mood, subtitle = stringResource(R.string.files_by_sound_desc)) { bySound = true }
            }
            if (q.isEmpty() && folder == null && shownFolders.size > 1) {
                items(shownFolders, key = { "f:" + it.first }) { (f, name, l) ->
                    val n = l.size
                    NavRow(name, iconRes = R.drawable.sym_folder,
                        subtitle = stringResource(R.string.my_files_count_fmt, n)) { folder = f }
                }
            }
            items(list, key = { it.uri }) { f ->
                val current = player.station?.id == f.id
                Row(
                    Modifier.fillMaxWidth().then(if (f.id in lost) Modifier.alpha(.45f) else Modifier).clickable { vm.play(f.toStation()) }
                        .background(if (current) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(horizontal = Spacing.l, vertical = Spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val facts = rememberFileFacts(f.uri)
                    FileCover(facts, 48.dp, 10.dp, f.isVideo)
                    Spacer(Modifier.width(Spacing.l))
                    Column(Modifier.weight(1f)) {
                        Text(facts?.title ?: f.title, style = androidx.compose.material3.LocalTextStyle.current.byContent(), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(facts?.artist?.let(::own) ?: f.folder.ifEmpty { null }, f.name.substringAfterLast('.', "").uppercase().ifEmpty { null },
                            if (f.isVideo) stringResource(R.string.my_files_sound_only) else null).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (files.isEmpty() && !scanning) item { MessageBox(stringResource(R.string.my_files_none_found)) }
            // The folders you chose, always removable (also one with no sub-folders or no playable files).
            if (q.isEmpty() && folder == null) {
                item(key = "chosen") {
                    Text(stringResource(R.string.my_files_folders), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = Spacing.l, top = Spacing.xl, bottom = Spacing.s))
                }
                items(folders, key = { "t:$it" }) { t ->
                    Row(Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.sym_folder), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Spacing.m))
                        Text(lib.folderName(t), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { removing = t }) { Text(stringResource(R.string.remove_folder)) }
                    }
                }
            }
        }
    }
    removing?.let { t ->
        AlertDialog(
            onDismissRequest = { removing = null },
            text = { Text(stringResource(R.string.my_files_remove_confirm_fmt, lib.folderName(t))) },
            confirmButton = { TextButton(onClick = { removing = null; vm.inApp { lib.removeFolder(t) } }) { Text(stringResource(R.string.remove_folder)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Some files can't be opened: says so, and offers the two things that help. */
@Composable
private fun LostFilesNotice(count: Int, onChoose: () -> Unit, onRemove: () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
    ) {
        Column(Modifier.padding(Spacing.l)) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.my_files_lost, count, count), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.s)) {
                TextButton(onClick = onChoose) { Text(stringResource(R.string.my_files_choose_again)) }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.my_files_remove_lost)) }
            }
            Text(stringResource(R.string.lost_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}
