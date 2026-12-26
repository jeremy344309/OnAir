package com.israeliradio.app.playback

import com.israeliradio.app.data.Station

/** As many stations as Previous and Next go through at most. */
private const val QUEUE = 50

/** The part of a long list around [st]. Recordings and files have queues of their own. */
fun queueWindow(list: List<Station>, st: Station): List<Station> {
    val l = list.filter { !it.isOnDemand && it.streams.isNotEmpty() }.distinctBy { it.id }; val at = l.indexOfFirst { it.id == st.id }
    if (at < 0) return emptyList()
    if (l.size <= QUEUE) return l
    val from = (at - QUEUE / 2).coerceIn(0, l.size - QUEUE); return l.subList(from, from + QUEUE)
}

/**
 * What Previous and Next go through: a favorite goes through the favorites; any other station through
 * the list it was chosen in; with no list, the favorites come after it.
 */
fun stationQueue(st: Station, favorites: List<Station>, from: List<Station>): List<Station> = when {
    favorites.any { it.id == st.id } -> favorites
    from.size > 1 && from.any { it.id == st.id } -> queueWindow(from, st)
    else -> listOf(st) + favorites
}
