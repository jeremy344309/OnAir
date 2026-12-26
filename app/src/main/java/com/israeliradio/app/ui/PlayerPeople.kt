package com.israeliradio.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.israeliradio.app.songinfo.PeopleLookup
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.songinfo.normalizeName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How the player shows the people of a song beside its cover (More → Pictures in the player). */
enum class PlayerLayout {
    /** Up to four round photos in a row under the title. */ ROW,
    /** Up to two people on each side of a smaller cover. */ AROUND,
    /** Square photos beside the cover. */ TILES,
    /** Photo, name and role next to each other. */ LIST,
    /** The cover and the artist, the same size. */ DUO,
    /** Only the cover, people in the lines below: as before 2.3. */ LARGE;

    /** How many photos have a place. */
    val places: Int get() = when (this) { ROW, AROUND, LIST -> 4; TILES -> 3; DUO -> 1; LARGE -> 0 }
}

/** One person with a photo that opens, ready to be drawn. */
data class Face(val name: String, val role: String, /** a link, or a picture */ val photo: Any, val onAir: Boolean = false, val person: SongPerson? = null)

// ---------------------------------------------------------------- who gets a place (pure)

private class RoleWords(val artist: String, val words: String, val music: String, val writer: String, val all: String, val onAir: String, val otherWriters: String)
private val ROLES_EN = RoleWords("Artist", "words", "music", "writer", "Artist and writer", "On air now", "Other writers")
private val ROLES_HE = RoleWords("ביצוע", "מילים", "לחן", "כתיבה", "ביצוע וכתיבה", "בשידור עכשיו", "כותבים נוספים")

/** What someone did, in few words: "Artist, words". */
fun roleText(p: SongPerson, he: Boolean): String {
    val r = if (he) ROLES_HE else ROLES_EN
    val made = listOfNotNull(r.words.takeIf { p.words }, r.music.takeIf { p.music }, r.writer.takeIf { p.writer && !p.words && !p.music })
    return when {
        p.host -> r.onAir
        p.performer && made.size > 1 -> r.all
        else -> (listOfNotNull(r.artist.takeIf { p.performer }) + made).joinToString(", ").replaceFirstChar { it.uppercase() }
    }
}

private fun same(a: SongPerson, b: SongPerson) = normalizeName(a.name) == normalizeName(b.name) || a.info?.qid != null && a.info.qid == b.info?.qid

/**
 * Who gets one of the [places]: two performers at most, then words, music, other writers; whoever is
 * on air has the last place. Only people with a photo ([ok]); each person once.
 */
fun placesFor(people: List<SongPerson>, hosts: List<SongPerson>, places: Int, ok: (SongPerson) -> Boolean = { it.info?.imageUrl != null }): List<SongPerson> {
    if (places <= 0) return emptyList()
    val here = people.filter(ok).fold(emptyList<SongPerson>()) { l, p -> if (l.any { same(it, p) }) l else l + p }
    val performers = here.filter { it.performer }
    val speaking = hosts.filter(ok).filter { h -> here.none { same(it, h) } }
    val ordered = (performers.take(2) + here.filter { it.words } + here.filter { it.music } + here.filter { it.writer }).distinct()
    if (places == 1) return (ordered + speaking).take(1)
    val last = speaking.take(1)
    val first = ordered.take(places - last.size)
    return first + speaking.drop(1).take(places - last.size - first.size) + last
}

/** Later finds fill empty places; nobody who is shown leaves or changes places with another. */
fun fillPlaces(shown: List<SongPerson>, wanted: List<SongPerson>, places: Int): List<SongPerson> {
    if (shown.isEmpty()) return wanted.take(places)
    // (A picture that stands there already isn't shown for a second person.)
    fun picture(p: SongPerson) = p.info?.imageUrl?.let(com.israeliradio.app.songinfo.PeopleLookup::pictureKey)
    val taken = shown.mapNotNull(::picture).toSet()
    val more = wanted.filter { w -> shown.none { same(it, w) } && picture(w).let { it == null || it !in taken } }.take((places - shown.size).coerceAtLeast(0))
    val all = shown + more
    return all.filter { !it.host } + all.filter { it.host }
}

/** The same person as [new] says, but nothing that was found before is lost again. */
fun keepFound(old: List<SongPerson>, new: List<SongPerson>): List<SongPerson> = new.map { n -> if (n.info?.imageUrl != null) n else old.firstOrNull { same(it, n) && it.info != null }?.let { n.copy(info = it.info) } ?: n }

/** The song's lines under the pictures: nobody who has a picture is named again. */
fun linesBeside(rows: List<CreditRow>, shown: List<SongPerson>, he: Boolean): List<CreditRow> = rows.mapIndexedNotNull { i, r ->
    when {
        // (The artist is under the title already.)
        i == 0 -> null
        r.people.isEmpty() || shown.isEmpty() -> r
        else -> r.people.filter { p -> shown.none { same(it, p) } }.let { rest ->
            if (rest.isEmpty()) null else if (rest.size == r.people.size) r else r.copy(label = (if (he) ROLES_HE else ROLES_EN).otherWriters, people = rest)
        }
    }
}

/** The hosts nobody would know of: there is a picture of another one, and none of them. */
fun hostsWithout(hosts: List<SongPerson>, shown: List<SongPerson>): List<SongPerson> = if (shown.none { it.host }) emptyList() else hosts.filter { h -> shown.none { it.host && same(it, h) } }

