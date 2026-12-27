package com.israeliradio.app.viz

import com.israeliradio.app.analysis.InstrumentGroup
import com.israeliradio.app.analysis.MusicState
import com.israeliradio.app.analysis.MusicSummary
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.analysis.SoundKind

/** The kind of land, light and stage a style of music gets. */
enum class Look { POP, ROCK, METAL, JAZZ, CLASSICAL, SOUL, ELECTRONIC, FOLK, LATIN, REGGAE, EASTERN, KIDS }

/** Instruments that can be drawn. */
enum class Tool(val group: InstrumentGroup) {
    E_GUITAR(InstrumentGroup.GUITAR), GUITAR(InstrumentGroup.GUITAR), BASS(InstrumentGroup.BASS), DOUBLE_BASS(InstrumentGroup.BASS), DRUMS(InstrumentGroup.DRUMS), CONGAS(InstrumentGroup.PERCUSSION),
    PIANO(InstrumentGroup.KEYS), KEYBOARD(InstrumentGroup.KEYS), ORGAN(InstrumentGroup.KEYS), SYNTH(InstrumentGroup.SYNTH), VIOLIN(InstrumentGroup.STRINGS), CELLO(InstrumentGroup.STRINGS), HARP(InstrumentGroup.STRINGS),
    TRUMPET(InstrumentGroup.BRASS), TROMBONE(InstrumentGroup.BRASS), HORN(InstrumentGroup.BRASS), SAX(InstrumentGroup.WOODWINDS), FLUTE(InstrumentGroup.WOODWINDS), CLARINET(InstrumentGroup.WOODWINDS),
    ACCORDION(InstrumentGroup.FOLK), HARMONICA(InstrumentGroup.FOLK), LUTE(InstrumentGroup.FOLK), BANJO(InstrumentGroup.FOLK),
}

/** One instrument in the song: how strongly it is heard now (0..1). */
data class Played(val tool: Tool, val level: Float)
enum class Voice { NONE, WOMAN, MAN, SOMEONE }

/** What is known about the song that plays: everything the moving pictures react to besides the sound itself. */
data class SongTraits(
    /** The song (or the station, while no song is known). */ val key: String = "",
    val look: Look = Look.POP, /** heard or read somewhere, not just assumed */ val lookKnown: Boolean = false,
    /** -1 sad … 1 happy */ val valence: Float = .15f, /** 0 calm … 1 wild */ val energy: Float = .5f, val romantic: Float = 0f, val sad: Float = 0f, val calm: Float = 0f, val dark: Float = 0f, val kids: Float = 0f,
    val bpm: Float? = null, /** 0 = C … 11 = B */ val tonic: Int? = null, val minor: Boolean = false,
    val cast: List<Played> = emptyList(),
    val voice: Voice = Voice.NONE, /** 1, 2, or 3 for more */ val singers: Int = 1, /** sung right now */ val singing: Float = 0f, val rap: Boolean = false,
    val talk: Boolean = false,
    /** "he", "en" … */ val language: String? = null, /** "IL", "GB" … */ val country: String? = null, val city: String? = null, /** the city's (or country's) name, to be read */ val place: String? = null,
    val title: String = "", val artist: String = "",
    /** The song details are switched off: only the sound itself is known. */ val soundOnly: Boolean = false,
) {
    /** The seven notes of the song's scale, C = 0. */
    fun scale(): BooleanArray = BooleanArray(12).also { s -> tonic?.let { t -> for (i in if (minor) intArrayOf(0, 2, 3, 5, 7, 8, 10) else intArrayOf(0, 2, 4, 5, 7, 9, 11)) s[(t + i) % 12] = true } }
}

