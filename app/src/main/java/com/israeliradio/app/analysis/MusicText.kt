package com.israeliradio.app.analysis

/** Words for the music estimates, in English or Hebrew. */
object MusicText {
    private val GENRE_HE = mapOf(
        "Blues" to "בלוז", "Brass & Military" to "כלי נשיפה וצבאי", "Children's" to "ילדים", "Classical" to "קלאסי",
        "Electronic" to "אלקטרוני", "Folk, World, & Country" to "פולק ועולם", "Funk / Soul" to "פאנק וסול", "Hip Hop" to "היפ הופ",
        "Jazz" to "ג׳אז", "Latin" to "לטיני", "Non-Music" to "דיבור", "Pop" to "פופ", "Reggae" to "רגאיי", "Rock" to "רוק",
        "Stage & Screen" to "סרטים ומחזות זמר",
    )
    private val MEDITERRANEAN = setOf("Laïkó", "Raï", "Éntekhno")

    /** "Indie Rock" from "Rock---Indie Rock". */
    fun styleName(label: String): String = label.substringAfter("---")
    fun genreOf(label: String): String = label.substringBefore("---")
    fun genreName(genre: String, he: Boolean): String = if (he) GENRE_HE[genre] ?: genre else genre

    /** Sounds Mediterranean / Middle Eastern (the sound model, or a Greek/North African style in the top two). */
    fun isMediterranean(s: MusicSummary): Boolean = (s.middleEastern ?: 0f) > 0.25f || s.styles.take(2).any { styleName(it.label) in MEDITERRANEAN }

    /** The style line: up to two styles, with "Middle Eastern" when it sounds like it. */
    fun styles(s: MusicSummary, he: Boolean, max: Int = 2): List<String> {
        val out = ArrayList<String>()
        val me = isMediterranean(s)
        if (me) out += if (he) "ים תיכוני / מזרחי" else "Mediterranean / Middle Eastern"
        for (st in s.styles) {
            if (out.size >= max) break
            val name = styleName(st.label)
            if (me && name in MEDITERRANEAN) continue
            if (genreOf(st.label) == "Non-Music") continue
            if (st.score < 0.08f && out.isNotEmpty()) break
            if (out.none { it.equals(name, true) }) out += name
        }
        return out
    }

    private val INSTRUMENT_EN = mapOf(
        "accordion" to "Accordion", "acousticbassguitar" to "Acoustic bass", "acousticguitar" to "Acoustic guitar", "bass" to "Bass",
        "beat" to "Beat", "bell" to "Bells", "bongo" to "Bongos", "brass" to "Brass", "cello" to "Cello", "clarinet" to "Clarinet",
        "classicalguitar" to "Classical guitar", "computer" to "Computer", "doublebass" to "Double bass", "drummachine" to "Drum machine",
        "drums" to "Drums", "electricguitar" to "Electric guitar", "electricpiano" to "Electric piano", "flute" to "Flute",
        "guitar" to "Guitar", "harmonica" to "Harmonica", "harp" to "Harp", "horn" to "Horn", "keyboard" to "Keyboard", "oboe" to "Oboe",
        "orchestra" to "Orchestra", "organ" to "Organ", "pad" to "Synth pad", "percussion" to "Percussion", "piano" to "Piano",
        "pipeorgan" to "Pipe organ", "rhodes" to "Rhodes piano", "sampler" to "Sampler", "saxophone" to "Saxophone", "strings" to "Strings",
        "synthesizer" to "Synthesizer", "trombone" to "Trombone", "trumpet" to "Trumpet", "viola" to "Viola", "violin" to "Violin", "voice" to "Vocals",
    )
    private val INSTRUMENT_HE = mapOf(
        "accordion" to "אקורדיון", "acousticbassguitar" to "בס אקוסטי", "acousticguitar" to "גיטרה אקוסטית", "bass" to "בס",
        "beat" to "ביט", "bell" to "פעמונים", "bongo" to "בונגו", "brass" to "כלי נשיפה ממתכת", "cello" to "צ׳לו", "clarinet" to "קלרינט",
        "classicalguitar" to "גיטרה קלאסית", "computer" to "מחשב", "doublebass" to "קונטרבס", "drummachine" to "מכונת תופים",
        "drums" to "תופים", "electricguitar" to "גיטרה חשמלית", "electricpiano" to "פסנתר חשמלי", "flute" to "חליל",
        "guitar" to "גיטרה", "harmonica" to "מפוחית", "harp" to "נבל", "horn" to "קרן", "keyboard" to "קלידים", "oboe" to "אבוב",
        "orchestra" to "תזמורת", "organ" to "עוגב", "pad" to "פד סינתיסייזר", "percussion" to "כלי הקשה", "piano" to "פסנתר",
        "pipeorgan" to "עוגב כנסייה", "rhodes" to "פסנתר רודס", "sampler" to "סמפלר", "saxophone" to "סקסופון", "strings" to "כלי מיתר",
        "synthesizer" to "סינתיסייזר", "trombone" to "טרומבון", "trumpet" to "חצוצרה", "viola" to "ויולה", "violin" to "כינור", "voice" to "שירה",
    )
    fun instrument(tag: String, he: Boolean): String = (if (he) INSTRUMENT_HE[tag] else INSTRUMENT_EN[tag]) ?: tag

