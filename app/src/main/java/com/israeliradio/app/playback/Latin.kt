package com.israeliradio.app.playback

import java.text.Normalizer

/**
 * Writes any text in plain Latin letters, for car radios that have no others. Hebrew is spelled by
 * sound, roughly: it has no vowels in writing, so common words come from a list and the rest follows
 * letter rules. This is a spelling, not a translation.
 */
object Latin {
    /** [s] in plain letters (codes 32–126 only). */
    fun of(s: String): String {
        val out = StringBuilder()
        val word = StringBuilder()
        fun flush() { if (word.isNotEmpty()) { out.append(hebrew(word.toString())); word.setLength(0) } }
        val t = s.replace(MARKS, "")
        for ((i, ch) in t.withIndex()) {
            val letter = ch in 'א'..'ת'
            val inside = ch in GERESH && word.isNotEmpty() && (i + 1 < t.length && t[i + 1] in 'א'..'ת' || ch in "'’׳`" && t[i - 1] in "גזצץת")
            if (letter || inside) word.append(if (inside) '\'' else ch) else { flush(); out.append(ch) }
        }
        flush()
        return fold(out.toString())
    }

    /** Accents off, curly quotes and dashes made simple, anything else that isn't plain left out. */
    fun fold(s: String): String {
        val b = StringBuilder()
        for (c in Normalizer.normalize(s, Normalizer.Form.NFKD)) when {
            c.code in 32..126 -> b.append(c)
            c in SIMPLE -> b.append(SIMPLE.getValue(c))
            c == '\t' || c == '\n' || c == '\u00A0' -> b.append(' ')
        }
        return b.toString().replace(Regex(" {2,}"), " ").replace(Regex("\\( *\\)|\\[ *]"), "").trim()
    }