/** Reads a style from the names that music services and the app's own ear use. */
object Styles {
    private fun String.has(vararg w: String) = w.any { contains(it) }
    /** "Rock---Indie Rock", "R&B/Soul", "Israeli: Mizrahi" … */
    fun lookOf(name: String): Look? {
        val n = name.lowercase(); val family = n.substringBefore("---"); val own = n.substringAfter("---")
        if (family == "non-music") return null
        return when {
            n.has("child", "nursery", "kids", "lullab", "ילדים") -> Look.KIDS
            own.has("metal", "grindcore", "deathcore", "goregrind", "metalcore", "crust", "noisecore") -> Look.METAL
            own.has("mizrah", "middle east", "arabic", "arab ", "raï", "turkish", "laïkó", "éntekhno", "מזרחי", "ים תיכונ", "persian") -> Look.EASTERN
            own.has("reggaeton") -> Look.LATIN
            own.has("reggae", "dancehall", "ragga", "ska", "dub", "rocksteady", "calypso", "soca", "lovers rock") && !own.has("dubstep") -> Look.REGGAE
            own.has("jazz", "blues", "swing", "bop", "bossa", "ragtime", "dixieland", "big band", "easy listening", "lounge", "crooner", "vocal standards", "ג'אז", "ג׳אז", "בלוז") && !own.has("rhythm & blues", "blues rock") -> Look.JAZZ
            own.has("r&b", "rnb", "soul", "funk", "hip hop", "hip-hop", "rap", "trap", "gospel", "motown", "new jack", "disco", "rhythm & blues", "היפ הופ", "ראפ") -> Look.SOUL
            family.has("jazz", "blues") -> Look.JAZZ
            family.has("funk / soul", "hip hop") -> Look.SOUL
            family.has("reggae") -> Look.REGGAE
            family.has("latin") || own.has("latin", "salsa", "flamenco", "samba", "tango", "fado", "bachata", "merengue", "cumbia", "urbano", "brazil", "mariachi") -> Look.LATIN
            family.has("classical", "stage & screen", "brass & military") || own.has("classical", "opera", "orchestra", "soundtrack", "score", "baroque", "choral", "piano solo", "קלאסי", "musical") -> Look.CLASSICAL
            family == "electronic" && own.has("ambient", "new age") -> Look.CLASSICAL
            family == "electronic" || own.has("electro", "house", "techno", "trance", "dance", "edm", "dubstep", "drum n bass", "synth", "אלקטרוני") -> Look.ELECTRONIC
            family.has("folk, world") || own.has("folk", "country", "acoustic", "singer/songwriter", "bluegrass", "americana", "celtic", "world", "פולק", "שירי ארץ ישראל") -> Look.FOLK
            own.has("pop rock", "soft rock", "europop", "pop", "schlager", "ballad", "chanson", "פופ") -> Look.POP
            family == "rock" || own.has("rock", "punk", "grunge", "alternative", "indie", "רוק") -> Look.ROCK
            family == "pop" -> Look.POP
            else -> null
        }
    }

