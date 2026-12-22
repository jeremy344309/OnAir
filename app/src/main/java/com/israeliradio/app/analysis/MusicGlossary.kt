package com.israeliradio.app.analysis

/**
 * Explanations for the Music insights pages: what each label means in music, and the words for
 * the finer sounds the sound model can name. English and Hebrew.
 */
object MusicGlossary {
    // ------------------------------------------------------------ the sound model's finer classes

    private val KIND_HE = mapOf(
        "Guitar" to "גיטרה", "Electric guitar" to "גיטרה חשמלית", "Acoustic guitar" to "גיטרה אקוסטית",
        "Steel guitar, slide guitar" to "גיטרת סלייד / סטיל", "Tapping (guitar technique)" to "טאפינג", "Strum" to "פריטת אקורדים",
        "Bass guitar" to "גיטרה בס", "Double bass" to "קונטרבס",
        "Drum kit" to "מערכת תופים", "Drum machine" to "מכונת תופים", "Drum" to "תוף", "Snare drum" to "תוף סנר", "Rimshot" to "רימשוט",
        "Drum roll" to "תופים מתגלגלים", "Bass drum" to "תוף בס", "Cymbal" to "מצלתיים", "Hi-hat" to "היי-הט",
        "Percussion" to "כלי הקשה", "Timpani" to "טימפני", "Tabla" to "טבלה", "Wood block" to "בלוק עץ", "Tambourine" to "טמבורין",
        "Rattle (instrument)" to "רעשן", "Maraca" to "מרקס", "Gong" to "גונג", "Tubular bells" to "פעמונים צינוריים",
        "Mallet percussion" to "כלי הקשה במקושים", "Marimba, xylophone" to "מרימבה / קסילופון", "Glockenspiel" to "פעמונית",
        "Vibraphone" to "ויברפון", "Steelpan" to "תוף פלדה",
        "Keyboard (musical)" to "קלידים", "Piano" to "פסנתר", "Electric piano" to "פסנתר חשמלי", "Organ" to "עוגב",
        "Electronic organ" to "עוגב חשמלי", "Hammond organ" to "עוגב המונד", "Harpsichord" to "צ׳מבלו",
        "Synthesizer" to "סינתיסייזר", "Sampler" to "סמפלר", "Theremin" to "תרמין", "Scratching (performance technique)" to "סקרץ׳",
        "Orchestra" to "תזמורת", "Bowed string instrument" to "כלי קשת", "String section" to "קבוצת כלי מיתר", "Violin, fiddle" to "כינור",
        "Pizzicato" to "פיציקטו", "Cello" to "צ׳לו", "Harp" to "נבל",
        "Brass instrument" to "כלי נשיפה ממתכת", "French horn" to "קרן יער", "Trumpet" to "חצוצרה", "Trombone" to "טרומבון",
        "Wind instrument, woodwind instrument" to "כלי נשיפה מעץ", "Flute" to "חליל", "Saxophone" to "סקסופון", "Clarinet" to "קלרינט",
        "Plucked string instrument" to "כלי מיתר בפריטה", "Banjo" to "בנג׳ו", "Sitar" to "סיטאר", "Mandolin" to "מנדולינה",
        "Zither" to "ציתר", "Ukulele" to "יוקללה", "Accordion" to "אקורדיון", "Harmonica" to "מפוחית", "Bagpipes" to "חמת חלילים",
        "Didgeridoo" to "דיג׳רידו", "Shofar" to "שופר",
        "Singing" to "שירה", "Choir" to "מקהלה", "Yodeling" to "יודל", "Chant" to "זמרה / פיוט", "Child singing" to "שירת ילדים",
        "Synthetic singing" to "שירה מעובדת", "Rapping" to "ראפ", "Humming" to "זמזום", "Vocal music" to "מוזיקה ווקאלית", "A capella" to "א-קפלה",
    )
    private val KIND_EN = mapOf(
        "Steel guitar, slide guitar" to "Slide / steel guitar", "Tapping (guitar technique)" to "Tapping", "Strum" to "Strumming",
        "Rattle (instrument)" to "Rattle", "Marimba, xylophone" to "Marimba / xylophone", "Keyboard (musical)" to "Keyboard",
        "Scratching (performance technique)" to "Scratching", "Violin, fiddle" to "Violin", "Wind instrument, woodwind instrument" to "Woodwind",
        "Synthetic singing" to "Processed vocals",
    )
    fun kind(label: String, he: Boolean): String = if (he) KIND_HE[label] ?: label else KIND_EN[label] ?: label

