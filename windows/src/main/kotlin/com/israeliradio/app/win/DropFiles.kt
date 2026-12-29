package com.israeliradio.app.win

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.FrameWindowScope
import com.israeliradio.app.Diag
import com.israeliradio.app.RadioApp
import com.israeliradio.app.ui.PlayerViewModel
import kotlinx.coroutines.launch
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
fun dropped(a: RadioApp, acts: WindowActs, files: List<File>, play: Boolean = false) {
    val c = a.container; Diag.log("app", "${files.size} files were dropped")
    c.appScope.launch {
        for (f in files.take(20)) when {
            f.isDirectory -> { c.localFiles.addFolder(android.provider.DocumentsContract.treeOf(f)); acts.place.value = Place.MEDIA }
            f.extension.lowercase() in setOf("m3u", "m3u8") -> { runCatching { c.tvChannels.previewFile(android.net.Uri.fromFile(f)).let { p -> c.tvChannels.apply(p, p.replaces.isNotEmpty() && com.israeliradio.app.tv.ChannelLists.sure(p.replaces, null)) } }.onFailure { Diag.log("tv", "a dropped list: ${it.javaClass.simpleName}") }; acts.place.value = Place.TV }
            else -> { c.localFiles.addFolder(android.provider.DocumentsContract.treeOf(f.parentFile)); acts.place.value = Place.MEDIA; val it = c.localFiles.files.value.firstOrNull { x -> x.name == f.name }?.toStation(); if (play || files.size == 1) it?.let { s -> c.registry.remember(s); a.player.setMediaItems(listOf(androidx.media3.common.MediaItem.Builder().setMediaId(s.id).build()), 0, androidx.media3.common.C.TIME_UNSET); a.player.playWhenReady = true; a.player.prepare() } }
        }
    }
}
