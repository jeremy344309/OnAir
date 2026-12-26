package com.israeliradio.app.ui

import com.israeliradio.app.R

/** Why something didn't work, in words anyone understands and in the app's language. The technical text stays in the log. */
internal fun plainReason(message: String?): Int {
    val m = message.orEmpty().lowercase()
    fun has(vararg w: String) = w.any { it in m }
    return when {
        has("not an onair backup", "damaged backup", "no settings", "too big to be an onair") -> R.string.reason_not_backup
        has("newer version of onair") -> R.string.reason_newer
        has("nothing was changed", "prepare the restore") -> R.string.reason_restore
        has("can't be recorded") -> R.string.reason_format
        has("keeps closing", "no variant") -> R.string.reason_station_closes
        has("couldn't read the file") -> R.string.reason_unreadable
        has("a different app", "different key") -> R.string.reason_not_ours
        has("isn't ready yet") -> R.string.reason_not_ready
        has("not an app file", "incomplete download", "not newer than", "unexpected version", "file too big", "download is gone", "isn't valid") -> R.string.reason_bad_file
        has("enospc", "no space", "couldn't save", "create the file", "open the file") -> R.string.reason_storage
        has("resolve host", "failed to connect", "unable to connect", "timeout", "timed out", "connection reset", "connection abort", "unreachable", "network", "unexpected end of stream") -> R.string.reason_no_internet
        has("http ", "no public releases", "no version number", "empty") -> R.string.reason_server
        else -> R.string.reason_other
    }
}
