package com.israeliradio.app.data

import java.util.Locale

/** A country's stations, sorted into rows. */
data class CountryPage(
    val top: List<Station>,
    val sections: List<Section>,
    val all: List<Station>,
) {
    enum class Kind { NEWS, HITS, MUSIC, SPORTS, RELIGION, ABROAD }
    data class Section(val kind: Kind, val stations: List<Station>)
}

/** An entry of TuneIn's list for a country (its genres are filled in by the stations themselves). */
data class TuneInEntry(val id: String, val name: String, val genre: String?, val reliability: Int, val bitrate: Int, val codec: String?)

/**
 * Builds a country's page from the two directories. The community directory knows what is played
 * most but anyone can list anything under any country, often without a genre; TuneIn knows the
 * right country and genre but not how popular a station is. Together they give a usable page.
 */
object CountryPages {
    private val NEWS = Regex("(?i)news|\\btalk|current affairs|politic|public radio|speech|notici|nachricht|actualit|notizie|informa|новост|חדשות|אקטואליה|شؤون|أخبار|report|parliament|business")
    private val RELIGION = Regex("(?i)christi|gospel|religio|islam|quran|coran|qur|catholic|cathol|worship|jewish|judaism|torah|church|prayer|pentecost|bible|biblia|evangel|spiritual|hindu|buddh|devotional|bhakti|kabbal|hymn|orthodox|\\bfaith|jesus|דתי|תורה|قرآن|إسلام")
    private val SPORTS = Regex("(?i)\\bsport|football|soccer|cricket|deporte|futbol|fútbol|calcio|ספורט")
    private val HITS = Regex("(?i)\\bhits?\\b|top ?40|\\bpop\\b|\\bchr\\b|contemporary|charts?\\b|exitos|éxitos|\\bdance\\b|hip ?hop|urban|להיטים")
    private val MUSIC = Regex("(?i)music|música|musica|musik|rock|jazz|class|oldies|\\d0s|folk|country|reggae|latin|soul|r&b|rnb|electro|house|techno|chill|lounge|african|afro|ballad|metal|blues|easy listening|traditional|world|variety|dancehall|מוזיקה")

    /** Big foreign broadcasters people list under every country: name → home countries. */
    private val BRANDS = listOf(
        Regex("(?i)^sky news\\b(?! arabia)") to setOf("GB"), Regex("(?i)\\bcbs news\\b|\\bfox news\\b|\\bmsnbc\\b|\\bcnn\\b|\\bnpr\\b|voice of america|\\bvoa\\b") to setOf("US"),
        Regex("(?i)talk ?radio$|^talk ?sport|^lbc\\b|\\bbbc\\b") to setOf("GB"), Regex("(?i)\\bcgtn\\b") to setOf("CN"), Regex("(?i)\\brfi\\b|france 24|\\bfrance info") to setOf("FR"),
        Regex("(?i)^dw\\b|deutsche welle") to setOf("DE"), Regex("(?i)al jazeera") to setOf("QA"), Regex("(?i)sonlife|\\bcbn\\b|moody radio|family radio") to setOf("US"),
        Regex("(?i)euronews") to setOf("FR", "BE"), Regex("(?i)\\bnhk\\b") to setOf("JP"), Regex("(?i)\\btrt\\b") to setOf("TR"),
    )

    private val COUNTRY_NAMES: Map<String, String> by lazy {
        Locale.getISOCountries().associateWith { Station.normalize(Locale("", it).getDisplayCountry(Locale.ENGLISH)) }.filterValues { it.length >= 5 }
    }

    /** True for a station of another country that was listed under [cc]. */
    fun isForeign(st: Station, cc: String): Boolean {
        val code = cc.uppercase()
        if (BRANDS.any { (re, home) -> re.containsMatchIn(st.name) && code !in home }) return true
        val words = " " + Station.normalize(st.name) + " "
        val own = COUNTRY_NAMES[code]
        if (own != null && words.contains(" $own ")) return false
        return COUNTRY_NAMES.any { (c, n) -> c != code && n !in AMBIGUOUS && words.contains(" $n ") }
    }

    /** Country names that are also ordinary names of places, people or music in station names. */
    private val AMBIGUOUS = setOf("jersey", "georgia", "jordan", "guinea", "niger", "chile", "india", "mexico", "panama", "france", "israel", "ireland", "italy", "spain", "poland", "greece")

    fun kindOf(st: Station): CountryPage.Kind? {
        val tags = st.tags.joinToString(" | ")
        fun has(re: Regex) = re.containsMatchIn(tags)
        val named = st.name
        return when {
            has(RELIGION) || RELIGION.containsMatchIn(named) -> CountryPage.Kind.RELIGION
            has(SPORTS) && !has(MUSIC) || SPORTS.containsMatchIn(named) -> CountryPage.Kind.SPORTS
            has(NEWS) && !(has(HITS) && !NEWS.containsMatchIn(st.tags.first())) || Regex("(?i)\\bnews\\b|\\btalk\\b|חדשות").containsMatchIn(named) -> CountryPage.Kind.NEWS
            has(HITS) -> CountryPage.Kind.HITS
            has(MUSIC) -> CountryPage.Kind.MUSIC
            else -> null
        }
    }