    /** Classes that describe how an instrument is played rather than which one it is. */
    private val TECHNIQUE = setOf("Tapping (guitar technique)", "Strum", "Pizzicato", "Scratching (performance technique)", "Drum roll", "Rimshot", "Rapping", "Humming", "Yodeling", "A capella")
    fun isTechnique(label: String) = label in TECHNIQUE

    private val TECHNIQUE_ABOUT_EN = mapOf(
        "Strum" to "Brushing across all the strings at once to play whole chords in rhythm.",
        "Tapping (guitar technique)" to "Hammering notes onto the neck with the fingertips, for fast runs of notes.",
        "Pizzicato" to "Plucking the strings of a violin or cello with the fingers instead of bowing.",
        "Scratching (performance technique)" to "Moving a record back and forth under the needle, a DJ technique from hip hop.",
        "Drum roll" to "Fast repeated strokes that blend into one sustained rumble, often to build up to something.",
        "Rimshot" to "Hitting the rim and the head of the snare together for a sharp crack.",
        "Rapping" to "Rhythmic speech over the beat instead of a sung melody.",
        "Humming" to "Singing with the mouth closed.",
        "Yodeling" to "Fast jumps between the chest voice and a high head voice.",
        "A capella" to "Voices alone, with no instruments.",
    )
    private val TECHNIQUE_ABOUT_HE = mapOf(
        "Strum" to "העברת היד על כל המיתרים יחד כדי לנגן אקורדים שלמים בקצב.",
        "Tapping (guitar technique)" to "הקשה על הצוואר בקצות האצבעות, לרצפים מהירים של צלילים.",
        "Pizzicato" to "פריטה באצבעות על מיתרי כינור או צ׳לו במקום נגינה בקשת.",
        "Scratching (performance technique)" to "הזזת תקליט קדימה ואחורה מתחת למחט – טכניקת די-ג׳יי מעולם ההיפ הופ.",
        "Drum roll" to "הקשות מהירות שמתמזגות לרעם אחד מתמשך, לרוב לפני שיא.",
        "Rimshot" to "הקשה על השפה ועל העור של הסנר יחד, לצליל חד.",
        "Rapping" to "דיבור קצבי על הביט במקום מנגינה מושרת.",
        "Humming" to "שירה בפה סגור.",
        "Yodeling" to "קפיצות מהירות בין קול החזה לקול ראש גבוה.",
        "A capella" to "קולות בלבד, בלי כלים.",
    )
    fun techniqueAbout(label: String, he: Boolean): String? = if (he) TECHNIQUE_ABOUT_HE[label] else TECHNIQUE_ABOUT_EN[label]

    // ------------------------------------------------------------ instrument families

