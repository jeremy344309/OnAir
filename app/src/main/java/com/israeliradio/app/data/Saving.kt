package com.israeliradio.app.data

import android.content.Context
import com.israeliradio.app.Diag
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Puts [new] in this file's place in one step. If that can't be done, the file stays as it was: it is
 * never deleted first, or a full disk could cost what was saved before.
 */
fun File.replaceWith(new: File) {
    try {
        try { Files.move(new.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(new.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING) }
    } catch (e: IOException) { new.delete(); throw e }
}

/** Saves [text] here by way of a second file, which reaches the disk before it takes this one's place. */
fun File.saveText(text: String) {
    val tmp = File(path + ".tmp")
    try {
        tmp.outputStream().use { o -> o.write(text.toByteArray()); o.flush(); runCatching { o.fd.sync() } }
    } catch (e: IOException) { tmp.delete(); throw e }
    replaceWith(tmp)
}

/** Says that something you chose couldn't be saved (most often the storage is full), at most once a minute. */
object SaveTrouble {
    @Volatile private var saidAt = 0L
    fun say(context: Context, what: String, e: Throwable) {
        Diag.log("app", "couldn't save $what: ${e.javaClass.simpleName}")
        val now = android.os.SystemClock.elapsedRealtime()
        if (saidAt != 0L && now - saidAt < 60_000) return
        saidAt = now
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { android.widget.Toast.makeText(context, com.israeliradio.app.playback.AppLanguage.wrap(context).getString(com.israeliradio.app.R.string.not_saved), android.widget.Toast.LENGTH_LONG).show() }
        }
    }
}
