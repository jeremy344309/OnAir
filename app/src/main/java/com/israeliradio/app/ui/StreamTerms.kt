package com.israeliradio.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.tv.TvStreamInfo
import java.util.Locale

/** The words used in stream details, each with its meaning in plain language. Radio and TV share them. */
enum class StreamTerm(val label: Int, val meaning: Int) {
    RESOLUTION(R.string.t_resolution, R.string.t_resolution_m), FRAME_RATE(R.string.t_fps, R.string.t_fps_m), VIDEO_FORMAT(R.string.t_video, R.string.t_video_m),
    DECODER(R.string.t_decoder, R.string.t_decoder_m), COLORS(R.string.t_colors, R.string.t_colors_m), QUALITY(R.string.t_quality, R.string.t_quality_m),
    AUDIO_FORMAT(R.string.t_audio, R.string.t_audio_m), CHANNELS(R.string.info_channels, R.string.t_channels_m), SAMPLE_RATE(R.string.info_sample_rate, R.string.t_rate_m),
    SOUND_LANGUAGE(R.string.t_sound_lang, R.string.t_sound_lang_m), BITRATE(R.string.info_bitrate, R.string.t_bitrate_m), CONNECTION(R.string.t_connection, R.string.t_connection_m),
    BUFFER(R.string.info_buffer, R.string.t_buffer_m), BEHIND(R.string.t_behind, R.string.t_behind_m), SKIPPED(R.string.t_skipped, R.string.t_skipped_m),
    PAUSES(R.string.t_pauses, R.string.t_pauses_m), SOURCE(R.string.t_source, R.string.t_source_m),
    LINK_KIND(R.string.t_link_kind, R.string.t_link_kind_m),
    // Radio only.
    DROPOUTS(R.string.info_dropouts, R.string.t_dropouts_m), RECONNECTS(R.string.info_reconnects, R.string.t_reconnects_m), DATA_USED(R.string.info_data, R.string.t_data_m),
    TYPE(R.string.info_type, R.string.t_type_m), SERVER(R.string.info_server, R.string.t_server_m);

    companion object {
        val PICTURE = listOf(RESOLUTION, FRAME_RATE, VIDEO_FORMAT, DECODER, COLORS, QUALITY)
        val SOUND = listOf(AUDIO_FORMAT, CHANNELS, SAMPLE_RATE, SOUND_LANGUAGE)
        val LINK = listOf(LINK_KIND, BITRATE, CONNECTION, BUFFER, BEHIND, SKIPPED, PAUSES, SOURCE)
        val RADIO = listOf(DROPOUTS, RECONNECTS, DATA_USED, TYPE, SERVER)
    }
}

class InfoLine(val term: StreamTerm, val value: String)

