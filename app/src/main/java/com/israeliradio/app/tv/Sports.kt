package com.israeliradio.app.tv

import java.util.concurrent.ConcurrentHashMap

/**
 * Which sport something is about: read from the words of a channel's name or of a programme in the guide.
 * A sport's own name ("tennis") counts for more than a competition's ("Champions League" exists in several
 * sports), and plain "football" is decided by the country.
 */
object Sports {
    /** The sports there are to choose from, in the order they are shown. */
    val KINDS: List<String> get() = RULES.map { it.key }

    private class Rule(val key: String, val names: Regex, val clues: Regex?)

    // (Words of languages written with letters: at the beginning of a word; those marked | at both ends.)
    private fun words(open: String, whole: String = "", anywhere: String = ""): Regex = Regex(
        listOfNotNull(
            open.ifEmpty { null }?.let { "(?<![\\p{L}\\p{N}])(?:$it)" },
            whole.ifEmpty { null }?.let { "(?<![\\p{L}\\p{N}])(?:$it)(?![\\p{L}\\p{N}])" },
            anywhere.ifEmpty { null },
        ).joinToString("|"), RegexOption.IGNORE_CASE,
    )

    // (A Hebrew word with the small words that are written together with it, but not in the middle of another: ראלי is no part of ישראלי.)
    private const val HE = "(?<!\\p{L})[בהוכלמש]{0,2}"