    fun groupAbout(g: InstrumentGroup, he: Boolean): String = if (he) when (g) {
        InstrumentGroup.VOCALS -> "הקול האנושי – שירה, ראפ, מקהלה. ברוב השירים הוא נושא את המנגינה ואת המילים, ושאר הכלים נבנים סביבו."
        InstrumentGroup.GUITAR -> "כלי מיתר בפריטה. גיטרה אקוסטית נשמעת חמה וטבעית; חשמלית יכולה להיות נקייה או מעוותת. לרוב היא מנגנת אקורדים בקצב, ריפים חוזרים או סולו."
        InstrumentGroup.BASS -> "הקו הנמוך של השיר. הבס מחבר בין התופים להרמוניה: הוא מסמן את שורש האקורד ונותן לקצב משקל."
        InstrumentGroup.DRUMS -> "הלב הקצבי: תוף בס, סנר ומצלתיים. מערכת אמיתית נשמעת חיה ומשתנה; מכונת תופים חוזרת בדיוק, כמו ברוב הפופ והמוזיקה האלקטרונית."
        InstrumentGroup.PERCUSSION -> "כלי הקשה מעבר למערכת התופים – טמבורין, מרקס, דרבוקה, כלי מקושים. הם מוסיפים צבע ותנועה לקצב."
        InstrumentGroup.KEYS -> "פסנתר, עוגב וקלידים חשמליים. יכולים לנגן מנגינה והרמוניה יחד, ולכן משמשים גם כבסיס של שיר וגם לקישוטים."
        InstrumentGroup.SYNTH -> "צלילים אלקטרוניים שנוצרים במכשיר – פדים רכים, באסים עמוקים, מנגינות חדות. סימן היכר של פופ, אלקטרוני והיפ הופ."
        InstrumentGroup.STRINGS -> "כינור, ויולה, צ׳לו ותזמורת. מוסיפים רגש, עומק ותחושה קולנועית, בעיקר בבלדות ובפזמונים."
        InstrumentGroup.BRASS -> "חצוצרה, טרומבון וקרן. צליל בוהק וחזק – מוכר מג׳אז, פאנק, סקא ותזמורות."
        InstrumentGroup.WOODWINDS -> "חליל, קלרינט וסקסופון. סקסופון בולט בג׳אז ובסול; קלרינט וחליל בקלאסי ובכליזמר."
        InstrumentGroup.FOLK -> "כלי עם ומסורת – בוזוקי, מנדולינה, אקורדיון, מפוחית, סיטאר. נותנים לשיר צבע של מקום ותרבות."
    } else when (g) {
        InstrumentGroup.VOCALS -> "The human voice: singing, rap, choirs. In most songs it carries the melody and the words, and everything else is built around it."
        InstrumentGroup.GUITAR -> "A plucked string instrument. Acoustic guitar sounds warm and natural; electric can be clean or distorted. It usually strums chords in rhythm, plays repeating riffs, or takes a solo."
        InstrumentGroup.BASS -> "The song's low line. The bass ties the drums to the harmony: it marks each chord's root and gives the rhythm its weight."
        InstrumentGroup.DRUMS -> "The rhythmic heart: kick, snare and cymbals. A real kit sounds live and varied; a drum machine repeats exactly, as in most pop and electronic music."
        InstrumentGroup.PERCUSSION -> "Percussion beyond the drum kit: tambourine, shakers, hand drums, mallet instruments. They add colour and movement to the rhythm."
        InstrumentGroup.KEYS -> "Piano, organ and electric keyboards. They can play melody and harmony together, so they work both as a song's backbone and for decoration."
        InstrumentGroup.SYNTH -> "Electronically made sounds: soft pads, deep basses, sharp leads. A hallmark of pop, electronic music and hip hop."
        InstrumentGroup.STRINGS -> "Violin, viola, cello and orchestras. They add emotion, depth and a cinematic feel, especially in ballads and choruses."
        InstrumentGroup.BRASS -> "Trumpet, trombone and horn. A bright, powerful sound known from jazz, funk, ska and orchestras."
        InstrumentGroup.WOODWINDS -> "Flute, clarinet and saxophone. Sax stands out in jazz and soul; clarinet and flute in classical and klezmer."
        InstrumentGroup.FOLK -> "Folk and traditional instruments: bouzouki, mandolin, accordion, harmonica, sitar. They give a song the colour of a place and a culture."
    }