    private val TAGS = mapOf(
        "electricguitar" to Tool.E_GUITAR, "acousticguitar" to Tool.GUITAR, "classicalguitar" to Tool.GUITAR, "doublebass" to Tool.DOUBLE_BASS, "acousticbassguitar" to Tool.DOUBLE_BASS, "bass" to Tool.BASS, "piano" to Tool.PIANO,
        "electricpiano" to Tool.KEYBOARD, "rhodes" to Tool.KEYBOARD, "keyboard" to Tool.KEYBOARD, "organ" to Tool.ORGAN, "pipeorgan" to Tool.ORGAN, "violin" to Tool.VIOLIN, "viola" to Tool.VIOLIN, "strings" to Tool.VIOLIN, "orchestra" to Tool.VIOLIN, "cello" to Tool.CELLO, "harp" to Tool.HARP,
        "trumpet" to Tool.TRUMPET, "brass" to Tool.TRUMPET, "trombone" to Tool.TROMBONE, "horn" to Tool.HORN, "saxophone" to Tool.SAX, "flute" to Tool.FLUTE, "clarinet" to Tool.CLARINET, "oboe" to Tool.CLARINET, "accordion" to Tool.ACCORDION, "harmonica" to Tool.HARMONICA,
    )
    private val HEARD = mapOf(
        "Electric guitar" to Tool.E_GUITAR, "Acoustic guitar" to Tool.GUITAR, "Strum" to Tool.GUITAR, "Double bass" to Tool.DOUBLE_BASS, "Bass guitar" to Tool.BASS, "Piano" to Tool.PIANO, "Electric piano" to Tool.KEYBOARD, "Organ" to Tool.ORGAN, "Electronic organ" to Tool.ORGAN, "Hammond organ" to Tool.ORGAN,
        "Violin, fiddle" to Tool.VIOLIN, "Cello" to Tool.CELLO, "Harp" to Tool.HARP, "Trumpet" to Tool.TRUMPET, "Trombone" to Tool.TROMBONE, "French horn" to Tool.HORN, "Saxophone" to Tool.SAX, "Flute" to Tool.FLUTE, "Clarinet" to Tool.CLARINET, "Accordion" to Tool.ACCORDION, "Harmonica" to Tool.HARMONICA,
        "Banjo" to Tool.BANJO, "Mandolin" to Tool.LUTE, "Sitar" to Tool.LUTE, "Zither" to Tool.LUTE, "Ukulele" to Tool.GUITAR,
    )
    /** Which instrument of the family [g] it most likely is, from what the app heard so far; else what is usual in that style. */
    fun toolOf(g: InstrumentGroup, s: MusicSummary?, look: Look): Tool? = when (g) {
        InstrumentGroup.VOCALS -> null
        InstrumentGroup.DRUMS -> Tool.DRUMS
        InstrumentGroup.PERCUSSION -> Tool.CONGAS
        InstrumentGroup.SYNTH -> Tool.SYNTH
        else -> s?.instruments?.firstOrNull { TAGS[it.label]?.group == g && it.score >= .1f }?.let { TAGS[it.label] } ?: s?.kinds?.get(g.name)?.firstNotNullOfOrNull { HEARD[it.label]?.takeIf { t -> t.group == g } } ?: when (g) {
            InstrumentGroup.GUITAR -> if (look == Look.ROCK || look == Look.METAL || look == Look.SOUL) Tool.E_GUITAR else Tool.GUITAR
            InstrumentGroup.BASS -> if (look == Look.JAZZ || look == Look.CLASSICAL) Tool.DOUBLE_BASS else Tool.BASS
            InstrumentGroup.KEYS -> if (look == Look.SOUL || look == Look.ELECTRONIC || look == Look.REGGAE) Tool.KEYBOARD else Tool.PIANO
            InstrumentGroup.STRINGS -> Tool.VIOLIN; InstrumentGroup.BRASS -> Tool.TRUMPET; InstrumentGroup.WOODWINDS -> if (look == Look.CLASSICAL || look == Look.FOLK) Tool.FLUTE else Tool.SAX; InstrumentGroup.FOLK -> if (look == Look.EASTERN) Tool.LUTE else Tool.ACCORDION
            else -> null
        }
    }
}

/** What else is known about the song, from outside the sound. */
data class SongFacts(val key: String, val title: String = "", val artist: String = "", val genre: String? = null, val band: Boolean = false, val language: String? = null, val country: String? = null, val city: String? = null, val place: String? = null, /** its artist is two people, as far as the name tells */ val two: Boolean = false)

/**
 * Turns what the analysis says from second to second into something steady: an instrument that is
 * heard for a moment only doesn't come and go, and the land doesn't change its style in mid-song
 * without good reason. Used from one thread; [now] in milliseconds.
 */
class SongReader {
    private class Heard(var tool: Tool) { var above = 0f; var below = 0f; var on = false; var since = 0L; var peak = .25f; var level = 0f }
    private val heard = HashMap<InstrumentGroup, Heard>(); private var key: String? = null; private var began = 0L; private var last = 0L; private var look = Look.POP; private var known = false; private var fixed = false; private var changed = 0L; private var rival: Look? = null; private var rivalSince = 0L
    private val PAIR = Regex("(?i)\\b(feat|ft|with|vs)\\b\\.?|&| x |, (?!the )| עם ")
    private var talkSince = 0L; private var singing = false; private var sungAt = 0L; private var traits = SongTraits()