    private val RULES = listOf(
        Rule("soccer", words("soccer|f[uú]tbol(?! americano)|futebol(?! americano)|calcio|fu(?:ß|ss)ball|voetbal|futsal|piłka nożna|fotbal|futbal|футбол", "", "כדורגל|كرة القدم|كرة قدم|ποδόσφαιρο"),
            words("premier league|la ?liga|(?<!basketball )bundesliga|serie a(?!\\p{L})|ligue [12]|eredivisie|europa league|conference league|uefa|fifa|copa (?:libertadores|am[eé]rica|del rey|sudamericana)|(?<!strongman )champions league|liga de campeones|coppa italia|golazo|real madrid tv|barça tv|milan tv|inter tv|benfica tv", "mls|epl|afcon|mutv|lfctv", "ליגת האלופות|פרמייר ליג|לה ליגה|לאליגה|בונדסליגה|סרייה א|ליגת העל|ליגה לאומית|ליגה אירופית|מונדיאל|גביע המדינה|גביע העולם|ליגת האומות")),
        Rule("basketball", words("basketbal|baloncesto|basquete|basquet|pallacanestro|koszyków|baschet|баскетбол", "nba|wnba|euroleague|eurocup|b\\.?league", "כדורסל|كرة السلة|יורוליג|יורוקאפ|ליגת ווינר סל|(?<![A-Za-z])NBA(?![A-Za-z])"), null),
        Rule("american_football", words("american football|f[uú]tbol americano|futebol americano|college football|super ?bowl", "nfl|nfl network|cfb|xfl|ufl|cfl", "פוטבול|סופרבול|(?<![A-Za-z])NFL(?![A-Za-z])"), null),
        Rule("baseball", words("baseball|b[eé]isbol|beisebol|softball|world series(?! of)|бейсбол", "mlb|npb|kbo", "בייסבול|בייסבל|بيسبول"), null),
        Rule("hockey", words("(?:ice |field )?hockey|eishockey|hokej|stanley cup|хоккей", "nhl|khl|iihf", "$HE(?:הוקי)|هوكي|flohockey"), null),
        Rule("tennis", words("(?<!table )(?<!table-)tennis(?!tavolo)(?! de table)(?! de mesa)(?! da tavolo)|tenis(?! de mesa)(?! stołowy)|wimbledon|roland[ -]garros|davis cup|supertennis|теннис", "atp|wta|us open tennis|australian open", "טניס(?! שולחן)|ווימבלדון|רולאן גארוס|(?<!طاولة )تنس(?! الطاولة)"), words("grand slam")),
        Rule("table_tennis", words("table[ -]tennis|ping[ -]?pong|tischtennis|tennis de table|tenis de mesa|t[eê]nis de mesa|tennistavolo|tenis stołowy|настольный теннис", "ittf|wtt", "טניס שולחן|פינג[ -]?פונג|تنس الطاولة"), null),
        Rule("volleyball", words("(?:beach )?volleybal|v[oó]le[iy]bol|voleibol|pallavolo|siatków|волейбол", "vnl|fivb|cev", "כדורעף|الكرة الطائرة|كرة طائرة"), null),
        Rule("handball", words("handball|balonmano|pallamano|handebol|handbal|piłka ręczna|гандбол", "ehf", "כדוריד|كرة اليد"), null),
        Rule("wrestling", words("wrestling|wrestlemania|smackdown|lucha libre|ringen(?! um)|royal rumble|summerslam|борьба", "wwe|aew|tna|njpw", "היאבקות|مصارعة"), words("", "monday night raw|wwe raw")),
        Rule("fighting", words("boxing(?! day)|boxeo|kickboxing|kick[- ]boxing|muay thai|mixed martial arts|martial arts|judo|karate(?! kid)|taekwondo|boxkampf|pugilato|bare knuckle|бокс", "mma|ufc|pfl|bkfc|k-1|glory kickboxing", "איגרוף|אגרוף|קיקבוקס|ג'ודו|ג׳ודו|קרטה|טאקוונדו|אומנויות לחימה|אמנויות לחימה|ملاكمة|جودو"), null),
        Rule("athletics", words("(?<! at )(?<! vs )(?<! v )(?<!vs\\. )(?<!oakland )(?<!las vegas )athletics(?! (?:at|vs?\\.?|@) )|track (?:&|and|&amp;) field|track field|atletismo|atletica|leichtathletik|athl[eé]tisme|marathon (?:race|live|of)|diamond league|triathlon|ironman|decathlon|лёгкая атлетика|легкая атлетика", "", "אתלטיקה|ריצת מרתון|מרתון (?:ירושלים|תל אביב|לונדון|ברלין|ניו יורק|בוסטון|טבריה)|טריאתלון|ליגת היהלום|ألعاب القوى"), null),
        Rule("gymnastics", words("gymnasti(?:cs|que)|gimnasia|ginnastica|turnen|гимнастика", "", "התעמלות (?:אומנותית|אמנותית|מכשירים|קרקע)|אליפות .{0,20}התעמלות|جمباز"), null),
        Rule("swimming", words("swimming(?! pool)|nataci[oó]n|natation|nuoto|schwimmen|water ?polo|aquatics|diving (?:world|championship)|плавание", "", "שחייה|שחיה|כדורמים|سباحة"), null),
        Rule("cycling", words("cycling|ciclismo|cyclisme|radsport|tour de france|giro d[’'` ]?italia|la vuelta(?! al)|vuelta a espa|велоспорт", "uci", "מרוץ אופניים|אופניים|טור דה פראנס|ג'ירו ד|דו גלגלי"), null),
        Rule("motorsport", words("motor ?sport|formula (?:1|one|2|3|e)|f[oó]rmula (?:1|e)|formel 1|formule 1|nascar|motogp|moto gp|superbike|supercross|motocross|indycar|rally(?:cross| championship|e| tv)|monster jam|speedvision|floracing|racer (?:network|select|international)|drag racing|автоспорт", "f1|wrc|wec|dtm|nhra|imsa", "פורמולה|מוטו ג'י פי|מרוץ מכוניות|מרוצי מכוניות|$HE(?:ראלי)(?!\\p{L})|فورمولا"), words("grand prix", "", "גרנד פרי")),
        Rule("golf", words("", "golf|golf channel|pga|pga tour|lpga|liv golf|ryder cup|masters golf|гольф", "$HE(?:גולף)(?!\\p{L})|جولف"), null),
        Rule("rugby", words("rugby|six nations|регби", "nrl|afl", "רוגבי|رجبي"), null),
        Rule("cricket", words("cricket|t20|willow (?:sports|cricket|by)", "ipl|willow", "קריקט|كريكيت"), null),
        Rule("winter", words("skiing|ski (?:jump|alpin|world|weltcup|cross)|alpine ski|biathlon|snowboard|figure skating|ice skating|speed skating|curling|bobsle|wintersport|winter sports|esquí|esqui(?!\\p{L})|nordic combined|биатлон|фигурное катание", "", "$HE(?:סקי(?!\\p{L})|סקי אלפיני)|סנובורד|החלקה על הקרח|החלקה אומנותית|ביאתלון|קרלינג"), null),
        Rule("horses", words("horse racing|horse ?& ?country|equestrian|show jumping|hippique|h[ií]pica|equitazione|dressage|equidia", "", "מרוצי סוסים|מרוץ סוסים|רכיבה על סוסים|سباق الخيل"), null),
        Rule("table_games", words("snooker|darts|billiard|poker|chess|8[ -]?ball|bowling|бильярд|шахмат", "", "סנוקר|ביליארד|$HE(?:פוקר)(?!\\p{L})|שחמט|באולינג"), null),
        Rule("esports", words("e-?sports?(?!\\d)(?= |$)|league of legends|counter[- ]strike|dota", "", "$HE(?:אי-?ספורט)"), null),
    )
    private val BY_KEY = RULES.associateBy { it.key }
    /** Football where nobody says which. */
    private const val FOOTBALL = "football?"
    private val FOOTBALL_WORD = Regex("(?<![\\p{L}\\p{N}])(?<!american )(?<!college )football", RegexOption.IGNORE_CASE)
    private val AMERICANS = setOf("US", "CA")