/** A channel's details in groups, ready to show. What the channel doesn't say is said to be so, never guessed. */
@Composable
fun tvInfoLines(i: TvStreamInfo, soundOnly: Boolean): List<Pair<Int, List<InfoLine>>> {
    val none = stringResource(R.string.not_reported)
    val seconds: @Composable (Int?) -> String = { n -> if (n == null) none else stringResource(R.string.seconds_fmt, n) }
    // (A web page's own player tells little; what it doesn't tell isn't listed.)
    if (i.web) return listOf(
        R.string.group_picture to listOf(InfoLine(StreamTerm.RESOLUTION, if (i.width != null && i.height != null) ltr("${i.width} × ${i.height}") else none)),
        R.string.info_connection to listOf(InfoLine(StreamTerm.LINK_KIND, stringResource(R.string.link_kind_page)), InfoLine(StreamTerm.SOURCE, stringResource(R.string.source_of_fmt, i.source, i.sources))),
    )
    val picture = if (soundOnly) emptyList() else listOf(
        InfoLine(StreamTerm.RESOLUTION, if (i.width != null && i.height != null) ltr("${i.width} × ${i.height}") else none),
        InfoLine(StreamTerm.FRAME_RATE, i.fps?.let { stringResource(R.string.per_second_fmt, number(it)) } ?: none),
        InfoLine(StreamTerm.VIDEO_FORMAT, i.videoFormat?.let(::ltr) ?: none),
        InfoLine(StreamTerm.DECODER, when (i.hardware) { true -> stringResource(R.string.decoder_hw); false -> stringResource(R.string.decoder_sw); null -> none }),
        InfoLine(StreamTerm.COLORS, i.colors?.let(::ltr) ?: none),
        InfoLine(
            StreamTerm.QUALITY,
            when {
                i.chosenHeight != null -> stringResource(R.string.quality_chosen_fmt, i.chosenHeight)
                i.versions > 1 -> stringResource(R.string.quality_auto_of_fmt, i.versions)
                i.versions == 1 -> stringResource(R.string.quality_only_one)
                else -> none
            },
        ),
    )
    val sound = listOf(
        InfoLine(StreamTerm.AUDIO_FORMAT, i.audioFormat?.let(::ltr) ?: none),
        InfoLine(StreamTerm.CHANNELS, i.audioChannels?.let { channelsName(it) } ?: none),
        InfoLine(StreamTerm.SAMPLE_RATE, i.sampleRate?.let { ltr(number(it / 1000f) + " kHz") } ?: none),
        InfoLine(StreamTerm.SOUND_LANGUAGE, i.audioLanguage?.let { languageName(it) } ?: none),
    )
    val link = listOfNotNull(
        InfoLine(StreamTerm.LINK_KIND, stringResource(R.string.link_kind_broadcast)), InfoLine(StreamTerm.BITRATE, i.bitrate?.let { mbps(it) } ?: none),
        InfoLine(StreamTerm.CONNECTION, i.connection?.let { mbps(it) } ?: stringResource(R.string.measuring)),
        InfoLine(StreamTerm.BUFFER, seconds(i.bufferSec)),
        InfoLine(StreamTerm.BEHIND, seconds(i.behindSec)),
        if (soundOnly) null else InfoLine(StreamTerm.SKIPPED, i.skipped?.toString() ?: none),
        InfoLine(StreamTerm.PAUSES, i.pauses.toString()),
        InfoLine(StreamTerm.SOURCE, stringResource(R.string.source_of_fmt, i.source, i.sources) + (i.host?.let { " · " + ltr(it) } ?: "")),
    )
    return listOfNotNull(if (picture.isEmpty()) null else R.string.group_picture to picture, R.string.info_sound to sound, R.string.info_connection to link)
}

@Composable
fun channelsName(n: Int): String = when (n) {
    1 -> stringResource(R.string.info_mono); 2 -> stringResource(R.string.info_stereo); 6 -> ltr("5.1"); 8 -> ltr("7.1"); else -> stringResource(R.string.info_channels_n_fmt, n)
}

@Composable
fun languageName(tag: String): String = Locale.forLanguageTag(tag).getDisplayLanguage(if (isHebrew()) Locale.forLanguageTag("he") else Locale.ENGLISH).ifBlank { tag }.replaceFirstChar { it.uppercase() }

fun mbps(bits: Long): String = ltr(if (bits < 1_000_000) "${bits / 1000} kbps" else String.format(Locale.US, if (bits < 100_000_000) "%.1f Mbps" else "%.0f Mbps", bits / 1_000_000.0))

private fun number(x: Float): String = String.format(Locale.US, "%.2f", x).trimEnd('0').trimEnd('.')

/** "Steady", and why when it isn't. */
@Composable
fun healthWord(h: TvStreamInfo.Health): String = stringResource(when (h) { TvStreamInfo.Health.STEADY -> R.string.health_steady; TvStreamInfo.Health.CATCHING_UP -> R.string.health_catching; TvStreamInfo.Health.WEAK -> R.string.health_weak; TvStreamInfo.Health.STOPPED -> R.string.health_stopped })

@Composable
fun healthReason(r: TvStreamInfo.Reason?): String = stringResource(when (r) {
    null -> R.string.reason_ok
    TvStreamInfo.Reason.GAVE_UP -> R.string.reason_gave_up; TvStreamInfo.Reason.REFUSED -> R.string.step_refused; TvStreamInfo.Reason.PAUSED -> R.string.reason_paused
    TvStreamInfo.Reason.LOADING -> R.string.reason_loading; TvStreamInfo.Reason.REJOINING -> R.string.reason_rejoin; TvStreamInfo.Reason.OTHER_LINK -> R.string.reason_other_link
    TvStreamInfo.Reason.SMALLER -> R.string.reason_smaller; TvStreamInfo.Reason.NO_INTERNET -> R.string.reason_no_internet; TvStreamInfo.Reason.LOW_BUFFER -> R.string.reason_low_buffer
    TvStreamInfo.Reason.SLOW_CONNECTION -> R.string.reason_slow; TvStreamInfo.Reason.OFTEN_PAUSED -> R.string.reason_often
})