// ---------------------------------------------------------------- finding them, without flicker

/** The people of what is on now. [searching]: their photos are still being looked for (their place is kept free). */
class PlayerPeople(val people: List<SongPerson>, val hosts: List<SongPerson>, val shown: List<SongPerson>, val faces: List<Face>, val searching: Boolean, /** the pictures came one after another: they keep the size they began with */ val steady: Boolean = false)

/** A larger version of a person's photo (Wikipedia keeps ready-made sizes; 500 is one of them). */
internal fun largerPhoto(url: String): String = when {
    "wikimedia.org" in url && "/thumb/" in url -> url.replace(Regex("/\\d+px-"), "/500px-")
    "Special:FilePath" in url -> url.replace(Regex("([?&]width=)\\d+"), "$1500")
    else -> url
}

/**
 * Looks the people up. Whoever is there after a second and a half is shown; each photo that comes later
 * takes a free place, and nobody who is shown leaves or moves until the next song. The old ones leave
 * in the moment the new title comes.
 */
@Composable
fun rememberPlayerPeople(vm: PlayerViewModel, song: SongInfo?, host: String?, stationId: String, he: Boolean, tick: Int, photos: Boolean, places: Int): PlayerPeople {
    val ctx = LocalContext.current
    val now = song?.key ?: "@$stationId"
    var people by remember(song?.key) { mutableStateOf(emptyList<SongPerson>()) }
    var peopleDone by remember(song?.key) { mutableStateOf(song == null) }
    var hosts by remember(host) { mutableStateOf(emptyList<SongPerson>()) }
    var hostsDone by remember(host) { mutableStateOf(host == null) }
    LaunchedEffect(song?.key, song?.complete, he, song?.hashCode()) {
        if (song == null) return@LaunchedEffect
        if (people.isEmpty()) people = vm.people(song, he, lookUp = false)
        people = keepFound(people, vm.peopleOneByOne(song, he) { people = keepFound(people, it) }); if (song.complete || song.guessed) peopleDone = true
    }
    LaunchedEffect(host, tick) { if (host != null) { hosts = keepFound(hosts, vm.hosts(host)); hostsDone = true } }
    // (One picture under two names: only the first of them has it.)
    val own = remember(people) { PeopleLookup.onePictureEach(people) }; val speaking = remember(own, hosts) { PeopleLookup.onePictureEach(hosts, own.filter { o -> hosts.none { same(it, o) } }) }
    // (Worked out from what was found itself: when all is known already it is there before the screen has been drawn anew.)
    fun ownNow() = PeopleLookup.onePictureEach(people)
    fun speakingNow() = ownNow().let { o -> PeopleLookup.onePictureEach(hosts, o.filter { p -> hosts.none { same(it, p) } }) }
    /** Photo links as they are drawn; only what has been loaded gets here. */
    val loaded = remember { HashMap<String, String>() }
    var shown by remember(now, places) { mutableStateOf(emptyList<SongPerson>()) }
    var searching by remember(now, places) { mutableStateOf(photos && places > 0) }
    var steady by remember(now, places) { mutableStateOf(false) }
    // (Another host in the middle of a song: only that picture changes.)
    LaunchedEffect(now, places, photos, host) {
        if (!photos || places == 0) { shown = emptyList(); searching = false; return@LaunchedEffect }
        suspend fun opens(url: String) = runCatching { SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).build()) is SuccessResult }.getOrDefault(false)
        /** Only photos that really open; the larger version where there is one. */
        suspend fun ready(limit: Long): List<SongPerson> = coroutineScope {
            val all = (ownNow() + speakingNow()).mapNotNull { readablePhoto(it.info?.imageUrl) }.distinct().filter { it !in loaded }
            withTimeoutOrNull(limit) { all.map { u -> async { val big = largerPhoto(u); if (opens(big)) loaded[u] = big else if (big != u && opens(u)) loaded[u] = u } }.awaitAll() }
            placesFor(ownNow(), speakingNow(), places) { it.info?.imageUrl in loaded }
        }
        withTimeoutOrNull(1_500) { snapshotFlow { peopleDone && hostsDone }.first { it } }
        val began = System.currentTimeMillis(); shown = shown.filter { !it.host }
        while (true) {
            val whole = peopleDone && hostsDone; val seen = (ownNow() + speakingNow()).mapNotNull { it.info?.imageUrl }.toSet()
            shown = fillPlaces(shown, ready(if (whole) 20_000 else 3_000), places)
            if (whole) break
            if (shown.isNotEmpty()) steady = true
            // The room for the pictures isn't kept free for ever, but late ones (a slow connection) still come.
            val left = 10_000 - (System.currentTimeMillis() - began); if (left <= 0) searching = false
            val more = withTimeoutOrNull(if (left > 0) left else 60_000) { snapshotFlow { peopleDone && hostsDone || (ownNow() + speakingNow()).any { p -> p.info?.imageUrl.let { it != null && it !in seen } } }.first { it } }
            if (more == null && left <= 0) break
        }
        searching = false
    }
    // Names and roles as they are known by now (a song's writers can come later than its artist).
    val faces = shown.map { s ->
        val p = (own + speaking).firstOrNull { it.host == s.host && same(it, s) } ?: s
        Face(p.name, roleText(p, he), loaded[s.info?.imageUrl] ?: s.info?.imageUrl ?: "", p.host, p)
    }
    return PlayerPeople(own, speaking, shown, faces, searching, steady)
}
