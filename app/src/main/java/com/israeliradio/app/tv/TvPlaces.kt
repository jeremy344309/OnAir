package com.israeliradio.app.tv

import java.text.Normalizer
import java.util.Locale

/** Where a channel belongs: its country, category and part of a category, as read from a list's group. */
data class GroupParts(val country: String?, val category: String?, val sub: String?, val backup: Boolean = false)

/** Countries, languages and categories of TV channels. Pure: names in, short keys out. */
object TvPlaces {
    /** The "country" of channels made for the whole world. */
    const val INTERNATIONAL = "INT"

    /** Letters and digits only, without accents or case, in any alphabet. */
    fun key(s: String): String = buildString {
        for (c in Normalizer.normalize(s, Normalizer.Form.NFD)) if (c.isLetterOrDigit()) append(c.lowercaseChar())
    }

    // ---------------------------------------------------------------- countries

    private val ISO: Set<String> = Locale.getISOCountries().toSet()
    private val COUNTRY_NAMES: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (code in ISO) for (l in listOf(Locale.ENGLISH, Locale.forLanguageTag("he"))) Locale("", code).getDisplayCountry(l).takeIf { it.isNotBlank() && it != code }?.let { out.putIfAbsent(key(it), code) }
        for ((n, c) in listOf(
            "usa" to "US", "us" to "US", "america" to "US", "unitedstates" to "US", "unitedstatesofamerica" to "US", "ארהב" to "US", "ארצותהברית" to "US", "אמריקה" to "US",
            "uk" to "GB", "unitedkingdom" to "GB", "greatbritain" to "GB", "britain" to "GB", "england" to "GB", "בריטניה" to "GB", "הממלכההמאוחדת" to "GB", "אנגליה" to "GB",
            "israel" to "IL", "ישראל" to "IL", "uae" to "AE", "emirates" to "AE", "korea" to "KR", "southkorea" to "KR", "turkey" to "TR", "turkiye" to "TR", "טורקיה" to "TR",
            "czechrepublic" to "CZ", "holland" to "NL", "הולנד" to "NL", "russia" to "RU", "רוסיה" to "RU",
            "international" to INTERNATIONAL, "world" to INTERNATIONAL, "worldwide" to INTERNATIONAL, "global" to INTERNATIONAL, "intl" to INTERNATIONAL, "int" to INTERNATIONAL, "בינלאומי" to INTERNATIONAL, "ביןלאומי" to INTERNATIONAL, "עולמי" to INTERNATIONAL,
        )) out[n] = c
        out
    }

    /** A two-letter code as lists write it ("UK", "il", "US;CA" → the first). */
    fun code(s: String?): String? {
        val t = s?.split(';', ',', '/', ' ')?.firstOrNull { it.isNotBlank() }?.trim()?.uppercase(Locale.ROOT) ?: return null
        return when { t == "UK" -> "GB"; t in ISO -> t; t == "INT" || t == "INTL" || t == "WW" -> INTERNATIONAL; else -> country(s) }
    }

    /** The country a name stands for ("Israel", "ישראל", "USA"); null when it is no country's name. */
    fun country(name: String): String? = COUNTRY_NAMES[key(name)]

    /** The country at the end of an id like "news.il" or "news.il@HD". */
    fun countryOfId(id: String?): String? = id?.substringBefore('@')?.substringAfterLast('.', "")?.takeIf { it.length == 2 }?.uppercase(Locale.ROOT)?.let { if (it == "UK") "GB" else it }?.takeIf { it in ISO }

    private val MAIN_LANGUAGE: Map<String, String> = HashMap<String, String>().apply {
        fun put(lang: String, codes: String) = codes.split(' ').forEach { this[it] = lang }
        put("he", "IL"); put("en", "US GB IE AU NZ CA ZA NG GH KE JM TT PH SG"); put("fr", "FR MC SN CI CD CM ML BF"); put("de", "DE AT CH LI"); put("es", "ES MX AR CO CL PE VE UY PY BO EC CR PA GT HN SV NI DO CU PR")
        put("ar", "AE SA EG JO LB SY IQ KW QA BH OM YE PS MA DZ TN LY SD"); put("ru", "RU BY"); put("uk", "UA"); put("pt", "PT BR AO MZ"); put("it", "IT SM VA"); put("nl", "NL BE SR"); put("pl", "PL"); put("ro", "RO MD")
        put("el", "GR CY"); put("tr", "TR"); put("fa", "IR"); put("hi", "IN"); put("zh", "CN TW HK"); put("ja", "JP"); put("ko", "KR KP"); put("sv", "SE"); put("no", "NO"); put("da", "DK"); put("fi", "FI"); put("cs", "CZ"); put("sk", "SK")
        put("hu", "HU"); put("bg", "BG"); put("hr", "HR"); put("sr", "RS"); put("sl", "SI"); put("sq", "AL XK"); put("lt", "LT"); put("lv", "LV"); put("et", "EE"); put("ka", "GE"); put("hy", "AM"); put("az", "AZ"); put("kk", "KZ"); put("uz", "UZ")
        put("th", "TH"); put("vi", "VN"); put("id", "ID"); put("ms", "MY"); put("ur", "PK"); put("bn", "BD"); put("am", "ET"); put("is", "IS")
    }
    fun mainLanguage(country: String?): String? = MAIN_LANGUAGE[country]

    // ---------------------------------------------------------------- languages

    private val LANGUAGE_NAMES: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (l in Locale.getISOLanguages()) {
            val loc = Locale(l); val two = tidy(l)
            out.putIfAbsent(l, two); runCatching { loc.isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { out.putIfAbsent(it, two) }
            for (d in listOf(Locale.ENGLISH, Locale.forLanguageTag("he"))) loc.getDisplayLanguage(d).takeIf { it.isNotBlank() && it != l }?.let { out.putIfAbsent(key(it), two) }
        }
        for ((n, c) in listOf("hebrew" to "he", "heb" to "he", "עברית" to "he", "farsi" to "fa", "persian" to "fa", "mandarin" to "zh", "cmn" to "zh", "castilian" to "es", "ger" to "de", "fre" to "fr", "dut" to "nl", "gre" to "el", "rum" to "ro", "chi" to "zh", "nob" to "no", "nno" to "no", "arb" to "ar")) out[n] = c
        out
    }
    /** (Old names of codes: Java and Android still use some.) */
    private fun tidy(l: String) = when (l) { "iw" -> "he"; "in" -> "id"; "ji" -> "yi"; "nb", "nn" -> "no"; else -> l }

    /** "Hebrew", "heb", "iw", "עברית" → "he"; null when it is no language. */
    fun language(s: String): String? = LANGUAGE_NAMES[key(s.trim().substringBefore('-').ifEmpty { s })]

    fun languages(s: String?): List<String> = s?.split(';', ',', '/', '|')?.mapNotNull { language(it) }?.distinct().orEmpty()

    private val HINTS = listOf("Hebrew", "English", "Arabic", "Russian", "French", "Spanish", "German", "Italian", "Portuguese", "Turkish", "Persian", "Ukrainian", "Hindi", "Chinese", "Japanese", "Korean", "Polish", "Romanian", "Dutch", "Greek", "Amharic", "Yiddish", "עברית", "ערבית", "רוסית", "אנגלית", "צרפתית", "ספרדית", "אמהרית")
        .map { Regex("(?i)(?<!\\p{L})" + it + "(?!\\p{L})") to it }
    /** The language a channel's name mentions ("World News (Arabic)"). */
    fun languageInName(name: String): String? = HINTS.firstOrNull { (r, _) -> r.containsMatchIn(name) }?.let { language(it.second) }

    // ---------------------------------------------------------------- categories

    /** The categories the app knows, in the order they are shown. Any other group keeps its own name. */
    val CATEGORIES = listOf("general", "news", "entertainment", "movies", "kids", "sports", "documentary", "music", "lifestyle", "culture", "religion", "weather", "shopping")
    /** For channels without any. */
    const val OTHER = ""

    private val CATEGORY_NAMES: Map<String, String> = HashMap<String, String>().apply {
        fun put(k: String, names: String) = names.split('|').forEach { this[key(it)] = k }
        put("general", "general|public|family|public tv|general interest|כללי|ערוצים כלליים|שידור ציבורי")
        put("news", "news|news and business|business|legislative|politics|business news|news and politics|current affairs|parliament|חדשות|אקטואליה|חדשות ואקטואליה|כלכלה|עסקים")
        put("entertainment", "entertainment|general entertainment|comedy|classic|variety|reality|variety and entertainment|בידור|קומדיה|ריאליטי")
        put("movies", "movies|movie|film|films|cinema|series|movies and series|series and movies|tv shows|drama|tv series|סרטים|סדרות|סרטים וסדרות|קולנוע|דרמה")
        put("kids", "kids|children|childrens|kids and education|kids and family|education|educational|animation|cartoons|cartoon|baby|ילדים|ילדים ונוער|ילדים וחינוך|חינוך|נוער")
        put("sports", "sports|sport|ספורט")
        put("documentary", "documentary|documentaries|docs|nature|science|science and nature|history|nature and science|knowledge|דוקו|תיעודי|טבע|מדע|היסטוריה|דוקומנטרי|טבע ומדע")
        put("music", "music|music videos|מוזיקה|מוסיקה|מוזיקה וקליפים")
        put("lifestyle", "lifestyle|cooking|food|travel|relax|outdoor|auto|food and travel|home and garden|fashion|health|לייף סטייל|אוכל|בישול|טיולים|סגנון חיים")
        put("culture", "culture|arts|culture and arts|art|arts and culture|תרבות|אמנות|תרבות ואמנות")
        put("religion", "religion|religious|faith|religion and faith|judaism|דת|יהדות|דת ומסורת|מסורת")
        put("weather", "weather|מזג אוויר|מזג האוויר")
        put("shopping", "shop|shopping|קניות")
    }

    /** One of [CATEGORIES], or the group's own name when it is none of them; null for nothing. */
    fun category(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() && key(it) !in setOf("other", "undefined", "אחר", "none") }?.let { CATEGORY_NAMES[key(it.replace("&", " and "))] ?: it }

    private val BACKUP = Regex("(?i)\\bback-?ups?\\b|גיבוי|\\bspare\\b")
    fun isBackupGroup(group: String?) = group != null && BACKUP.containsMatchIn(group)

    /**
     * Reads "Israel - Sports - Soccer". The first part counts as the country only when it is one (by
     * name, or as [listCountry] says); otherwise the whole group is the category, as it stands.
     */
    fun group(group: String?, listCountry: String? = null): GroupParts {
        val parts = group.orEmpty().split(Regex("\\s+[-–]\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val spare = isBackupGroup(group)
        // "… - Backups" says what kind of entry it is, not where it belongs.
        if (parts.size > 1 && parts.last().let { l -> BACKUP.containsMatchIn(l) && key(l.replace(BACKUP, "")).isEmpty() }) parts.removeAt(parts.lastIndex)
        if (parts.isEmpty()) return GroupParts(null, null, null, spare)
        if (spare && parts.size == 1) parts[0] = parts[0].replace(BACKUP, "").trim().ifEmpty { return GroupParts(null, null, null, true) }
        val first = country(parts[0]) ?: code(parts[0])?.takeIf { it == listCountry }
        if (first == null || (parts.size == 1 && category(parts[0]) in CATEGORIES)) return GroupParts(null, category(parts.joinToString(" - ")), null, spare)
        return GroupParts(first, parts.getOrNull(1)?.let(::category), parts.drop(2).joinToString(" - ").ifEmpty { null }, spare)
    }
}