    /** One entry per station: the most played one, with the other entries' links kept as spare links. */
    fun mergeCopies(list: List<Station>, cc: String): List<Station> {
        val byKey = LinkedHashMap<String, Station>()
        val byLink = HashMap<String, String>()
        for (st in list) {
            val link = st.streams.firstOrNull()?.let(StationNames::linkKey) ?: continue
            val key = byLink[link] ?: StationNames.key(st.name, cc)
            val first = byKey[key]
            byLink.putIfAbsent(link, key)
            if (first == null) { byKey[key] = st; continue }
            byKey[key] = first.copy(
                streams = (first.streams + st.streams).distinctBy(StationNames::linkKey).take(4),
                logo = first.logo ?: st.logo,
                tags = if (kindOf(first) == null && kindOf(st) != null) (st.tags + first.tags).distinct().take(12) else first.tags,
                clicks = first.clicks + st.clicks,
                votes = maxOf(first.votes, st.votes),
                language = first.language ?: st.language,
            )
        }
        return byKey.values.toList()
    }

    fun build(cc: String, played: List<Station>, tuneIn: List<TuneInEntry>, failing: Set<String> = emptySet()): CountryPage {
        val code = cc.uppercase()
        val entries = HashMap<String, TuneInEntry>()
        tuneIn.forEach { e ->
            val k = StationNames.key(e.name, code)
            val old = entries[k]
            if (old == null || old.genre == null || e.reliability > old.reliability && e.genre != null) entries[k] = e
        }
        val good = played.filter { Discover.good(it) }
        val (abroad, home) = good.partition { isForeign(it, code) }
        val used = HashSet<String>()
        val merged = mergeCopies(home, code).map { st ->
            val k = StationNames.key(st.name, code)
            val e = entries[k] ?: return@map st
            used += k
            st.copy(
                tags = (listOfNotNull(e.genre?.lowercase()) + st.tags).distinct().take(12),
                logo = st.logo ?: tuneInLogo(e.id),
            )
        }
        val extra = entries.filterKeys { it !in used }.values.filter { it.reliability >= 90 }
            .map { TuneInClient.station(it.id, StationNames.clean(it.name), it.genre, it.bitrate, it.codec).copy(countryCode = code) }
        val all = (merged.sortedByDescending { it.clicks } + extra).filter { it.id !in failing }
        val byKind = all.groupBy { kindOf(it) }
        val sections = listOf(CountryPage.Kind.NEWS, CountryPage.Kind.HITS, CountryPage.Kind.MUSIC, CountryPage.Kind.SPORTS, CountryPage.Kind.RELIGION)
            .mapNotNull { k -> byKind[k]?.takeIf { it.size >= 2 }?.let { CountryPage.Section(k, it.take(40)) } } +
            listOfNotNull(mergeCopies(abroad, code).filter { it.id !in failing }.takeIf { it.isNotEmpty() }?.let { CountryPage.Section(CountryPage.Kind.ABROAD, it.take(20)) })
        return CountryPage(all.take(12), sections, all)
    }

    private fun tuneInLogo(id: String) = "https://cdn-radiotime-logos.tunein.com/${id}q.png"

    /** TuneIn's list for each country ("UG" → "r100433"), so a country page needs one request instead of three. */
    val TUNEIN_REGIONS: Map<String, String> by lazy { REGIONS.split(' ').associate { it.take(2) to "r" + it.drop(2) } }

    private const val REGIONS = "AD100290 AE100435 AF100287 AL100288 AM100295 AO101220 AR100294 AS101565 AT101221 AU101356 AZ101222 BA100309 BD100301 BE100304 BF100314 BG101225 BH100300 BI100316 " +
        "BJ100997 BM100306 BN100313 BO100308 BR101223 BW100310 BY100303 BZ100305 CA101227 CD101627 CF100320 CG100327 CH100422 CI100330 CK100329 CL101229 CM101226 CN100322 " +
        "CO100325 CR101230 CV101228 CY101231 CZ101232 DE100346 DK101233 DZ100289 EC100335 EE101237 EG101236 ES100416 ET100339 FI101239 FJ101238 FK100340 FR101240 GA101241 " +
        "GB101309 GE101435 GF100343 GH101243 GL100348 GM101242 GN100351 GQ100337 GR101244 GT100350 GU100465 GW101246 GY101247 HK100354 HN100353 HR100331 HU101249 ID100356 " +
        "IE101252 IL100358 IN100355 IQ101251 IR100357 IS101250 IT100359 JO100361 JP101255 KE100363 KG101257 KH100317 KM100326 KR100367 KW101256 KZ100362 LB100370 LI100373 " +
        "LK101296 LR100371 LT100374 LU101262 LV101259 LY101261 MA101276 MC101274 MD101273 ME101358 MG101264 MK101263 ML101267 MM100382 MN101275 MP100481 MT101268 MU101270 " +
        "MW100376 MX101271 MY101265 MZ101277 NA100383 NC100387 NE101280 NG101281 NI100388 NL100385 NO100392 NP101278 NZ101279 OM101282 PA101284 PE101285 PF100344 PH100396 " +
        "PK101283 PL100398 PM100419 PS100393 PT101286 PY100395 QA100399 RE100400 RO101287 RS101357 RU100401 RW101288 SA101291 SB100413 SC100408 SD101298 SE101300 SG101293 " +
        "SI100411 SK100410 SL100409 SN101292 SO101294 SR101299 ST100406 SV100336 SY101301 SZ100421 TD100321 TG101305 TH101304 TK100427 TL100334 TN101307 TR101308 TW101302 " +
        "TZ101303 UA100434 UG100433 US100436 UY101310 UZ101311 VA101312 VE101313 VN101314 WF100443 XK102406 YE101315 YT100379 ZA101295 ZM101316 ZW101317"
}