    /** All words at once: most texts have none, and are done after one look. */
    private val ANY = Regex((RULES.flatMap { listOfNotNull(it.names.pattern, it.clues?.pattern) } + FOOTBALL_WORD.pattern).joinToString("|") { "(?:$it)" }, RegexOption.IGNORE_CASE)

    private fun named(t: String): Set<String> {
        val r = LinkedHashSet<String>(); for (x in RULES) if (x.names.containsMatchIn(t)) r += x.key
        if ("american_football" !in r && FOOTBALL_WORD.containsMatchIn(t)) r += FOOTBALL
        return r
    }
    /** The sports a text is about: by their own names, else by their competitions. */
    private fun kinds(t: String): Set<String> {
        if (t.isBlank() || !ANY.containsMatchIn(t)) return emptySet()
        val n = named(t)
        // ("Champions League Football": which football is said by the competition, not by the channel's country.)
        if (n == setOf(FOOTBALL) && BY_KEY.getValue("soccer").clues!!.containsMatchIn(t)) return setOf("soccer")
        return n.ifEmpty { RULES.filter { it.clues?.containsMatchIn(t) == true }.mapTo(LinkedHashSet()) { it.key } }
    }
    private fun decided(kinds: Set<String>, country: String?): Set<String> =
        if (FOOTBALL !in kinds) kinds else (kinds - FOOTBALL).let { k -> if ("soccer" in k) k else k + if (country in AMERICANS) "american_football" else "soccer" }

    /** The sport a list's own word names ("Football", "כדורסל"). */
    fun ofWord(word: String?, country: String? = null): String? = word?.let { decided(named(it), country).singleOrNull() }

    // ---------------------------------------------------------------- channels

    private val channels = ConcurrentHashMap<String, Set<String>>()
    private val NOT_SPORTS = setOf("kids", "movies", "music", "religion", "news", "shopping", "documentary", "culture")
    /** Names of channels that say it in a way no programme does. */
    private val CHANNEL_NAMES = listOf(
        "fighting" to words("fight(?:ing)? network|swerve combat|combat sports|\\p{L}+ fight(?!\\p{L})"), "soccer" to words("betis tv|fb tv|gs tv|bjk tv", "", "solocalcio|barca tv|barça tv"),
        "motorsport" to words("motor1|motori tv|canal motor|aci sport|powernation|auto ?moto|drag ?strip"), "horses" to words("dubai racing|turf|tjk tv|hipodromo|hipódromo|horse tv|equ ?tv|atg live|racing tv|tvg network"),
    )
    /** What a channel is about all day, from its name and its group: "Tennis TV", "Sports - Soccer". */
    fun ofChannel(c: TvChannel): Set<String> {
        if (c.category in NOT_SPORTS) return emptySet()
        if (channels.size > 20_000) channels.clear()
        return channels.getOrPut("${c.name}|${c.sub}|${c.category}|${c.country}") {
            decided(kinds(c.name) + listOfNotNull(c.sub, c.category).flatMap { kinds(it) } + (if (c.category == "sports") CHANNEL_NAMES.filter { it.second.containsMatchIn(c.name) }.map { it.first } else emptyList()), c.country).let { k -> k.intersect(BY_KEY.keys) }
        }
    }