    fun group(g: InstrumentGroup, he: Boolean): String = when (g) {
        InstrumentGroup.VOCALS -> if (he) "שירה" else "Vocals"
        InstrumentGroup.GUITAR -> if (he) "גיטרה" else "Guitar"
        InstrumentGroup.BASS -> if (he) "בס" else "Bass"
        InstrumentGroup.DRUMS -> if (he) "תופים" else "Drums"
        InstrumentGroup.PERCUSSION -> if (he) "כלי הקשה" else "Percussion"
        InstrumentGroup.KEYS -> if (he) "קלידים" else "Keys"
        InstrumentGroup.SYNTH -> if (he) "סינתי" else "Synth"
        InstrumentGroup.STRINGS -> if (he) "כלי מיתר" else "Strings"
        InstrumentGroup.BRASS -> if (he) "נשיפה ממתכת" else "Brass"
        InstrumentGroup.WOODWINDS -> if (he) "נשיפה מעץ" else "Woodwinds"
        InstrumentGroup.FOLK -> if (he) "כלי עם" else "Folk instruments"
    }

    private val THEME_HE = mapOf(
        "action" to "אקשן", "adventure" to "הרפתקה", "advertising" to "פרסומי", "background" to "רקע", "ballad" to "בלדה", "calm" to "רגוע",
        "children" to "ילדים", "christmas" to "חג המולד", "commercial" to "מסחרי", "cool" to "קול", "corporate" to "תאגידי", "dark" to "אפל",
        "deep" to "עמוק", "documentary" to "תיעודי", "drama" to "דרמה", "dramatic" to "דרמטי", "dream" to "חלומי", "emotional" to "מרגש",
        "energetic" to "אנרגטי", "epic" to "אפי", "fast" to "מהיר", "film" to "סרט", "fun" to "כיפי", "funny" to "מצחיק", "game" to "משחק",
        "groovy" to "גרובי", "happy" to "שמח", "heavy" to "כבד", "holiday" to "חגיגי", "hopeful" to "מלא תקווה", "inspiring" to "מעורר השראה",
        "love" to "אהבה", "meditative" to "מדיטטיבי", "melancholic" to "מלנכולי", "melodic" to "מלודי", "motivational" to "ממריץ",
        "movie" to "סרט", "nature" to "טבע", "party" to "מסיבה", "positive" to "חיובי", "powerful" to "עוצמתי", "relaxing" to "מרגיע",
        "retro" to "רטרו", "romantic" to "רומנטי", "sad" to "עצוב", "sexy" to "סקסי", "slow" to "איטי", "soft" to "רך", "soundscape" to "נוף צלילי",
        "space" to "חללי", "sport" to "ספורט", "summer" to "קיצי", "trailer" to "טריילר", "travel" to "מסע", "upbeat" to "קצבי", "uplifting" to "מרומם",
    )
    /** Themes that describe what a song is used for rather than how it sounds are left out. */
    private val THEME_SKIP = setOf("advertising", "commercial", "corporate", "background", "documentary", "film", "movie", "trailer", "game", "christmas", "holiday", "children", "sport", "travel", "nature", "space")
    fun themes(s: MusicSummary, he: Boolean, max: Int = 2): List<String> =
        s.themes.filter { it.label !in THEME_SKIP }.take(max).map { if (he) THEME_HE[it.label] ?: it.label else it.label.replaceFirstChar { c -> c.uppercase() } }

