package com.israeliradio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.israeliradio.app.analysis.ChordFinder
import com.israeliradio.app.analysis.InstrumentGroup
import com.israeliradio.app.analysis.MusicGlossary
import com.israeliradio.app.analysis.MusicKey
import com.israeliradio.app.analysis.MusicSummary
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.analysis.ProfileAccumulator
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.ui.theme.Spacing

/** What a tap in Music insights opens: one label or one instrument family. */
sealed interface MusicTopic {
    data class Style(val label: String) : MusicTopic
    data object Mediterranean : MusicTopic
    data class Mood(val key: String) : MusicTopic
    data object Vocals : MusicTopic
    data class Sound(val electronic: Boolean) : MusicTopic
    data object Tempo : MusicTopic
    data object Key : MusicTopic
    data object Chords : MusicTopic
    data class Instrument(val group: InstrumentGroup) : MusicTopic
}

private const val ME_EN = "Mediterranean / Middle Eastern"
private const val ME_HE = "ים תיכוני / מזרחי"

/** The card's chips and what each opens. The first style carries the song database's genre when it differs. */
fun topicChips(s: MusicSummary, song: SongInfo?, he: Boolean): List<Pair<String, MusicTopic>> {
    val out = ArrayList<Pair<String, MusicTopic>>()
    val db = MusicGlossary.differentGenre(song?.genre, s)
    var dbShown = false
    for (name in MusicText.styles(s, he)) {
        val topic: MusicTopic = if (name == ME_EN || name == ME_HE) MusicTopic.Mediterranean
            else MusicTopic.Style(s.styles.firstOrNull { MusicText.styleName(it.label) == name }?.label ?: name)
        val text = if (db != null && !dbShown) { dbShown = true; "$name ($db · ${MusicGlossary.genreSource(song?.genreFrom, he)})" } else name
        out += text to topic
    }
    MusicGlossary.moodKey(s)?.let { out += MusicText.moodWord(it, he) to MusicTopic.Mood(it) }
    MusicText.vocals(s, he)?.let { out += it to MusicTopic.Vocals }
    MusicText.sound(s, he)?.let { out += it to MusicTopic.Sound((s.electronic ?: 0f) > (s.acoustic ?: 0f)) }
    MusicText.tempo(s, he)?.let { out += it to MusicTopic.Tempo }
    MusicText.key(s, he)?.let { out += it to MusicTopic.Key }
    chordLine(s, he, max = 4)?.let { out += "♪ $it" to MusicTopic.Chords }
    return out
}

/** "Am → F → C → G" (the repeated loop) or the main chords; null when too few were found. */
fun chordLine(s: MusicSummary, he: Boolean, max: Int = 6): String? {
    val flats = s.key?.let { k -> !k.minor && k.tonic in setOf(1, 3, 5, 8, 10) || k.minor && k.tonic in setOf(0, 2, 5, 7, 10) } ?: false
    if (s.progression.size >= 3) return s.progression.joinToString(" → ") { ChordFinder.name(it, flats) }
    if (s.chords.size < 2) return null
    return s.chords.take(max).joinToString(" · ") { ChordFinder.name(it, flats) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicTopicSheet(vm: PlayerViewModel, topic: MusicTopic, s: MusicSummary, song: SongInfo?, he: Boolean, onClose: () -> Unit) {
    val facts by produceState<com.israeliradio.app.songinfo.MusicFacts?>(null, song?.key, topic) {
        value = if (song != null && (topic is MusicTopic.Tempo || topic is MusicTopic.Instrument || topic is MusicTopic.Style)) vm.musicFacts(song) else null
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl)) {
            when (topic) {
                is MusicTopic.Style -> StylePage(vm, topic.label, s, song, he)
                MusicTopic.Mediterranean -> MediterraneanPage(s, he)
                is MusicTopic.Mood -> MoodPage(topic.key, s, he)
                MusicTopic.Vocals -> VocalsPage(s, he)
                is MusicTopic.Sound -> SoundPage(topic.electronic, s, he)
                MusicTopic.Tempo -> TempoPage(s, facts?.bpm, he)
                MusicTopic.Key -> KeyPage(s, he)
                MusicTopic.Chords -> ChordsPage(s, he)
                is MusicTopic.Instrument -> InstrumentPage(topic.group, s, facts, he)
            }
            Spacer(Modifier.height(Spacing.xl))
            Small(if (he) "הערכות מהצליל, על הטלפון עצמו. הן יכולות לטעות." else "Estimates from the sound, made on the phone itself. They can be wrong.")
        }
    }
}

