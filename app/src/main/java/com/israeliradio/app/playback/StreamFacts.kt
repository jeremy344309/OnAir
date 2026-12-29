package com.israeliradio.app.playback

/** Kan's own stream servers, whose new pieces sometimes come late. */
fun isKanStream(uri: String?): Boolean = uri != null && uri.contains("/kancdn-live/")

/**
 * How far behind the broadcast to play. 12 s is enough for most; Kan's streams ran dry at that
 * distance within a minute of starting, so they get 28 s (the player keeps within what the stream offers).
 */
fun liveOffsetMs(uri: String): Long = if (isKanStream(uri)) 28_000L else 12_000L

fun isHlsUrl(url: String): Boolean = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) || StreamResolver.isKnownHls(url)
