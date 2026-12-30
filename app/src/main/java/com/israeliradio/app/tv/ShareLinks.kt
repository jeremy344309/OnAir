package com.israeliradio.app.tv

import java.net.URI

/**
 * A link copied with "Share" in Google Drive, Dropbox, OneDrive or GitHub leads to a page about the file.
 * This is where the file itself is. Text work only: nothing here goes online.
 */
object ShareLinks {
    private val DRIVE_FILE = Regex("/file/(?:u/\\d+/)?d/([A-Za-z0-9_-]{10,})")
    private val DRIVE_DOC = Regex("/(document|spreadsheets)/(?:u/\\d+/)?d/([A-Za-z0-9_-]{10,})")
    private val DRIVE_ID = Regex("[?&]id=([A-Za-z0-9_-]{10,})")

    private fun parts(link: String): URI? = runCatching { URI(link.trim().replace(" ", "%20")) }.getOrNull()?.takeIf { it.host != null }
    private fun URI.isAt(vararg hosts: String) = hosts.any { host.equals(it, true) || host.endsWith(".$it", true) }

    /** Whether the link is one of these services' (then "not found" often means "not shared with everyone"). */
    fun isShared(link: String): Boolean = parts(link)?.isAt("drive.google.com", "docs.google.com", "drive.usercontent.google.com", "dropbox.com", "dropboxusercontent.com", "1drv.ms", "onedrive.live.com", "sharepoint.com") == true

    /** What such a list is called until it has a better name: the end of the link is only a key. Null: an ordinary link. */
    fun service(link: String): String? { val u = parts(link) ?: return null; return when {
        u.isAt("drive.google.com", "docs.google.com", "drive.usercontent.google.com") -> "Google Drive"
        u.isAt("1drv.ms", "onedrive.live.com", "sharepoint.com") -> "OneDrive"
        u.isAt("gist.github.com", "gist.githubusercontent.com") -> "GitHub"; u.isAt("pastebin.com") -> "Pastebin"; else -> null } }

    /** The address of the file behind [link]; any other link as it is. */
    fun direct(link: String): String {
        val l = link.trim(); val u = parts(l) ?: return l; val path = u.rawPath.orEmpty()
        return when {
            u.isAt("drive.google.com", "docs.google.com") -> {
                val key = Regex("[?&]resourcekey=([A-Za-z0-9_-]+)").find(l)?.let { "&resourcekey=" + it.groupValues[1] }.orEmpty()
                DRIVE_DOC.find(path)?.let { m -> "https://docs.google.com/${m.groupValues[1]}/d/${m.groupValues[2]}/export?format=" + (if (m.groupValues[1] == "document") "txt" else "tsv") + key }
                    ?: (DRIVE_FILE.find(path)?.groupValues?.get(1) ?: DRIVE_ID.find(l)?.groupValues?.get(1))?.let { "https://drive.usercontent.google.com/download?id=$it&export=download&confirm=t$key" } ?: l
            }
            u.isAt("dropbox.com") && !u.isAt("dropboxusercontent.com") -> withQuery(l, "dl", "1")
            u.isAt("1drv.ms", "onedrive.live.com", "sharepoint.com") -> withQuery(l, "download", "1")
            (u.host.equals("github.com", true) || u.host.equals("www.github.com", true)) && "/blob/" in path -> "https://raw.githubusercontent.com" + path.replaceFirst("/blob/", "/")
            u.host.equals("gist.github.com", true) && !path.contains("/raw") -> "https://gist.githubusercontent.com" + path.trimEnd('/') + "/raw"
            u.isAt("pastebin.com") && path.matches(Regex("/[A-Za-z0-9]{6,12}")) -> "https://pastebin.com/raw$path"
            else -> l
        }
    }
    private fun withQuery(l: String, key: String, value: String): String {
        val (base, q) = l.substringBefore('#').let { it.substringBefore('?') to it.substringAfter('?', "") }
        return base + "?" + (q.split('&').filter { it.isNotEmpty() && it.substringBefore('=') != key } + "$key=$value").joinToString("&")
    }
}
