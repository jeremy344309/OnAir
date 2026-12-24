package com.israeliradio.app.data

import java.security.MessageDigest

/** Reads station lists from .m3u / .m3u8 / .pls files (the formats most radio apps export). */
object PlaylistImport {
    data class Entry(val name: String?, val url: String)

    fun parse(text: String): List<Entry> {
        val body = text.removePrefix("﻿")
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val isPls = lines.any { it.equals("[playlist]", true) } || lines.any { Regex("(?i)^File\\d+=").containsMatchIn(it) }
        return (if (isPls) parsePls(lines) else parseM3u(lines))
            .filter { it.url.startsWith("http://", true) || it.url.startsWith("https://", true) }
            // Same link twice: only the scheme and site name ignore upper/lower case (the rest of a link may not).
            .distinctBy { canonical(it.url) }
    }

    /** The link with its scheme and host in lower case; path and query keep their case (they can differ). */
    fun canonical(url: String): String {
        val i = url.indexOf("://")
        if (i < 0) return url
        val rest = url.substring(i + 3)
        val host = rest.substringBefore('/').substringBefore('?')
        return url.substring(0, i).lowercase() + "://" + host.lowercase() + rest.substring(host.length)
    }

    private fun parseM3u(lines: List<String>): List<Entry> {
        val out = mutableListOf<Entry>()
        var pendingName: String? = null
        for (l in lines) {
            when {
                l.startsWith("#EXTINF", true) -> pendingName = extinfName(l)
                l.startsWith("#") -> Unit
                else -> { out += Entry(pendingName, l); pendingName = null }
            }
        }
        return out
    }

    /** The name after the first comma that isn't inside quotes ('#EXTINF:-1 group-title="Pop, Rock",Kol Chai'). */
    private fun extinfName(line: String): String? {
        var quoted = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return line.substring(i + 1).trim().ifEmpty { null }
            }
        }
        return null
    }

    private fun parsePls(lines: List<String>): List<Entry> {
        val files = HashMap<Int, String>()
        val titles = HashMap<Int, String>()
        val re = Regex("(?i)^(File|Title)(\\d+)=(.*)$")
        for (l in lines) {
            val m = re.find(l) ?: continue
            val n = m.groupValues[2].toIntOrNull() ?: continue
            val v = m.groupValues[3].trim()
            if (m.groupValues[1].equals("File", true)) files[n] = v else titles[n] = v
        }
        return files.keys.sorted().map { n -> Entry(titles[n]?.ifEmpty { null }, files.getValue(n)) }
    }

    /** A station for a stream link (the id depends only on the link, so re-adding it is harmless). */
    class TooBig : java.io.IOException("too big")
    private const val MAX_BYTES = 2_000_000

    /** The whole file, or [TooBig]: half a list would end in half a link. */
    fun readAll(s: java.io.InputStream, most: Int = MAX_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(64 * 1024)
        while (true) { val n = s.read(b); if (n < 0) return out.toByteArray(); out.write(b, 0, n); if (out.size() > most) throw TooBig() }
    }

    /** A TV channel list has guide ids or names its guide; a radio list doesn't. */
    fun looksLikeTv(text: String): Boolean = !text.contains("radio=\"true\"", true) && (Regex("(?i)(url-tvg|x-tvg-url)=\"[^\"]+\"").containsMatchIn(text) || Regex("(?i)tvg-id=\"[^\"]+\"").findAll(text).take(3).count() >= 3)

    fun station(name: String?, url: String): Station = Station(
        id = "custom:" + MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(16),
        name = name?.trim()?.takeIf { it.isNotEmpty() } ?: url.substringAfter("://").substringBefore('/').substringBefore(':'),
        streams = listOf(url),
    )
}