    // ---------------------------------------------------------------- programmes

    private val SPORT = Regex("(?i)^(?:sports?|sports? .*|.* sports?|deportes?|esportes?|sportivo|спорт|ספורט.*)$")
    private val STORY = Regex("(?i)movie|film|series|drama|comedy|sitcom|reality|soap|kids|children|cartoon|animation|cooking|סרט|סדרה|קומדיה|ילדים|ריאליטי")
    /** Words of something that is played, not told: only these count on a channel that isn't about sports. */
    private val PLAYED = Regex("(?i)(?<![\\p{L}\\p{N}])(?:live|vs?\\.?|versus|final|finals|semi-?finals?|quarter-?finals?|league|cup|copa|coppa|championships?|tournament|match|matches|game \\d|matchday|highlights|en vivo|en directo|diretta|playoffs?|us open|open \\d{4}|grand prix|world series|olympics?)(?![\\p{L}\\p{N}])|\\d{4}/\\d{2}|שידור חי|שידור ישיר|ליגה|ליגת|גביע|גמר|אליפות|אליפויות|מוקדמות|מחזור|תקציר|מונדיאל|אולימפ")

    /**
     * What a programme is about, as it is kept with the guide: "soccer,tennis"; with a "!" in front when it is
     * surely a game and not, say, a film about one. Null: nothing about sports.
     */
    fun read(title: String, text: String? = null, tags: List<String> = emptyList()): String? {
        var k = kinds(title); val sport = tags.any { SPORT.matches(it.trim()) }; val story = tags.any { STORY.containsMatchIn(it) }
        var sure = k.isNotEmpty() && !story && (sport || PLAYED.containsMatchIn(title))
        if (k.isEmpty()) { k = tags.flatMapTo(LinkedHashSet()) { named(it) }; sure = k.isNotEmpty() && !story }
        // (A description may mention several: only one that speaks of one sport alone says something.)
        if (k.isEmpty() && text != null) { k = kinds(text).takeIf { it.size == 1 }.orEmpty(); sure = k.isNotEmpty() && sport && !story }
        return if (k.isEmpty()) null else (if (sure) "!" else "") + k.joinToString(",")
    }

    /** The sports of a programme kept by [read], on this channel. */
    fun of(kept: String, c: TvChannel): Set<String> {
        if (!kept.startsWith("!") && c.category != "sports" && ofChannel(c).isEmpty()) return emptySet()
        return decided(kept.removePrefix("!").split(',').toSet(), c.country).intersect(BY_KEY.keys)
    }
}

/** A programme about [kinds] of sport. */
class SportShow(val kinds: Set<String>, val program: TvProgram)

/** What the guides say about sports on each channel from [at] on, together with what the channels' names say. */
class SportShows(val at: Long, private val shows: Map<String, List<SportShow>>) {
    // (Nothing until the guide was read: the names are looked through together with it, away from the screen's own work.)
    fun kindsOf(c: TvChannel): Set<String> = if (at == 0L) emptySet() else shows[c.id]?.let { l -> l.flatMapTo(LinkedHashSet(Sports.ofChannel(c))) { it.kinds } } ?: Sports.ofChannel(c)
    /** The first programme about [kind] that isn't over; null: only the channel's name says so. */
    fun first(id: String, kind: String, now: Long): TvProgram? = shows[id]?.firstOrNull { kind in it.kinds && it.program.end > now }?.program

    /** The channels about [kind]: what is on now, then what comes, the soonest first, then those of which only the name is known. */
    fun list(from: List<TvChannel>, kind: String, now: Long = at): List<TvChannel> =
        from.filter { kind in kindsOf(it) }.map { it to first(it.id, kind, now) }.sortedBy { (_, p) -> if (p == null) Long.MAX_VALUE else maxOf(p.start, now) }.map { it.first }

    companion object { val NONE = SportShows(0, emptyMap()); const val HOURS = 24 }
}