    /** How the family is used in this song, from how much of the music it plays in. */
    fun roleNote(share: Float?, he: Boolean): String? = when {
        share == null -> null
        share >= 0.7f -> if (he) "מנגן כמעט לאורך כל השיר – חלק מהבסיס שלו." else "Plays through almost all of the song: part of its backbone."
        share >= 0.4f -> if (he) "מנגן בחלקים גדולים מהשיר." else "Plays in large parts of the song."
        share >= 0.15f -> if (he) "מופיע ונעלם – כנראה בחלקים מסוימים, כמו פזמון או מעבר." else "Comes and goes, probably in certain parts such as a chorus or a bridge."
        else -> if (he) "נשמע רק מדי פעם – לצבע או לקישוט." else "Heard only now and then, for colour or decoration."
    }

    // ------------------------------------------------------------ moods

    /** The mood word's key (see [MusicText.mood]). */
    fun moodKey(s: MusicSummary): String? {
        val v = s.valence ?: return null
        val e = s.energy ?: return null
        return when {
            e > 0.6f && v > 0.25f -> "upbeat"
            e > 0.6f && v < -0.25f -> "intense"
            e > 0.6f -> "energetic"
            e < 0.35f && v > 0.25f -> "easygoing"
            e < 0.35f && v < -0.25f -> "melancholic"
            e < 0.35f -> "calm"
            v > 0.35f -> "cheerful"
            v < -0.35f -> "moody"
            else -> null
        }
    }

    fun moodAbout(key: String, he: Boolean): String = if (he) when (key) {
        "upbeat" -> "שמח ואנרגטי: מוזיקה שמחה ומלאת תנועה, שמזמינה לרקוד או לשיר יחד."
        "intense" -> "סוער: אנרגיה גבוהה עם צבע כהה או מתוח – כעס, דרמה, מתח."
        "energetic" -> "אנרגטי: הרבה תנועה ועוצמה, בלי נטייה ברורה לשמחה או לעצב."
        "easygoing" -> "רגוע ונעים: איטי ושקט אבל חיובי – נעים, חמים, משוחרר."
        "melancholic" -> "עצוב (מלנכולי): שקט וכבד – געגוע, עצב, התבוננות פנימה."
        "calm" -> "רגוע: מעט תנועה ועוצמה, בלי צבע רגשי חזק."
        "cheerful" -> "שמח: צבע רגשי חיובי בקצב בינוני."
        "moody" -> "קודר: צבע רגשי כהה בקצב בינוני."
        else -> ""
    } else when (key) {
        "upbeat" -> "Happy and full of movement: music that invites you to dance or sing along."
        "intense" -> "High energy with a dark or tense colour: anger, drama, suspense."
        "energetic" -> "Lots of drive and power, without a clear lean to happy or sad."
        "easygoing" -> "Slow and quiet but positive: pleasant, warm, relaxed."
        "melancholic" -> "Quiet and heavy: longing, sadness, looking inward."
        "calm" -> "Little movement or power, with no strong emotional colour."
        "cheerful" -> "A positive emotional colour at a medium pace."
        "moody" -> "A dark emotional colour at a medium pace."
        else -> ""
    }

    // ------------------------------------------------------------ tempo, key, chords, voice, sound

    fun tempoClass(bpm: Float, he: Boolean): String = when {
        bpm < 66 -> if (he) "איטי מאוד (לרגו–אדאג׳ו)" else "Very slow (largo–adagio)"
        bpm < 80 -> if (he) "איטי (אדאג׳ו–אנדנטה)" else "Slow (adagio–andante)"
        bpm < 108 -> if (he) "בינוני (אנדנטה–מודרטו)" else "Moderate (andante–moderato)"
        bpm < 132 -> if (he) "מהיר-בינוני (אלגרטו–אלגרו)" else "Lively (allegretto–allegro)"
        bpm < 168 -> if (he) "מהיר (אלגרו–ויוואצ׳ה)" else "Fast (allegro–vivace)"
        else -> if (he) "מהיר מאוד (פרסטו)" else "Very fast (presto)"
    }