    fun read(m: MusicState, f: SongFacts, insights: Boolean, now: Long): SongTraits {
        val dt = if (last == 0L) 1f else ((now - last) / 1000f).coerceIn(0f, 3f); last = now
        val s = m.summary?.takeIf { insights && m.songKey == f.key }; val named = !f.key.startsWith("@")
        if (f.key != key) {
            key = f.key; began = now; fixed = false; rival = null
            // Until something is heard: what the shop files it under. (Without a word about it, the last look stays for a while.)
            f.genre?.let { Styles.lookOf(it) }?.let { look = it; known = true; changed = now } ?: run { known = false }
            heard.values.forEach { it.above = 0f }
        } else if (!known) f.genre?.let { Styles.lookOf(it) }?.let { look = it; known = true; changed = now }
        if (s != null) style(s, f, named, now)
        val talk = insights && m.kind == SoundKind.TALK; if (!talk) talkSince = 0 else if (talkSince == 0L) talkSince = now
        // (The sound of the song before is still in the ear for two seconds.)
        if (!insights) heard.clear() else if (now - began > 2_000) players(m, s, dt, now)
        val voice = when { s?.voice == null -> null; s.voice < .3f -> Voice.NONE; s.voice <= .6f -> Voice.SOMEONE; (s.female ?: .5f) > .7f -> Voice.WOMAN; (s.female ?: .5f) < .3f -> Voice.MAN; else -> Voice.SOMEONE }
        val v = m.levels[InstrumentGroup.VOCALS] ?: 0f; if (v > .35f) { singing = true; sungAt = now } else if (v < .15f && now - sungAt > 1_500) singing = false
        fun feel(vararg w: String): Float = if (s == null) 0f else (((w.maxOfOrNull { x -> s.feel[x] ?: s.themes.firstOrNull { it.label == x }?.score ?: 0f } ?: 0f) - .05f) / .18f).coerceIn(0f, 1f)
        val kinds = s?.kinds?.get(InstrumentGroup.VOCALS.name).orEmpty().associate { it.label to it.score }; val loudest = kinds.values.maxOrNull() ?: 0f
        val choir = s != null && (s.styles.take(2).any { it.label.endsWith("Choral") } || s.genres.any { it.label == "choir" && it.score > .15f } || listOf("Choir", "Chant").any { (kinds[it] ?: 0f) > .7f * loudest && loudest > 0f })
        val pair = !f.band && (PAIR.containsMatchIn(f.artist) || f.two)
        val energy = s?.energy?.let { ((it - .3f) / .4f).coerceIn(0f, 1f) } ?: when (look) { Look.METAL -> .9f; Look.ROCK, Look.ELECTRONIC -> .7f; Look.CLASSICAL -> .3f; Look.FOLK, Look.JAZZ -> .4f; else -> .5f }
        val sad = maxOf(feel("melancholic", "sad"), ((s?.sad ?: 0f) - .55f).coerceAtLeast(0f) / .35f).coerceIn(0f, 1f) * (1 - energy * .5f)
        traits = SongTraits(
            key = f.key, look = look, lookKnown = known, valence = s?.valence ?: .15f, energy = energy, romantic = feel("romantic", "love") * (1 - energy * .3f), sad = sad, calm = maxOf(feel("calm", "relaxing", "meditative", "soft"), ((s?.relaxed ?: 0f) - .6f).coerceAtLeast(0f) / .4f * (1 - energy)).coerceIn(0f, 1f),
            dark = feel("dark"), kids = if (look == Look.KIDS) 1f else 0f, bpm = s?.bpm?.takeIf { (s.bpmConfidence ?: 0f) >= .15f }?.let { var b = it; while (b < 70) b *= 2; while (b > 160) b /= 2; b },
            tonic = s?.key?.takeIf { it.confidence >= .45f && s.seconds >= 12 }?.tonic, minor = s?.keyMinor == true,
            cast = heard.values.filter { it.on }.sortedByDescending { it.peak }.take(6).map { Played(it.tool, if (talk) 0f else it.level) },
            voice = voice ?: if (singing) Voice.SOMEONE else Voice.NONE, singers = if (choir) 3 else if (pair) 2 else 1, singing = if (singing && !talk) maxOf(.4f, v) else 0f, rap = (kinds["Rapping"] ?: 0f) > .6f * loudest && loudest > 0f,
            talk = talkSince > 0 && now - talkSince > 3_000, language = f.language, country = f.country, city = f.city, place = f.place, title = f.title, artist = f.artist, soundOnly = !insights || m.available == false,
        )
        return traits
    }