    /** Vowel signs, reading-direction marks. */
    private val MARKS = Regex("[\\u0591-\\u05BD\\u05BF-\\u05C7\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private const val GERESH = "'’׳`\"״”“"
    private val SIMPLE = mapOf(
        '’' to "'", '‘' to "'", '‚' to "'", '“' to "\"", '”' to "\"", '„' to "\"", '–' to "-", '—' to "-", '‐' to "-", '−' to "-", '־' to "-", '…' to "...", '•' to "-", '·' to "-",
        'ß' to "ss", 'æ' to "ae", 'Æ' to "AE", 'œ' to "oe", 'Œ' to "OE", 'ø' to "o", 'Ø' to "O", 'đ' to "d", 'Đ' to "D", 'ł' to "l", 'Ł' to "L", 'ı' to "i", 'þ' to "th", 'ð' to "d", '׳' to "'", '״' to "\"", '×' to "x",
    )

    /** One Hebrew word. */
    fun hebrew(word: String): String {
        val plain = word.replace("'", "")
        val r = WORDS[word] ?: WORDS[plain] ?: withPrefix(plain) ?: byRules(word)
        return r.replaceFirstChar { it.uppercase() }
    }

    /** "והלילה" → "ve" + "ha" + "laila", when what is left is a known word. */
    private fun withPrefix(w: String): String? {
        var head = ""; var rest = w
        repeat(2) {
            val p = PREFIX[rest.firstOrNull() ?: return null] ?: return null
            head += p; rest = rest.drop(1)
            if (rest.length < 2) return null
            WORDS[rest]?.let { return head + it }
        }
        return null
    }
    private val PREFIX = mapOf('ה' to "ha", 'ו' to "ve", 'ב' to "ba", 'ל' to "la", 'מ' to "me", 'ש' to "she", 'כ' to "ke")

    private fun byRules(w: String): String {
        // Consonants and vowels in order; true = vowel.
        val t = ArrayList<Pair<String, Boolean>>()
        var i = 0
        while (i < w.length) {
            val c = w[i]; val first = i == 0; val next = w.getOrNull(i + 1); val last = next == null || (next == '\'' && i + 2 >= w.length)
            val before = t.lastOrNull()
            if (next == '\'') {
                val g = when (c) { 'ג' -> "j"; 'ז' -> "zh"; 'צ', 'ץ' -> "ch"; 'ת' -> "th"; else -> null }
                if (g != null) { t += g to false; i += 2; continue }
            }
            when (c) {
                '\'' -> Unit
                'א', 'ע' -> when {
                    // Silent next to a written vowel; otherwise it carries an "a".
                    next == 'ו' && w.getOrNull(i + 2) != 'ו' || next == 'י' && i + 2 < w.length -> Unit
                    before?.second == true -> if (!last && next != 'ו' && next != 'י') t += "a" to true
                    else -> t += "a" to true
                }
                'ו' -> when {
                    next == 'ו' -> { t += "v" to false; i++ }
                    first -> t += "v" to false
                    before?.second == true -> t += (if (last && before.first == "i") "v" else if (before.first == "i") "yo" else "v") to (before.first == "i" && !last)
                    else -> t += "o" to true
                }
                'י' -> when {
                    next == 'י' -> { t += (if (last || i + 2 >= w.length) "ai" else "ay") to true; i++ }
                    first -> if (next == 'ו' || next == 'ה' || next == 'א' || next == 'ע' || (next != null && w.getOrNull(i + 2) != null)) t += "y" to false else t += "i" to true
                    before?.second == true -> t += (if (before.first == "o") "y" else "i") to (before.first != "o")
                    next == 'ו' || next == 'ה' && i + 2 >= w.length || next == 'א' -> t += "y" to false
                    else -> t += "i" to true
                }
                'ה' -> if (last && !first) { if (before?.second != true || before.first == "i") t += "a" to true } else t += "h" to false
                else -> t += when (c) {
                    'ב' -> if (first) "b" else "v"
                    'ג' -> "g"; 'ד' -> "d"; 'ז' -> "z"; 'ח' -> "ch"; 'ט' -> "t"
                    'כ' -> if (first) "k" else "ch"
                    'ך' -> "ch"; 'ל' -> "l"; 'מ', 'ם' -> "m"; 'נ', 'ן' -> "n"; 'ס' -> "s"
                    'פ' -> if (first) "p" else "f"
                    'ף' -> "f"; 'צ', 'ץ' -> "tz"; 'ק' -> "k"; 'ר' -> "r"; 'ש' -> "sh"; 'ת' -> "t"
                    else -> ""
                } to false
            }
            i++
        }
        // Vowels that aren't written, where a run of consonants needs them.
        val out = StringBuilder()
        var k = 0
        while (k < t.size) {
            if (t[k].second) { out.append(t[k].first); k++; continue }
            var e = k; while (e < t.size && !t[e].second) e++
            val run = t.subList(k, e).map { it.first }; val start = k == 0; val end = e == t.size; val n = run.size
            for ((j, s) in run.withIndex()) {
                out.append(s)
                val gap = j < n - 1 && when {
                    start && end -> if (n <= 3) true else j % 2 == 0
                    start -> j == 0 || (j % 2 == 0 && j < n - 2)
                    end -> j == n - 2
                    else -> n > 2 && j == 1
                }
                if (gap) out.append(if (end && !start && n == 2) "e" else "a")
            }
            k = e
        }
        return out.toString()
    }

    private val WORDS: Map<String, String> = """
אהבה ahava|אהבת ahavat|אהבתי ahavti|אהובה ahuva|אהוב ahuv|אהובתי ahuvati|אוהב ohev|אוהבת ohevet|אוהבים ohavim|אותך otach|אותי oti|אותו oto|אותה ota|אותנו otanu|אני ani|אתה ata|את at|אתם atem|אנחנו anachnu|הוא hu|היא hi|הם hem|הן hen
אם im|אמא ima|אבא aba|אמצע emtza|אח ach|אחי achi|אחות achot|אחותי achoti|אחד echad|אחת achat|אחרי acharei|אחר acher|אחרת acheret|אחרון acharon|אחרונה achrona|איך eich|איפה eifo|אין ein|איש ish|אישה isha|אשה isha|אל el|אלי eli|אלוהים elohim|אלהים elohim|אלה ele|אלף elef|אמת emet|אמר amar|אמרתי amarti|אור or|אורות orot|אולי ulai|אוויר avir|אויר avir|אז az|אף af|אפשר efshar|אפילו afilu|אפור afor|ארץ eretz|ארבע arba|אש esh|אשר asher|אתמול etmol|אדם adam|אדום adom|אדמה adama|אביב aviv
בא ba|באה baa|באתי bati|בואי boi|בוא bo|בואו bou|בוקר boker|בית bait|ביתי beiti|בלי bli|בלוז blues|בלב balev|בלבד bilvad|בן ben|בנים banim|בת bat|בנות banot|בעולם baolam|בערב baerev|בגלל biglal|בדיוק bediyuk|בחור bachur|בחורה bachura|ביחד beyachad|בין bein|בכל bechol|במקום bimkom|בסוף basof|בשביל bishvil|ברוך baruch|ברחוב barechov|בלילה balaila|ביום bayom|בחוץ bachutz|בובה buba|בכה bacha|בוכה boche|בגדים bgadim|בקיץ bakaitz|בחורף bachoref
גבר gever|גברים gvarim|גדול gadol|גדולה gdola|גם gam|גן gan|גשם geshem|גל gal|גלים galim|גלגלים galgalim|גיטרה gitara|גלגלצ galgalatz|גלצ galatz|גימל gimel
דבר davar|דברים dvarim|דוד david|דרך derech|דרכים drachim|דמעות dmaot|דמעה dima|דם dam|דור dor|די dai|דקה daka|דלת delet|דודי dudi
הבית habait|היה haya|היום hayom|היתה hayta|הייתה hayta|הייתי hayiti|היינו hayinu|הלב halev|הלילה halaila|הולך holech|הולכת holechet|הולכים holchim|הכל hakol|הכול hakol|הזמן hazman|הזאת hazot|הזה haze|הנה hine|הרבה harbe|הים hayam|השמש hashemesh|השיר hashir|העיר hair|העולם haolam|הר har|הרים harim|הארץ haaretz|הופעה hofaa
ואני veani|ואת veat|ואז veaz|ולא velo|וגם vegam|זה ze|זאת zot|זו zo|זהב zahav|זמן zman|זמנים zmanim|זוכר zocher|זוכרת zocheret|זכרונות zichronot|זיכרון zikaron
חבר chaver|חברה chavera|חברים chaverim|חברות chaverut|חדש chadash|חדשה chadasha|חול chol|חולם cholem|חולמת cholemet|חוזר chozer|חוזרת chozeret|חוף chof|חופש chofesh|חורף choref|חושב choshev|חיים chaim|חיי chayai|חי chai|חיכיתי chikiti|חייל chayal|חיילים chayalim|חלום chalom|חלומות chalomot|חלון chalon|חם cham|חמש chamesh|חן chen|חסר chaser|חצי chatzi|חשבתי chashavti|חושך choshech|חתונה chatuna|חג chag|חנוכה chanuka|חדשות chadashot
טוב tov|טובה tova|טובים tovim|טיפה tipa|טיול tiyul|טלפון telefon
יד yad|ידיים yadayim|ידעתי yadati|יודע yodea|יודעת yodaat|יום yom|ימים yamim|יחד yachad|ילד yeled|ילדה yalda|ילדים yeladim|ילדות yaldut|ים yam|יפה yafa|יפים yafim|יפו yafo|יש yesh|ישן yashan|ישראל israel|ישראלי israeli|ישראלית israelit|ירושלים yerushalayim|ירח yareach|ירוק yarok|יותר yoter|יוצא yotze|יאללה yalla|ימינה yamina
כאן kan|כאב keev|כבר kvar|כדי kedei|כוכב kochav|כוכבים kochavim|כולם kulam|כוח koach|כחול kachol|כי ki|כל kol|כלום klum|כלה kala|כמה kama|כמו kmo|כמוך kamocha|כן ken|כסף kesef|כשאת kesheat|כשאני kesheani|כתבתי katavti|כינרת kineret|כנרת kineret
לא lo|לאן lean|לב lev|לבד levad|לבן lavan|לבי libi|ליבי libi|להיות lihyot|ללכת lalechet|לחזור lachzor|לחיות lichyot|לי li|לך lach|לו lo|לה la|לנו lanu|לכם lachem|להם lahem|לילה laila|לילות leilot|למה lama|לעולם leolam|לפני lifnei|לפעמים lifamim|לראות lirot|לשיר lashir|לרקוד lirkod|לאהוב leehov|לבוא lavo|ללא lelo|לשמוע lishmoa|לדעת ladaat|לישון lishon
מה ma|מי mi|מאוד meod|מאה mea|מאז meaz|מבט mabat|מדבר midbar|מדברת medaberet|מדי midai|מול mul|מוזיקה muzika|מוסיקה musika|מזל mazal|מחר machar|מחכה mechake|מים mayim|מיליון milion|מילה mila|מילים milim|מלאך malach|מלאכים malachim|מלך melech|מלכה malka|ממך mimech|ממני mimeni|מן min|מסיבה mesiba|מקום makom|מעל meal|מצב matzav|מצחיק matzchik|מרגיש margish|מרגישה margisha|משהו mashehu|מישהו mishehu|משפחה mishpacha|מתוק matok|מתוקה metuka|מתי matai|מתנה matana|מכתב michtav|מהלב mehalev|מבזק mivzak|מצעד mitzad
נגמר nigmar|נוף nof|נפש nefesh|נשמה neshama|נשים nashim|נשיקה neshika|נר ner|נרות nerot|נהר nahar|נערה naara|נער naar|נכון nachon|נסיך nasich|נסיכה nesicha|נמל namal|נעמי naomi
סוף sof|סיפור sipur|סליחה slicha|סתם stam|סתיו stav|סביבון sevivon|ספר sefer|סוד sod|סודות sodot|סבא saba|סבתא savta
עד ad|עוד od|עולם olam|עומד omed|עושה ose|עולה ole|עיניים einayim|עינים einayim|עיר ir|על al|עלי alai|עליך alayich|עם im|עמוק amok|עכשיו achshav|ערב erev|עץ etz|עצוב atzuv|עצובה atzuva|עבר avar|עברית ivrit|עברי ivri|עובר over|עשר eser|עשה asa|עצמי atzmi|עדיין adayin|עת et|ענן anan|עננים ananim
פה po|פחד pachad|פעם paam|פעמים peamim|פרח perach|פרחים prachim|פנים panim|פשוט pashut|פתאום pitom|פתח petach|פסח pesach|פורים purim
צבע tzeva|צבעים tzvaim|צהריים tzohorayim|צריך tzarich|צריכה tzricha|צפון tzafon|צל tzel|צועני tzoani
קול kol|קולות kolot|קח kach|קטן katan|קטנה ktana|קיץ kaitz|קר kar|קרוב karov|קרה kara|קשה kashe|קשר kesher|קצת ktzat|קפה kafe|קום kum
ראש rosh|ראיתי raiti|רבים rabim|רגע rega|רדיו radio|רוח ruach|רוצה rotze|רוצים rotzim|רוקד roked|רוקדת rokedet|רחוב rechov|רחוק rachok|רחוקה rechoka|ריקוד rikud|רק rak|רע ra|רוק rok|רשת reshet|ריח reach|רכבת rakevet
שאלות sheelot|שבת shabat|שוב shuv|שדה sade|שדות sadot|שחור shachor|שיר shir|שירה shira|שירים shirim|שיגעון shigaon|של shel|שלום shalom|שלי sheli|שלך shelach|שלו shelo|שלה shela|שלנו shelanu|שם sham|שמחה simcha|שמח sameach|שמיים shamayim|שמים shamayim|שמש shemesh|שמעתי shamati|שנה shana|שנים shanim|שני shnei|שתי shtei|שניים shnayim|שעה shaa|שעות shaot|שקט sheket|שקר sheker|שר shar|שרה sara|שלג sheleg|שלוש shalosh|שש shesh|שבע sheva|שמונה shmone|שלכת shalechet|שושנה shoshana|שושנים shoshanim|שומע shomea|שומר shomer|שומרת shomeret|שותה shote|שינוי shinui|שמחים smechim
תגיד tagid|תגידי tagidi|תודה toda|תוכנית tochnit|תל tel|תמיד tamid|תן ten|תני tni|תפילה tfila|תקווה tikva|תקוה tikva|תשע tesha|תראי tiri|תראה tire|תחזור tachzor|תחזרי tachzeri|תבואי tavoi|תרבות tarbut|תשובה tshuva|תות tut
אביה aviya|אביתר evyatar|אבי avi|אברהם avraham|אהוד ehud|אהרון aharon|אהרן aharon|אודי udi|אורי uri|אורית orit|אופירה ofira|אופיר ofir|אושר osher|אייל eyal|איל eyal|אילן ilan|אילנית ilanit|איתי itay|אלון alon|אליעד eliad|אליאור elior|אלדד eldad|אמיר amir|אריאל ariel|אריק arik|ארז erez|אסתר ester|אסף assaf|אפרת efrat|אתי eti|אביגיל avigail|אביבית avivit|אחינועם achinoam|איציק itzik|ארקדי arkadi|אלקיים elkayam
ברי beri|בועז boaz|בנימין binyamin|בר bar|ברק barak|בנאי banai|גידי gidi|גיא guy|גלי gali|גלעד gilad|גבריאל gavriel|גורי guri|דנה dana|דן dan|דני dani|דודו dudu|דורון doron|דקלון daklon|דליה dalia|דורית dorit|דניאל daniel|הדר hadar|הראל harel|הילה hila|הדג hadag|נחש nachash|זוהר zohar|זהבה zehava|חווה chava|חוה chava|חיים chaim|חנן chanan|טל tal|טונה tuna
יהודה yehuda|יהודית yehudit|יהורם yehoram|יובל yuval|יונתן yonatan|יוני yoni|יוסי yossi|יוסף yosef|יעל yael|יעקב yaakov|ירדנה yardena|יצחק yitzhak|ישי ishay|יזהר izhar|יהונתן yehonatan|יגאל yigal|יאיר yair|ירון yaron|כהן cohen|כספי caspi|כוורת kaveret|לוי levi|לאה lea|ליאור lior|לירון liron|לימור limor|מאור maor|מאיר meir|מוש mosh|משה moshe|מיכל michal|מיכאל michael|מירי miri|מתי mati|מזרחי mizrahi|מרגלית margalit|מרינה marina|מרגול margol|נועם noam|נועה noa|נתן natan|נורית nurit|ננסי nancy|נסרין nasrin|ניסים nisim|נינט ninet|נרקיס narkis
סיון sivan|סטטיק static|עברי ivri|עדן eden|עדי adi|עומר omer|עוזי uzi|עידן idan|עידו ido|עילי ilay|עמיר amir|עמית amit|עפרה ofra|עופרה ofra|ענבל inbal|עומרי omri|עמוס amos|פאר peer|פול pol|צביקה tzvika|צרפתי tzarfati|צליל tzlil|קובי kobi|קורין korin|קרן keren|רביד ravid|רבקה rivka|רוני roni|רונה rona|רונית ronit|רחל rachel|ריטה rita|רן ran|רמי rami|רמה rama|רביב raviv|רועי roi|שגיא sagi|שי shai|שימי shimi|שולי shuli|שלמה shlomo|שלום shalom|שלומי shlomi|שמעון shimon|שמוליק shmulik|שמרית shimrit|שרית sarit|שירי shiri|שיר shir|שחר shachar|ששון sasson|תומר tomer|תמר tamar|תמיר tamir|תמוז tamuz|איינשטיין einstein|חנוך chanoch|גולן golan|פרץ peretz|אוהד ohad|מוסקוביץ moskowitz|בוזגלו buzaglo|ביטון biton|אוחיון ohayon|אזולאי azulay|אברג'יל abergil|חזה haza|חזן chazan|דמארי damari|ארגוב argov|וילנסקי wilensky|מנור manor|אלתרמן alterman|שמר shemer|נעמי naomi|רוטבליט rotblit|קלינשטיין kleinstein|פיק pick|צביקה tzvika|להקת lehakat|להקה lehaka|תזמורת tizmoret|מקהלת makhelat|פרויקט project|האחים haachim|צמד tzemed
""".trim().lineSequence().flatMap { it.split('|') }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
}