// ------------------------------------------------------------------ pieces

@Composable private fun Title(text: String, sub: String? = null) {
    Text(text, style = MaterialTheme.typography.titleLarge)
    if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun Para(text: String) {
    Spacer(Modifier.height(Spacing.s))
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun Small(text: String) {
    Spacer(Modifier.height(Spacing.s))
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun pct(v: Float) = "${(v * 100).toInt()}%"

/** Plain clues that back up the mood and sound labels. */
private fun clues(s: MusicSummary, he: Boolean): List<String> = buildList {
    s.key?.takeIf { it.confidence >= 0.45f }?.let { k ->
        add(if (k.minor) (if (he) "בסולם מינורי (${k.name(true)}) – נוטה להישמע כהה יותר" else "In a minor key (${k.name()}), which tends to sound darker")
        else (if (he) "בסולם מז׳ורי (${k.name(true)}) – נוטה להישמע בהיר יותר" else "In a major key (${k.name()}), which tends to sound brighter"))
    }
    s.bpm?.takeIf { (s.bpmConfidence ?: 0f) >= 0.15f }?.let { b ->
        add((if (he) "קצב: " else "Tempo: ") + "${b.toInt()} BPM – " + MusicGlossary.tempoClass(b, he))
    }
    s.bright?.let { b -> if (b > 0.65f) add(if (he) "צליל בהיר וחד" else "A bright, crisp sound") else if (b < 0.35f) add(if (he) "צליל כהה ורך" else "A dark, soft sound") }
    s.punch?.let { p -> if (p > 0.6f) add(if (he) "ביט חזק ובולט" else "A strong, punchy beat") else if (p < 0.25f) add(if (he) "מעט ביט – צליל רך וזורם" else "Little beat: a soft, flowing sound") }
    s.danceable?.let { d -> if (d > 0.7f) add(if (he) "קל לרקוד לצליליו" else "Easy to dance to") }
}

// ------------------------------------------------------------------ pages

@Composable
private fun StylePage(vm: PlayerViewModel, label: String, s: MusicSummary, song: SongInfo?, he: Boolean) {
    val name = MusicText.styleName(label)
    val genre = MusicText.genreOf(label)
    Title(name, (if (he) "חלק מ: " else "Part of: ") + MusicText.genreName(genre, he))
    val def by produceState<com.israeliradio.app.songinfo.Definition?>(null, name) { value = runCatching { vm.styleDefinition(name) }.getOrNull() }
    Section(if (he) "מה זה" else "What it is")
    val d = def
    if (d == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(if (he) "מחפש בוויקיפדיה…" else "Looking it up on Wikipedia…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Text(d.text, style = MaterialTheme.typography.bodyMedium)
        val ctx = LocalContext.current
        Text(
            (if (he) "מתוך ויקיפדיה" else "From Wikipedia") + " ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp).clip(MaterialTheme.shapes.small).clickable { openUrl(ctx, d.url) }.padding(vertical = 4.dp),
        )
    }
    Section(if (he) "למה הוצג" else "Why it was shown")
    val styles = s.styles.filterNot { it.label.startsWith("Non-Music") }.take(5)
    val rank = styles.indexOfFirst { it.label == label }
    val mine = styles.getOrNull(rank)
    if (mine != null) {
        Para(
            if (he) "מודל המוזיקה דירג את הסגנון הזה במקום ${rank + 1} מתוך 400 סגנונות (${pct(mine.score)} ביטחון), לפי ${s.seconds} שניות מהשיר."
            else "The music model ranked this style #${rank + 1} of 400 styles (${pct(mine.score)} confidence), from ${s.seconds} seconds of the song.",
        )
        Spacer(Modifier.height(Spacing.s))
        val top = styles.first().score.coerceAtLeast(0.01f)
        styles.forEach { st -> Bar(MusicText.styleName(st.label) + if (st.label == label) "  ◀" else "", MusicText.genreName(MusicText.genreOf(st.label), he), (st.score / top).coerceIn(0f, 1f)) }
    }
    song?.genre?.let { g ->
        val differs = MusicGlossary.differentGenre(g, s) != null
        Para(
            (if (he) "במאגר השירים (${MusicGlossary.genreSource(song.genreFrom, he)}): " else "Song database (${MusicGlossary.genreSource(song.genreFrom, he)}): ") + g +
                if (differs) (if (he) " – שונה מההערכה מהצליל." else " – differs from the estimate from the sound.") else (if (he) " – מתאים." else " – agrees."),
        )
    }
    Small(if (he) "המודל לומד סגנונות מתוך מיליוני שירים ב-Discogs; הוא לא \"מסביר\" למה בחר, ולכן מוצגים כאן הביטחון והחלופות." else "The model learned styles from millions of Discogs releases. It can't explain its choice, so its confidence and the runners-up are shown instead.")
}

@Composable
private fun MediterraneanPage(s: MusicSummary, he: Boolean) {
    Title(if (he) ME_HE else ME_EN)
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.mediterraneanAbout(he), style = MaterialTheme.typography.bodyMedium)
    Section(if (he) "למה הוצג" else "Why it was shown")
    s.middleEastern?.let { Bar(if (he) "\"מוזיקה מזרח-תיכונית\" במודל הצלילים" else "\"Middle Eastern music\" in the sound model", null, (it / 0.6f).coerceIn(0f, 1f)) }
    s.styles.filter { MusicText.styleName(it.label) in setOf("Laïkó", "Raï", "Éntekhno") }.forEach {
        Bar(MusicText.styleName(it.label), if (he) "סגנון במודל המוזיקה" else "style in the music model", (it.score / 0.5f).coerceIn(0f, 1f))
    }
}

@Composable
private fun MoodPage(key: String, s: MusicSummary, he: Boolean) {
    Title(MusicText.moodWord(key, he))
    Section(if (he) "מה זה אומר" else "What it means")
    Text(MusicGlossary.moodAbout(key, he), style = MaterialTheme.typography.bodyMedium)
    Section(if (he) "למה הוצג" else "Why it was shown")
    val v = s.valence; val e = s.energy
    if (v != null && e != null) {
        Text(if (he) "המילה נבחרת לפי שני צירים: שמח–עצוב, ורגוע–סוער." else "The word comes from two scales: happy–sad and calm–intense.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Spacing.s))
        MoodMap(v, e)
    }
    Spacer(Modifier.height(Spacing.s))
    s.happy?.let { Bar(if (he) "שמח" else "Happy", null, it) }
    s.sad?.let { Bar(if (he) "עצוב" else "Sad", null, it) }
    s.relaxed?.let { Bar(if (he) "רגוע" else "Relaxed", null, it) }
    s.aggressive?.let { Bar(if (he) "סוער / אגרסיבי" else "Aggressive", null, it) }
    s.party?.let { Bar(if (he) "מסיבה" else "Party", null, it) }
    val cl = clues(s, he)
    if (cl.isNotEmpty()) {
        Section(if (he) "רמזים מהצליל" else "Clues in the sound")
        cl.forEach { Bullet(it) }
    }
    val themes = MusicText.themes(s, he, 4)
    if (themes.isNotEmpty()) {
        Spacer(Modifier.height(Spacing.s))
        Text((if (he) "נושאים שזוהו: " else "Themes heard: ") + themes.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun VocalsPage(s: MusicSummary, he: Boolean) {
    Title(MusicText.vocals(s, he) ?: (if (he) "שירה" else "Vocals"))
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.vocalsAbout(he), style = MaterialTheme.typography.bodyMedium)
    Section(if (he) "למה הוצג" else "Why it was shown")
    s.voice?.let { TwoSided(if (he) "אינסטרומנטלי" else "Instrumental", if (he) "שירה" else "Vocals", it) }
    s.female?.takeIf { (s.voice ?: 0f) > 0.4f }?.let { TwoSided(if (he) "קול גברי" else "Male voice", if (he) "קול נשי" else "Female voice", it) }
    s.kinds[InstrumentGroup.VOCALS.name]?.filter { MusicGlossary.isTechnique(it.label) || it.label in setOf("Choir", "Synthetic singing", "Child singing") }?.takeIf { it.isNotEmpty() }?.let { list ->
        Spacer(Modifier.height(Spacing.s))
        Text((if (he) "נשמע גם: " else "Also heard: ") + list.joinToString(", ") { MusicGlossary.kind(it.label, he) }, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SoundPage(electronic: Boolean, s: MusicSummary, he: Boolean) {
    Title(MusicText.sound(s, he) ?: if (electronic) "Electronic" else "Acoustic")
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.soundAbout(electronic, he), style = MaterialTheme.typography.bodyMedium)
    Section(if (he) "למה הוצג" else "Why it was shown")
    s.acoustic?.let { Bar(if (he) "אקוסטי" else "Acoustic", null, it) }
    s.electronic?.let { Bar(if (he) "אלקטרוני" else "Electronic", null, it) }
    val supporting = s.instruments.filter {
        val g = ProfileAccumulator.groupOf(it.label)
        if (electronic) g == InstrumentGroup.SYNTH || it.label == "drummachine" else g in setOf(InstrumentGroup.GUITAR, InstrumentGroup.KEYS, InstrumentGroup.STRINGS, InstrumentGroup.FOLK) && it.label != "synthesizer"
    }.take(4)
    if (supporting.isNotEmpty()) {
        Spacer(Modifier.height(Spacing.s))
        Text((if (he) "כלים שנשמעו ותומכים בזה: " else "Instruments heard that back it up: ") + supporting.joinToString(", ") { MusicText.instrument(it.label, he) }, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TempoPage(s: MusicSummary, deezerBpm: Float?, he: Boolean) {
    val bpm = s.bpm
    Title(bpm?.let { "${it.toInt()} BPM" } ?: (if (he) "קצב" else "Tempo"), bpm?.let { MusicGlossary.tempoClass(it, he) })
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.tempoAbout(he), style = MaterialTheme.typography.bodyMedium)
    Section(if (he) "איך נמדד" else "How it was measured")
    Text(if (he) "האפליקציה מאתרת את רגעי ההתחלה של הצלילים (בעיקר תופים) ומחפשת את המרווח שחוזר הכי הרבה." else "The app finds where sounds start (mostly drum hits) and looks for the spacing that repeats most.", style = MaterialTheme.typography.bodyMedium)
    s.bpmConfidence?.let { Bar(if (he) "יציבות המדידה" else "How steady the measurement was", pct(it), it) }
    if (bpm != null) {
        val alt = listOf(bpm / 2, bpm * 2).filter { it in 50f..220f }
        if (alt.isNotEmpty()) Para(
            (if (he) "אפשר לספור את אותו קצב גם כ-" else "The same beat could also be counted as ") + alt.joinToString(if (he) " או " else " or ") { "${it.toInt()}" } +
                (if (he) " – תלוי אם סופרים כל פעמה או כל שנייה." else " BPM, depending on whether you count every beat or every other one."),
        )
    }
    deezerBpm?.let { d ->
        val same = bpm != null && listOf(1f, 0.5f, 2f).any { k -> kotlin.math.abs(d * k - bpm) / bpm < 0.04f }
        Para("Deezer: ${d.toInt()} BPM" + if (same) (if (he) " – מתאים." else " – agrees.") else (if (he) " – שונה מהמדידה." else " – differs from the measurement."))
    }
}

@Composable
private fun KeyPage(s: MusicSummary, he: Boolean) {
    val k = s.key
    Title(k?.pairName(he) ?: (if (he) "סולם" else "Key"))
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.keyAbout(k?.minor == true, he), style = MaterialTheme.typography.bodyMedium)
    Para(MusicGlossary.relativeAbout(he))
    if (k != null) {
        Section(if (he) "למה הוצג" else "Why it was shown")
        Text(if (he) "השוואה בין הצלילים שנשמעו הכי הרבה לבין התבנית של כל 24 הסולמות; זה שהתאים הכי טוב נבחר." else "The notes heard most were compared with the pattern of all 24 keys; the best match was picked.", style = MaterialTheme.typography.bodyMedium)
        Bar(if (he) "בהירות ההתאמה" else "How clear the match was", pct(k.confidence), k.confidence)
        val scale = if (k.minor) listOf(0, 2, 3, 5, 7, 8, 10) else listOf(0, 2, 4, 5, 7, 9, 11)
        val names = if (k.minor) MusicKey.MINOR_NAMES else MusicKey.MAJOR_NAMES
        Para((if (he) "צלילי הסולם: " else "Notes of the key: ") + scale.joinToString(" ") { names[(k.tonic + it) % 12] })
    }
    if (s.chroma.size == 12) {
        Spacer(Modifier.height(Spacing.s))
        Text(if (he) "כמה נשמע כל צליל בשיר" else "How much each note sounded in the song", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NotesBars(s.chroma, k?.tonic?.takeIf { k.confidence >= 0.35f })
    }
    chordLine(s, he)?.let {
        Section(if (he) "אקורדים (משוער)" else "Chords (approximate)")
        Text(it, style = MaterialTheme.typography.titleMedium)
        Small(MusicGlossary.chordsApproximate(he))
    }
}

@Composable
private fun ChordsPage(s: MusicSummary, he: Boolean) {
    val flats = s.key?.let { k -> !k.minor && k.tonic in setOf(1, 3, 5, 8, 10) || k.minor && k.tonic in setOf(0, 2, 5, 7, 10) } ?: false
    Title(if (he) "אקורדים" else "Chords", if (he) "משוער" else "Approximate")
    Section(if (he) "מה זה" else "What it is")
    Text(MusicGlossary.chordsAbout(he), style = MaterialTheme.typography.bodyMedium)
    if (s.progression.size >= 3) {
        Section(if (he) "המהלך שחוזר הכי הרבה" else "The loop heard most")
        Text(s.progression.joinToString(" → ") { ChordFinder.name(it, flats) }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
    }
    if (s.chords.isNotEmpty()) {
        Section(if (he) "האקורדים העיקריים" else "Main chords")
        val top = s.chordShares.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
        s.chords.forEachIndexed { i, c ->
            val share = s.chordShares.getOrElse(i) { 0f }
            Bar(ChordFinder.name(c, flats), (if (he) "${pct(share)} מהזמן" else "${pct(share)} of the time"), (share / top).coerceIn(0f, 1f))
        }
        s.key?.takeIf { it.confidence >= 0.35f }?.let { k ->
            val scale = (if (k.minor) listOf(0, 2, 3, 5, 7, 8, 10) else listOf(0, 2, 4, 5, 7, 9, 11)).map { (k.tonic + it) % 12 }.toSet()
            val outside = s.chords.filter { c -> val r = c % 12; val third = (r + if (c >= 12) 3 else 4) % 12; r !in scale || third !in scale }
            if (outside.isNotEmpty()) Para(
                (if (he) "אקורדים מחוץ לסולם (${k.name(true)}): " else "Chords outside the key (${k.name()}): ") + outside.joinToString(", ") { ChordFinder.name(it, flats) } +
                    (if (he) " – צבע מיוחד, או טעות בזיהוי." else ": a special colour, or a mistake in the detection."),
            )
        }
    }
    Spacer(Modifier.height(Spacing.m))
    Small(MusicGlossary.chordsApproximate(he))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstrumentPage(g: InstrumentGroup, s: MusicSummary, facts: com.israeliradio.app.songinfo.MusicFacts?, he: Boolean) {
    Title(MusicText.group(g, he))
    val share = s.share[g.name]
    Section(if (he) "כמה מהשיר" else "How much of the song")
    if (share != null) {
        Text(
            (if (he) "מנגן בבירור בכ-${pct(share)} מהמוזיקה ששמעה האפליקציה." else "Clearly playing in about ${pct(share)} of the music the app heard."),
            style = MaterialTheme.typography.bodyMedium,
        )
        MusicGlossary.roleNote(share, he)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } else Text(if (he) "עוד אין מספיק מידע על החלק של הכלי בשיר." else "Not enough heard yet to say how much of the song it plays in.", style = MaterialTheme.typography.bodyMedium)
    s.timeline[g.name]?.takeIf { it.length >= 3 }?.let { tl -> Timeline(tl, s.timelineStep, he) }

    // What kind (the music model's instrument tags and the sound model's finer classes), and how it's played.
    val tags = s.instruments.filter { ProfileAccumulator.groupOf(it.label) == g }.map { MusicText.instrument(it.label, he) to it.score / 0.5f }
    val kinds = s.kinds[g.name].orEmpty()
    val plain = kinds.filterNot { MusicGlossary.isTechnique(it.label) }
    val topKind = plain.maxOfOrNull { it.score }?.coerceAtLeast(1e-4f) ?: 1f
    val rows = (tags + plain.map { MusicGlossary.kind(it.label, he) to it.score / topKind * 0.9f })
        .groupBy { it.first.lowercase() }.map { (_, v) -> v.maxBy { it.second } }.sortedByDescending { it.second }.take(5)
    if (rows.isNotEmpty()) {
        Section(if (he) "איזה סוג" else "What kind")
        rows.forEach { (name, v) -> Bar(name, null, v.coerceIn(0.05f, 1f)) }
    }
    val tech = kinds.filter { MusicGlossary.isTechnique(it.label) }
    if (tech.isNotEmpty()) {
        Section(if (he) "איך מנגנים" else "How it's played")
        tech.forEach { t ->
            Text(MusicGlossary.kind(t.label, he), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            MusicGlossary.techniqueAbout(t.label, he)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(4.dp))
        }
    }
    val players = facts?.players.orEmpty().filter { playerGroup(it.instrument) == g }
    if (players.isNotEmpty()) {
        Section(if (he) "מי ניגן (MusicBrainz)" else "Who played it (MusicBrainz)")
        players.take(6).forEach { p -> Text("${p.name} — ${p.instrument}", style = MaterialTheme.typography.bodyMedium) }
    }
    Section(if (he) "על הכלי" else "About")
    Text(MusicGlossary.groupAbout(g, he), style = MaterialTheme.typography.bodyMedium)
    Small(
        if (he) "הכול מוערך מהצליל של השיר כולו. האפליקציה לא יכולה להפריד כלי אחד מהשאר, ולכן לא יודעת אילו צלילים או אקורדים ניגן הכלי הזה" +
            (if (s.chords.isNotEmpty()) " (האקורדים המשוערים של השיר כולו מופיעים תחת \"סולם\")." else ".")
        else "All estimated from the sound of the whole song. The app can't separate one instrument from the rest, so it can't tell which notes or chords this instrument played" +
            (if (s.chords.isNotEmpty()) " (the whole song's approximate chords are under Key)." else "."),
    )
}

/** Where the family plays: one bar per few seconds of the music heard. */
@Composable
private fun Timeline(digits: String, step: Int, he: Boolean) {
    val bar = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Spacer(Modifier.height(Spacing.m))
    // Time runs left to right in both languages.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column {
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val n = digits.length
                val w = size.width / n
                for (i in 0 until n) {
                    val v = (digits[i] - '0') / 9f
                    drawRoundRect(track, topLeft = Offset(i * w + w * 0.1f, 0f), size = androidx.compose.ui.geometry.Size(w * 0.8f, size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f))
                    val h = size.height * v.coerceIn(0f, 1f)
                    if (h > 0f) drawRoundRect(bar.copy(alpha = 0.35f + 0.65f * v), topLeft = Offset(i * w + w * 0.1f, size.height - h),
                        size = androidx.compose.ui.geometry.Size(w * 0.8f, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val total = digits.length * step
                Text("%d:%02d".format(total / 60, total % 60), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            }
        }
    }
    Text(if (he) "לאורך המוזיקה שנשמעה (בלי דיבור והפסקות)" else "Across the music heard (talk and pauses left out)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A MusicBrainz instrument credit ("electric guitar", "drums (drum set)") → family. */
private fun playerGroup(instrument: String): InstrumentGroup? {
    val t = instrument.lowercase()
    return when {
        "bass" in t && "drum" !in t -> InstrumentGroup.BASS
        "guitar" in t -> InstrumentGroup.GUITAR
        "drum" in t -> InstrumentGroup.DRUMS
        "percussion" in t || "tambourine" in t || "conga" in t -> InstrumentGroup.PERCUSSION
        "synth" in t || "programming" in t -> InstrumentGroup.SYNTH
        "piano" in t || "keyboard" in t || "organ" in t || "rhodes" in t -> InstrumentGroup.KEYS
        "violin" in t || "cello" in t || "viola" in t || "strings" in t || "harp" in t -> InstrumentGroup.STRINGS
        "trumpet" in t || "trombone" in t || "horn" in t || "brass" in t || "tuba" in t -> InstrumentGroup.BRASS
        "sax" in t || "flute" in t || "clarinet" in t || "oboe" in t -> InstrumentGroup.WOODWINDS
        "vocal" in t || "voice" in t || "singer" in t -> InstrumentGroup.VOCALS
        "accordion" in t || "harmonica" in t || "bouzouki" in t || "oud" in t || "mandolin" in t || "banjo" in t || "sitar" in t -> InstrumentGroup.FOLK
        else -> null
    }
}
