package com.israeliradio.app.win

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.FrameWindowScope
import com.israeliradio.app.Diag
import com.israeliradio.app.RadioApp
import com.israeliradio.app.ui.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File

/** A channel list, a folder of music or a song can be dropped on the window. */
@Composable
fun FrameWindowScope.DropFiles(a: RadioApp, vm: PlayerViewModel, acts: WindowActs) {
    LaunchedEffect(window) { runCatching { window.contentPane.dropTarget = DropTarget(window.contentPane, object : DropTargetAdapter() { override fun drop(e: DropTargetDropEvent) {
        val files = runCatching { e.acceptDrop(DnDConstants.ACTION_COPY); @Suppress("UNCHECKED_CAST") (e.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>).also { e.dropComplete(true) } }.getOrElse { e.dropComplete(false); return }; dropped(a, acts, files)
    } }) } }
}
/** Files that came with a drag or by "Open with": songs are played as they are, a folder joins yours, a channel list is shown before it is taken. */
fun dropped(a: RadioApp, acts: WindowActs, files: List<File>) {
    val c = a.container; Diag.log("app", "${files.size} files were dropped"); fun say(t: Int) = android.widget.Toast.makeText(a, a.createConfigurationContext(android.content.res.Configuration().apply { setLocale(uiLocale()) }).resources.getString(t), android.widget.Toast.LENGTH_LONG).show()
    c.appScope.launch {
        files.filter { it.isDirectory }.forEach { c.localFiles.addFolder(android.provider.DocumentsContract.treeOf(it)); acts.go(Place.MEDIA) }
        files.firstOrNull { it.extension.lowercase() in setOf("m3u", "m3u8") }?.let { f -> runCatching { c.tvChannels.previewFile(android.net.Uri.fromFile(f)) }.onSuccess { c.tvChannels.looked.value = "drop" to it }.onFailure { if (it is com.israeliradio.app.tv.LockedList) c.tvChannels.asking.value = "drop" to it else say(com.israeliradio.app.ui.problemText(it as? Exception ?: Exception(it))) } }
        val songs = files.filter { it.isFile && it.extension.lowercase() in SONGS }.take(200).sortedBy { it.name.lowercase() }; if (songs.isEmpty()) { if (files.none { it.isDirectory || it.extension.lowercase() in setOf("m3u", "m3u8") }) withContext(Dispatchers.Main) { say(com.israeliradio.app.R.string.drop_unknown) }; return@launch }
        val l = songs.map { f -> val tree = android.provider.DocumentsContract.treeOf(f.parentFile); com.israeliradio.app.data.LocalFile(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.idOf(f)).toString(), f.name, f.parentFile.name, size = f.length(), modified = f.lastModified()).toStation() }
        withContext(Dispatchers.Main) { l.forEach { c.registry.remember(it) }; a.player.setMediaItems(l.map { androidx.media3.common.MediaItem.Builder().setMediaId(it.id).build() }, 0, androidx.media3.common.C.TIME_UNSET); a.player.playWhenReady = true; a.player.prepare() }
    }
}
private val SONGS = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "aif", "aiff", "ape", "wv", "mka", "mp4", "mkv", "webm", "avi", "mov")