    /** A short mood word from the mood models. */
    fun mood(s: MusicSummary, he: Boolean): String? = MusicGlossary.moodKey(s)?.let { moodWord(it, he) }

    fun moodWord(key: String, he: Boolean): String = when (key) {
        "upbeat" -> if (he) "שמח ואנרגטי" else "Upbeat"
        "intense" -> if (he) "סוער" else "Intense"
        "energetic" -> if (he) "אנרגטי" else "Energetic"
        "easygoing" -> if (he) "רגוע ונעים" else "Easygoing"
        "melancholic" -> if (he) "עצוב" else "Melancholic"
        "calm" -> if (he) "רגוע" else "Calm"
        "cheerful" -> if (he) "שמח" else "Cheerful"
        else -> if (he) "קודר" else "Moody"
    }

    fun vocals(s: MusicSummary, he: Boolean): String? {
        val v = s.voice ?: return null
        return when {
            v < 0.3f -> if (he) "אינסטרומנטלי" else "Instrumental"
            v > 0.6f && (s.female ?: 0.5f) > 0.7f -> if (he) "שירה נשית" else "Female vocals"
            v > 0.6f && (s.female ?: 0.5f) < 0.3f -> if (he) "שירה גברית" else "Male vocals"
            else -> null
        }
    }

    fun sound(s: MusicSummary, he: Boolean): String? {
        val a = s.acoustic ?: return null; val e = s.electronic ?: return null
        return when {
            a > 0.65f && e < 0.35f -> if (he) "אקוסטי" else "Acoustic"
            e > 0.65f && a < 0.35f -> if (he) "אלקטרוני" else "Electronic"
            else -> null
        }
    }

    fun tempo(s: MusicSummary, he: Boolean): String? =
        s.bpm?.takeIf { (s.bpmConfidence ?: 0f) >= 0.15f }?.let { if (he) "\u2066${it.toInt()} BPM\u2069" else "${it.toInt()} BPM" }

    fun key(s: MusicSummary, he: Boolean): String? = s.key?.takeIf { it.confidence >= 0.45f && s.seconds >= 12 }?.pairName(he)

    /** One line for the car's Song info tab: "Indie Rock · Guitar, drums · 120 BPM · A minor". */
    fun carLine(s: MusicSummary, he: Boolean, dbGenre: String? = null): String? {
        if (!s.ready) return null
        val inst = s.groupLevels.entries.sortedByDescending { it.value }.take(3).map { group(it.key, he) }
        val style = styles(s, he, 1).firstOrNull()
        // The song database's genre when it differs, only if the line still fits the car's screen.
        val styleWithDb = MusicGlossary.differentGenre(dbGenre, s)?.let { g -> style?.let { "$it ($g)" } }
        fun line(st: String?) = listOfNotNull(st, inst.takeIf { it.isNotEmpty() }?.joinToString(", "), tempo(s, he), key(s, he))
            .takeIf { it.isNotEmpty() }?.joinToString(" · ")
        return line(styleWithDb)?.takeIf { styleWithDb != null && it.length <= 64 } ?: line(style)
    }
}