    fun tempoAbout(he: Boolean): String = if (he)
        "קצב (BPM) הוא מספר הפעמות בדקה – הדופק שלפיו מוחאים כפיים או רוקדים. בלדות נעות בדרך כלל סביב 60–80, פופ סביב 100–130, האוס סביב 120–128, ודראם אנד בייס סביב 170."
    else "Tempo (BPM) is the number of beats per minute, the pulse you clap or dance to. Ballads usually sit around 60–80, pop around 100–130, house around 120–128, and drum & bass around 170."

    fun keyAbout(minor: Boolean, he: Boolean): String = if (he) (
        "הסולם (מפתח) הוא קבוצת הצלילים שהשיר בנוי עליה, והצליל שהוא \"חוזר הביתה\" אליו. " +
            if (minor) "בסולם מינורי יש צבע כהה או עצוב יותר." else "בסולם מז׳ורי יש צבע בהיר או שמח יותר."
        ) else (
        "The key is the set of notes a song is built on, and the note it feels like \"coming home\" to. " +
            if (minor) "A minor key tends to sound darker or sadder." else "A major key tends to sound brighter or happier."
        )

    fun relativeAbout(he: Boolean): String = if (he)
        "לכל סולם מז׳ורי יש סולם מינורי \"קרוב\" עם אותם צלילים בדיוק (דו מז׳ור ולה מינור). ניתוח צליל לבד מתקשה להבדיל ביניהם, ולכן מוצגים שניהם."
    else "Every major key has a \"relative\" minor with exactly the same notes (C major and A minor). Sound analysis alone often can't tell them apart, so both are shown."

    fun chordsAbout(he: Boolean): String = if (he)
        "אקורד הוא כמה צלילים שמתנגנים יחד. רוב שירי הפופ חוזרים על רצף קצר של 3–4 אקורדים (\"מהלך הרמוני\"); \"m\" מציין אקורד מינורי."
    else "A chord is several notes played together. Most pop songs repeat a short loop of 3–4 chords (a \"progression\"); \"m\" marks a minor chord."

    fun chordsApproximate(he: Boolean): String = if (he)
        "משוער: זוהה מהשיר כולו (לא מכלי מסוים), בלי אקורדי ספטים או מושהים ובלי מעברים מהירים. לנגינה – כדאי לבדוק באתר אקורדים."
    else "Approximate: worked out from the whole mix (not one instrument), without sevenths, suspended chords or fast changes. To play along, check a chords site."

    fun vocalsAbout(he: Boolean): String = if (he)
        "מודל קולי מעריך אם יש שירה בשיר, ואם כן – אם הקול נשמע נשי או גברי. זו הערכה לפי גוון הקול, לא זיהוי של הזמר/ת."
    else "A voice model estimates whether the song has singing and, if so, whether the voice sounds female or male. It goes by the tone of the voice; it doesn't identify the singer."

    fun soundAbout(electronic: Boolean, he: Boolean): String = if (he) (
        if (electronic) "אלקטרוני: הצליל נוצר בעיקר במכשירים – סינתיסייזרים, מכונות תופים, דגימות."
        else "אקוסטי: הצליל מגיע בעיקר מכלים שמפיקים צליל באופן פיזי (מיתרים, עורות תופים, אוויר) ולא אלקטרוני – גיטרות, פסנתר, תופים, כלי מיתר."
        ) else (
        if (electronic) "Electronic: the sound is made mostly by machines: synthesizers, drum machines, samples."
        else "Acoustic: the sound comes mostly from instruments that make it physically (strings, drum skins, air) rather than electronically: guitars, piano, drums, strings."
        )

    fun mediterraneanAbout(he: Boolean): String = if (he)
        "ים תיכוני / מזרחי: צלילים וסולמות מהמזרח התיכון ומאגן הים התיכון – כלים כמו בוזוקי, עוד ודרבוקה, סלסולים בשירה ומקצבים כמו צ׳יפטטלי. כולל מוזיקה מזרחית, יוונית (לאיקו) וראי."
    else "Mediterranean / Middle Eastern: sounds and scales of the Middle East and the Mediterranean: bouzouki, oud and darbuka, ornamented singing, rhythms like the chiftetelli. Includes Mizrahi, Greek laïkó and raï."