    private fun style(s: MusicSummary, f: SongFacts, named: Boolean, now: Long) {
        if (!s.ready || fixed) return
        val votes = HashMap<Look, Float>(); for (x in s.styles) Styles.lookOf(x.label)?.let { votes.merge(it, x.score, Float::plus) }
        val shop = f.genre?.let { Styles.lookOf(it) }; if (shop != null) votes.merge(shop, .12f, Float::plus)
        if (MusicText.isMediterranean(s) && ((s.middleEastern ?: 0f) > .4f || shop == Look.EASTERN || (s.middleEastern ?: 0f) > .3f && (shop == null || shop == Look.POP))) votes[Look.EASTERN] = 9f
        val child = (s.feel["children"] ?: 0f) > .12f || s.styles.take(3).any { it.label.startsWith("Children") }; if (child && (shop == Look.KIDS || s.styles.take(2).any { it.label.startsWith("Children") })) votes[Look.KIDS] = 10f else if (shop != Look.KIDS) votes.remove(Look.KIDS)
        val best = votes.entries.sortedByDescending { it.value }; val first = best.firstOrNull() ?: return; val sure = first.value >= 1.3f * (best.getOrNull(1)?.value ?: 0f); val heardFor = now - began
        if (first.key == look) { known = true; rival = null; if (named && (s.seconds >= 24 || s.whole)) fixed = true; return }
        if (rival != first.key) { rival = first.key; rivalSince = now }
        // The first time as soon as it is clear; later only after it has lasted, so nothing flips to and fro.
        val go = if (named) (if (!known) sure || heardFor > 22_000 else (sure && now - rivalSince > 4_000 || now - rivalSince > 12_000)) else !known && sure || now - rivalSince > 20_000 && now - changed > 45_000
        if (go || s.whole) { look = first.key; known = true; changed = now; rival = null; if (named && s.seconds >= 24) fixed = true }
    }

    private fun players(m: MusicState, s: MusicSummary?, dt: Float, now: Long) {
        for (g in InstrumentGroup.entries) {
            if (g == InstrumentGroup.VOCALS) continue
            val v = m.levels[g] ?: 0f; val h = heard.getOrPut(g) { Heard(Styles.toolOf(g, s, look)!!) }; h.peak = maxOf(v, h.peak - dt * .004f, .25f); h.level = (v / h.peak).coerceIn(0f, 1f)
            val confirmed = s?.instruments?.any { com.israeliradio.app.analysis.ProfileAccumulator.groupOf(it.label) == g && it.score >= .15f } == true
            val enter = if (confirmed) .3f else if (s?.ready == true && now - began > 20_000) .6f else .45f
            if (v >= enter) h.above += dt else h.above = maxOf(0f, h.above - dt); if (v < .2f) h.below += dt else h.below = 0f
            Styles.toolOf(g, s, look)?.let { t -> if (t != h.tool && (!h.on || now - h.since > 12_000)) { h.tool = t; h.since = now } }
            if (!h.on && h.above >= (if (confirmed) 1.5f else 3f)) { h.on = true; h.since = now; h.below = 0f }
            // A confirmed player rests on stage; one that was only guessed leaves.
            if (h.on && h.below > (if (confirmed) 25f else 8f) && now - h.since > 12_000 && m.kind != SoundKind.TALK && m.levels.isNotEmpty()) { h.on = false; h.above = 0f }
        }
    }
}

