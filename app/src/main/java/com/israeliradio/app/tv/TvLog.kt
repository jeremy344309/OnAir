package com.israeliradio.app.tv

import java.util.Locale

/**
 * The words TV writes into the diagnostic log. Pure text work, so tests can check that nothing of a
 * link gets in: channels go by their names, links by their number and website, sounds by letters.
 */
object TvLog {
    /** One picture version a channel offers. */
    data class Picture(val width: Int?, val height: Int?, val fps: Float?, val bitrate: Int?, val codec: String?, val soundGroup: String?)

    /** What was seen of a channel since it was opened (or since the last line). */
    data class Summary(
        val width: Int? = null, val height: Int? = null, val videoCodec: String? = null, val decoder: String? = null, val hardware: Boolean? = null,
        val fpsSaid: Float? = null, val fpsCounted: Float? = null, val colors: String? = null, val pictureRate: Int? = null, val pictureMeasured: Int? = null,
        val soundCodec: String? = null, val soundDecoder: String? = null, val channels: Int? = null, val sampleRate: Int? = null, val soundSaid: Int? = null, val soundMeasured: Int? = null,
        /** Sound and picture come in the same pieces: only their weight together is known. */
        val together: Int? = null,
        val bufferSec: Int? = null, val behindSec: Int? = null, val connection: Long? = null, val skipped: Int = 0, val soundOnly: Boolean = false,
    )

    /** A channel as the log names it: its first name and its number. Anything like an address is cut out of it. */
    fun name(c: TvChannel?): String = if (c == null) "-" else if (c.isWeb) "a web channel" else c.names.first().replace(Regex("\\S*(://|www\\.|@)\\S*"), "…").replace('|', '/').take(40) + (c.number?.let { " ($it)" } ?: "")

    fun place(c: TvChannel): String = (c.country ?: "no country") + "/" + (c.category?.take(30) ?: "no category") + (if (c.languages.isEmpty()) "" else "/" + c.languages.joinToString("+"))

    fun opened(c: TvChannel, source: Int): String = "open: ${name(c)}, ${place(c)}, link ${source + 1} of ${c.sources.size} (${c.sources.getOrNull(source)?.let(::site) ?: "?"})"
    /** The website of a link; of a web page never. */
    fun site(s: TvSource): String = if (s.web != null) "a web page" else TvGuide.hostOf(s.url)

    fun rate(bits: Number?): String? = bits?.toLong()?.takeIf { it > 0 }?.let { if (it >= 1_000_000) String.format(Locale.US, "%.1fM", it / 1e6) else "${it / 1000}k" }

    /** The playlist's own names for groups can hold anything: letters stand in for them. */
    private fun letters(pictures: List<Picture>, sounds: List<SoundVersion>): Map<String, String> =
        (sounds.mapNotNull { it.group } + pictures.mapNotNull { it.soundGroup }).distinct().mapIndexed { i, g -> g to ('A' + i % 26).toString() }.toMap()

    /** What the channel offers: every picture version and every sound version. */
    fun offers(pictures: List<Picture>, sounds: List<SoundVersion>): String {
        val l = letters(pictures, sounds)
        val p = pictures.take(12).joinToString("; ") { v -> listOfNotNull(if (v.width != null && v.height != null) "${v.width}x${v.height}" else null, v.fps?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.4g fps", it) }, rate(v.bitrate), codec(v.codec), v.soundGroup?.let { "sound " + l[it] }).joinToString(" ") }
        val s = sounds.take(16).joinToString("; ") { v -> sound(v, l) }
        return "offers ${pictures.size} pictures: ${p.ifEmpty { "not said" }} | ${sounds.size} sounds: ${s.ifEmpty { "not said" }}"
    }
    private fun sound(v: SoundVersion, l: Map<String, String>) = listOfNotNull(v.group?.let { l[it] + ":" }, v.language, codec(v.codec), rate(v.bitrate) ?: "rate not said", v.channels?.let { "${it}ch" }, v.rate?.let { "${it}Hz" }, "default".takeIf { v.default }).joinToString(" ")

    fun chosen(pictures: List<Picture>, sounds: List<SoundVersion>, v: SoundVersion, why: SoundChoice.Why): String = "sound chosen: ${sound(v, letters(pictures, sounds))}, because of ${why.name.lowercase().replace('_', ' ')}"

    /** (Only the usual letters of a codec's name.) */
    fun codec(c: String?): String? = c?.filter { it.isLetterOrDigit() || it in ".,- " }?.take(48)?.ifEmpty { null }

    fun line(s: Summary): String {
        val pic = if (s.soundOnly) "sound only" else listOfNotNull(
            if (s.width != null && s.height != null) "${s.width}x${s.height}" else "picture size not known", codec(s.videoCodec),
            s.decoder?.let { it.take(40) + when (s.hardware) { true -> " (hardware)"; false -> " (software)"; null -> "" } },
            "fps said ${s.fpsSaid?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.4g", it) } ?: "-"} counted ${s.fpsCounted?.let { String.format(Locale.US, "%.4g", it) } ?: "-"}", s.colors,
            rate(s.pictureRate)?.let { "said $it" }, rate(s.pictureMeasured)?.let { "measured $it" },
        ).joinToString(" ")
        val sound = listOfNotNull(
            codec(s.soundCodec) ?: "codec not said", s.channels?.let { "${it}ch" }, s.sampleRate?.let { "${it}Hz" }, "said ${rate(s.soundSaid) ?: "-"}", "measured ${rate(s.soundMeasured) ?: if (s.together != null) "only with the picture" else "-"}", s.soundDecoder?.take(40),
        ).joinToString(" ")
        val net = listOfNotNull(rate(s.together)?.let { "together $it" }, s.bufferSec?.let { "buffer ${it}s" }, s.behindSec?.let { "behind live ${it}s" }, rate(s.connection)?.let { "connection $it" }, "skipped ${s.skipped}").joinToString(", ")
        return "$pic | sound: $sound | $net"
    }
}