/** "1080p, stereo, steady": the tag on the picture. */
@Composable
fun streamTag(i: TvStreamInfo?, soundOnly: Boolean, withBitrate: Boolean = false): String {
    if (i == null) return stringResource(R.string.stream_info)
    val parts = buildList {
        if (soundOnly) add(stringResource(R.string.sound_only)) else i.height?.let { add(ltr("${it}p")) }
        i.audioChannels?.let { add(channelsName(it).lowercase()) }
        if (withBitrate) i.bitrate?.let { add(mbps(it)) }
        // (All is well: nothing to say about it.)
        if (i.health != TvStreamInfo.Health.STEADY || isEmpty()) add(healthWord(i.health).lowercase())
    }
    return parts.joinToString(", ")
}

/** "1080p · 50 fps · H.264 · Stereo · 4.2 Mbps": what of it is known. */
@Composable
fun qualityWords(i: TvStreamInfo?, soundOnly: Boolean): String {
    if (i == null) return stringResource(if (soundOnly) R.string.buffering else R.string.reason_loading)
    val parts = listOfNotNull(
        if (soundOnly) stringResource(R.string.sound_only) else i.height?.let { ltr("${it}p") }, if (soundOnly) null else i.fps?.takeIf { it > 1 }?.let { ltr("${Math.round(it)} fps") }, if (soundOnly) null else i.videoFormat?.let { ltr(it) }, i.colors?.takeIf { it != "SDR" && !soundOnly }?.let { ltr(it) },
        i.audioFormat?.let { ltr(it) }, i.audioChannels?.let { channelsName(it) }, i.bitrate?.let { mbps(it) }, healthWord(i.health).takeIf { i.health != TvStreamInfo.Health.STEADY },
    )
    // (A number and its unit stay on one line.)
    return parts.ifEmpty { listOf(healthWord(i.health)) }.joinToString(" · ") { it.replace(' ', '\u00A0') }
}

/** One detail; a tap opens what it means under it. */
@Composable
fun ExplainedRow(label: String, value: String, meaning: String, open: Boolean, onTap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val hint = stringResource(R.string.what_it_means)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (open) c.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClickLabel = hint, onClick = onTap).animateContentSize().heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val fg = if (open) c.onPrimaryContainer else c.onSurface
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = if (open) fg else c.onSurfaceVariant, modifier = Modifier.weight(.45f))
            Spacer(Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = fg, textAlign = TextAlign.End, modifier = Modifier.weight(.55f))
        }
        if (open) Text(meaning, style = MaterialTheme.typography.bodyMedium, color = fg, modifier = Modifier.padding(top = 8.dp))
    }
}

/** The channel's details for the phone: a word on how it goes, then every line with its meaning a tap away. */
@Composable
fun TvInfoPanel(info: TvStreamInfo?, soundOnly: Boolean, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf<StreamTerm?>(null) }
    Column(modifier.fillMaxWidth()) {
        if (info == null) { LoadingBox(); return@Column }
        HealthCard(info)
        Text(stringResource(R.string.tap_line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
        for ((title, lines) in tvInfoLines(info, soundOnly)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 2.dp))
            for (l in lines) ExplainedRow(stringResource(l.term.label), l.value, stringResource(l.term.meaning), open == l.term) { open = if (open == l.term) null else l.term }
        }
    }
}

@Composable
private fun HealthCard(info: TvStreamInfo) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(healthWord(info.health), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = if (info.health == TvStreamInfo.Health.WEAK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(healthReason(info.reason), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Settings → "What do these mean?": every word with its meaning. */
@Composable
fun AllTerms() {
    for ((title, terms) in listOf(R.string.group_picture to StreamTerm.PICTURE, R.string.info_sound to StreamTerm.SOUND, R.string.info_connection to StreamTerm.LINK, R.string.group_radio to StreamTerm.RADIO)) {
        SettingsGroup(stringResource(title)) {
            for (t in terms) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(t.label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(t.meaning), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