/** The language of a text: by its letters, or by its small words. */
object Tongue {
    private val WORDS = mapOf(
        "en" to "the you and i to me it my in that of on your is with for love be we all this don't i'm know", "es" to "que de no la el y en mi me tu te yo un por es con lo si los para como una corazón", "fr" to "je de la le et les que tu pas un mon est à des en une qui dans pour moi toi c'est j'ai ne",
        "it" to "che di non la il e un mi per ti sei è una con io come se ma del tu amore sono più", "pt" to "que não eu de você o e um pra me meu é com do no uma se na seu te mais vou em coração", "de" to "ich du und die der nicht das ist ein mir mich in es wir dich so zu mein auf den wenn mit",
        "nl" to "ik je de het een en niet van dat is in me mijn jij we op voor maar wat zo met zijn", "tr" to "bir ben sen bu ve ne beni seni için gibi var yok aşk benim senin çok kadar da de mi", "sv" to "jag du och det är inte en att på som mig i för dig vi med har min så den",
        "pl" to "nie się w i to na że ja jest mi z ty co jak mnie do tak już cię dla", "ro" to "să nu și eu tu mă în de că te o la mi cu ce pe când dar inima",
    ).mapValues { it.value.split(' ').toSet() }
    fun of(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val n = HashMap<String, Int>(); var letters = 0
        for (c in text.take(4000)) { if (!c.isLetter()) continue; letters++
            val k = when (c.code) { in 0x590..0x5FF -> "he"; in 0x600..0x6FF -> "ar"; in 0x400..0x4FF -> "ru"; in 0x370..0x3FF -> "el"; in 0x3040..0x30FF -> "ja"; in 0xAC00..0xD7AF -> "ko"; in 0x4E00..0x9FFF -> "zh"; in 0x900..0x97F -> "hi"; in 0xE00..0xE7F -> "th"; in 0x1200..0x137F -> "am"; in 0x530..0x58F -> "hy"; in 0x10A0..0x10FF -> "ka"; else -> "latin" }
            n.merge(k, 1, Int::plus) }
        if (letters < 2) return null
        if ((n["ja"] ?: 0) > letters / 10) return "ja"
        val top = n.maxBy { it.value }.key; if (top == "ru" && text.any { it in "іїєґІЇЄҐ" }) return "uk"; if (top != "latin") return top
        val words = text.lowercase().split(Regex("[^\\p{L}'’]+")).map { it.replace('’', '\'') }.filter { it.isNotEmpty() }; if (words.size < 8) return null
        val scores = WORDS.map { (k, w) -> k to words.count { it in w } }.sortedByDescending { it.second }; val (best, hits) = scores[0]
        return best.takeIf { hits >= maxOf(3, words.size / 12) && hits > scores[1].second * 1.25 }
    }
    /** A few letters of the language, to fly through the pictures. */
    fun letters(language: String?): String = when (language) { "he" -> "אבגדהלמש"; "ar" -> "أبجدسلمن"; "ru", "uk" -> "АБЖЯФЛЮД"; "el" -> "ΑΒΓΔΛΣΦΩ"; "ja" -> "あいうえおかさた"; "ko" -> "가나다라마바사아"; "zh" -> "歌音乐心月花山水"; "hi" -> "अआकगतनमस"; "th" -> "กขคงจดตน"; "am" -> "ሀለመሠረሰቀበ"; "hy" -> "ԱԲԳԴԵԶԷԹ"; "ka" -> "აბგდევზთ"
        "es" -> "AÑEIOLRÁ"; "fr" -> "ÉAÇOÊULÀ"; "de" -> "ÄÖÜSßWKA"; "pt" -> "ÃÇOAÉLMU"; "it" -> "AEIOÙLRÈ"; "tr" -> "ÇĞİÖŞÜAK"; "sv" -> "ÅÄÖSKLVA"; "pl" -> "ŁĄĘŚŻÓKW"; "ro" -> "ĂÂÎȘȚAEU"; "nl" -> "AEIJOKLV"; "en" -> "ABLOVEYU"; else -> "♪♫♪♬♩♫♪♬" }
}