    // ------------------------------------------------------------ the song databases' genre

    private val GENERIC = setOf("music", "musik", "israeli", "israel", "hebrew", "world", "worldwide", "international", "other", "pop/rock",
        "מוזיקה", "מוסיקה", "ישראלי", "ישראלית", "עברי", "עברית", "שירים")
    private val SYNONYMS = mapOf(
        "hiphop" to "hiphop", "rap" to "hiphop", "rnb" to "rnb", "r&b" to "rnb", "soul" to "rnb", "electronica" to "electronic",
        "dance" to "electronic", "edm" to "electronic", "house" to "electronic", "techno" to "electronic", "mizrahi" to "mizrahi",
        "mizrahit" to "mizrahi", "mediterranean" to "mizrahi", "middle eastern" to "mizrahi", "laiko" to "mizrahi", "singer/songwriter" to "folk",
        "singersongwriter" to "folk", "country" to "country", "alternative" to "rock", "indie" to "rock", "metal" to "rock", "punk" to "rock",
        "christian" to "gospel", "soundtrack" to "stage", "musicals" to "stage", "reggaeton" to "latin",
        // Hebrew genre names (file tags, Wikidata).
        "מזרחית" to "mizrahi", "מזרחי" to "mizrahi", "תיכונית" to "mizrahi", "תיכוני" to "mizrahi", "פופ" to "pop", "רוק" to "rock",
        "היפ" to "hiphop", "הופ" to "hiphop", "ראפ" to "hiphop", "אלקטרונית" to "electronic", "אלקטרוני" to "electronic", "ג׳אז" to "jazz",
        "ג'אז" to "jazz", "פולק" to "folk", "קלאסית" to "classical", "קלאסי" to "classical", "רגאיי" to "reggae", "בלוז" to "blues",
        "דאנס" to "electronic", "טראנס" to "electronic", "לטיני" to "latin", "פאנק" to "funk", "סול" to "rnb", "ילדים" to "children",
    )
    private fun words(text: String): Set<String> {
        val t = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .replace("hip-hop", "hiphop").replace("hip hop", "hiphop").replace("r&b", "rnb").replace("singer/songwriter", "singersongwriter")
            .replace("middle eastern", "mizrahi")
        return t.split(Regex("[^a-z0-9א-ת]+")).filter { it.length >= 2 && it !in GENERIC }.map { SYNONYMS[it] ?: it }.toSet()
    }

    /**
     * The song database's genre when it says something none of the five styles shown does
     * ("Mizrahi" next to "Pop Rock"), else null (same idea in other words, like "Pop" and "Israeli Pop").
     */
    fun differentGenre(db: String?, s: MusicSummary): String? {
        val g = db?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val dbWords = words(g)
        if (dbWords.isEmpty()) return null
        val me = MusicText.isMediterranean(s)
        val modelWords = s.styles.filterNot { it.label.startsWith("Non-Music") }.take(5)
            .flatMap { words(MusicText.styleName(it.label)) + words(MusicText.genreOf(it.label)) }.toSet() + (if (me) setOf("mizrahi") else emptySet())
        if (modelWords.isEmpty()) return null
        return if (dbWords.any { it in modelWords }) null else g
    }

    /** "iTunes", "Shazam", "the file's tags" or a plain "song database". */
    fun genreSource(from: String?, he: Boolean): String = when (from) {
        "iTunes" -> "iTunes"; "Shazam" -> "Shazam"
        "tags" -> if (he) "תגיות הקובץ" else "file tags"
        "Wikidata" -> "Wikidata"
        else -> if (he) "מאגר שירים" else "song database"
    }
}
