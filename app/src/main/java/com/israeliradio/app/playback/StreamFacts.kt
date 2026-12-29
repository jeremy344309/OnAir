package com.israeliradio.app.playback

/** Kan's own stream servers, whose new pieces sometimes come late. */
fun isKanStream(uri: String?): Boolean = uri != null && uri.contains("/kancdn-live/")

/**
 * How far behind the broadcast to play. 12 s is enough for most; Kan's streams ran dry at that
 * distance within a minute of starting, so they get 28 s (the player keeps within what the stream offers).
 */
fun liveOffsetMs(uri: String): Long = if (isKanStream(uri)) 28_000L else 12_000L

fun isHlsUrl(url: String): Boolean = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) || StreamResolver.isKnownHls(url)

/** What a radio server's answer tells about the stream. */
object ServerSays {
    /** Bitrate the server announces: "icy-br: 128", "128Kbps", "ice-audio-info: ice-bitrate=64;…". */
    fun announcedKbps(h: Map<String, String>): Int? {
        h["icy-br"]?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }?.takeIf { it in 8..1500 }?.let { return it }
        val info = h["ice-audio-info"] ?: h["icy-audio-info"] ?: return null
        return Regex("(?:ice-)?bitrate=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8..1500 }
    }

    fun announcedInt(h: Map<String, String>, key: String): Int? {
        val info = h["ice-audio-info"] ?: h["icy-audio-info"] ?: return null
        return Regex("(?:ice-)?$key=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Friendly name of the streaming software. */
    fun serverName(h: Map<String, String>): String? {
        val s = h["server"]?.lowercase() ?: return if (h.keys.any { it.startsWith("icy-") }) "Icecast/SHOUTcast" else null
        return when {
            "icecast" in s -> "Icecast"
            "shoutcast" in s -> "SHOUTcast"
            "nimble" in s -> "Nimble Streamer"
            "mediagateway" in s -> "Triton Digital"
            "wowza" in s -> "Wowza"
            "nginx" in s -> "nginx"
            "apache" in s -> "Apache"
            "cloudflare" in s -> "Cloudflare"
            else -> h["server"]?.substringBefore('/')?.take(24)
        }
    }
}
