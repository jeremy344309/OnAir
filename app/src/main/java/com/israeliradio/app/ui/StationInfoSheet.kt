package com.israeliradio.app.ui

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clip
import com.israeliradio.app.R
import com.israeliradio.app.data.RadioBrowserClient
import com.israeliradio.app.data.Station
import com.israeliradio.app.data.TuneInClient
import com.israeliradio.app.playback.NowPlaying
import com.israeliradio.app.playback.StreamInfo
import com.israeliradio.app.playback.flagEmoji
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale

/** Short "AAC · 64 kbps" label: live details if playing, otherwise what the directory says. */
fun qualityLabel(station: Station?, info: StreamInfo?): String? {
    info?.takeIf { it.stationId == station?.id }?.summary?.let { return it }
    station ?: return null
    return listOfNotNull(station.codec?.uppercase(), station.bitrate.takeIf { it > 0 }?.let { "$it kbps" })
        .joinToString(" · ").ifBlank { null }
}

private fun countryName(code: String, hebrew: Boolean): String =
    Locale("", code).getDisplayCountry(if (hebrew) Locale("iw") else Locale.ENGLISH).ifBlank { code }

@Composable
private fun formatDuration(ms: Long): String {
    val min = (ms / 60_000).toInt()
    return if (min < 60) stringResource(R.string.info_min_fmt, min.coerceAtLeast(1))
    else stringResource(R.string.info_hours_fmt, min / 60, min % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationInfoSheet(
    station: Station,
    info: StreamInfo?,
    now: NowPlaying?,
    playing: Boolean,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val hebrew = isHebrew()
    val live = info?.takeIf { it.stationId == station.id }
    val np = now?.takeIf { it.stationId == station.id }
    // Tick so "playing for" stays current while the sheet is open.
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(2_000); tick = System.currentTimeMillis() } }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                StationLogo(station, 56.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(station.displayName(hebrew), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    qualityLabel(station, live)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Text(stringResource(R.string.tap_line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Sound
            Section(R.drawable.ic_graphic_eq, stringResource(R.string.info_sound)) {
                val format = live?.format ?: station.codec?.uppercase()
                format?.let { InfoRow(stringResource(R.string.info_format), term = StreamTerm.AUDIO_FORMAT, value = it) }
                val kbps = live?.kbps ?: station.bitrate.takeIf { it > 0 }
                val measured = live?.measuredKbps
                val rate = when {
                    kbps != null && measured != null && kotlin.math.abs(measured - kbps) > kbps * 0.15 ->
                        stringResource(R.string.info_bitrate_measured_fmt, kbps, measured)
                    kbps != null -> stringResource(R.string.info_kbps_fmt, kbps)
                    measured != null -> stringResource(R.string.info_kbps_measured_only_fmt, measured)
                    else -> null
                }
                rate?.let { InfoRow(stringResource(R.string.info_bitrate), term = StreamTerm.BITRATE, value = it) }
                live?.sampleRateHz?.let {
                    val khz = if (it % 1000 == 0) "${it / 1000}" else String.format(Locale.US, "%.1f", it / 1000.0)
                    InfoRow(stringResource(R.string.info_sample_rate), term = StreamTerm.SAMPLE_RATE, value = "$khz kHz")
                }
                live?.channels?.let {
                    InfoRow(
                        stringResource(R.string.info_channels), term = StreamTerm.CHANNELS, value = when (it) {
                            1 -> stringResource(R.string.info_mono)
                            // Two channels carrying the same sound (common for talk) is really mono.
                            2 -> if ((live.stereoSideDb ?: 0.0) < -40.0) stringResource(R.string.info_mono_in_stereo) else stringResource(R.string.info_stereo)
                            else -> stringResource(R.string.info_channels_n_fmt, it)
                        },
                    )
                }
                if (format == null && rate == null) InfoRow(stringResource(R.string.info_format), term = StreamTerm.AUDIO_FORMAT, value = stringResource(R.string.info_after_start))
            }

            // Connection (only while this station is the current one)
            if (live != null) {
                Section(R.drawable.ic_wifi, stringResource(R.string.info_connection)) {
                    val since = live.playingSinceMs
                    InfoRow(
                        stringResource(R.string.info_status),
                        when {
                            since == null -> stringResource(R.string.info_connecting)
                            !playing -> stringResource(R.string.info_paused)
                            else -> stringResource(R.string.info_playing_for_fmt, formatDuration(tick - since))
                        },
                    )
                    live.bufferSeconds?.let { InfoRow(stringResource(R.string.info_buffer), term = StreamTerm.BUFFER, value = stringResource(R.string.info_buffer_fmt, it)) }
                    InfoRow(stringResource(R.string.info_dropouts), term = StreamTerm.DROPOUTS, value = if (live.dropouts == 0) stringResource(R.string.info_none) else live.dropouts.toString())
                    InfoRow(stringResource(R.string.info_reconnects), term = StreamTerm.RECONNECTS, value = if (live.reconnects == 0) stringResource(R.string.info_none) else live.reconnects.toString())
                    val used = Formatter.formatShortFileSize(ctx, live.bytes)
                    InfoRow(
                        stringResource(R.string.info_data), term = StreamTerm.DATA_USED, value = live.mbPerHour?.let { stringResource(R.string.info_data_fmt, used, it) } ?: used,
                    )
                }

                // Stream (technical)
                Section(R.drawable.ic_dns, stringResource(R.string.info_stream)) {
                    live.streamType?.let {
                        InfoRow(stringResource(R.string.info_type), term = StreamTerm.TYPE, value = stringResource(if (it == "HLS") R.string.info_type_hls else R.string.info_type_continuous))
                    }
                    val server = listOfNotNull(live.server, live.host).distinct().joinToString(" · ")
                    if (server.isNotBlank()) InfoRow(stringResource(R.string.info_server), term = StreamTerm.SERVER, value = server)
                    val link = if (live.linkNumber <= 1) stringResource(R.string.info_link_main_fmt, live.linkCount)
                    else stringResource(R.string.info_link_backup_fmt, live.linkNumber, live.linkCount)
                    InfoRow(stringResource(R.string.info_link), term = StreamTerm.SOURCE, value = if (live.savingData) link + " · " + stringResource(R.string.info_data_saver_on) else link)
                    InfoRow(
                        stringResource(R.string.info_song_names),
                        stringResource(
                            when (np?.songSource) {
                                "feed" -> R.string.info_src_feed
                                "icy" -> R.string.info_src_icy
                                "shazam" -> R.string.info_src_shazam
                                "listening" -> R.string.info_src_listening
                                else -> R.string.info_src_none
                            },
                        ),
                    )
                }
            }

            // Station
            Section(R.drawable.ic_radio, stringResource(R.string.info_station)) {
                station.countryCode?.let { cc ->
                    InfoRow(stringResource(R.string.info_country), listOfNotNull(flagEmoji(cc) + " " + countryName(cc, hebrew), station.region).joinToString(", "))
                }
                (station.language ?: if (station.builtIn && station.id != "kan_reka") (if (hebrew) "עברית" else "Hebrew") else null)
                    ?.let { InfoRow(stringResource(R.string.info_language), it) }
                val genre = station.tags.take(4).joinToString(", ").ifBlank { null } ?: live?.streamGenre
                genre?.let { InfoRow(stringResource(R.string.info_genre), it) }
                val about = listOfNotNull(live?.streamDescription, live?.streamName)
                    // Skip server boilerplate such as "Streaming By MediaCast" or "Unspecified description".
                    .firstOrNull { !Regex("(?i)(streaming by|powered by|unspecified|no description|this is my server|cdn|icecast|shoutcast)").containsMatchIn(it) }
                about?.takeIf { Station.normalize(it) != Station.normalize(station.name) && Station.normalize(it) != Station.normalize(genre ?: "") }
                    ?.let { InfoRow(stringResource(R.string.info_about), it) }
                if (station.votes > 0) {
                    InfoRow(stringResource(R.string.info_popularity), stringResource(R.string.info_votes_fmt, NumberFormat.getIntegerInstance().format(station.votes)))
                }
                InfoRow(
                    stringResource(R.string.info_listed),
                    when {
                        station.builtIn -> stringResource(R.string.info_listed_builtin)
                        station.id.startsWith(TuneInClient.PREFIX) -> "TuneIn"
                        station.id.startsWith(RadioBrowserClient.PREFIX) -> "radio-browser.info"
                        else -> stringResource(R.string.info_listed_builtin)
                    },
                )
                station.homepage?.takeIf { it.startsWith("http") }?.let { url ->
                    InfoRow(stringResource(R.string.info_website), Uri.parse(url).host?.removePrefix("www.") ?: url, link = true) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(icon: Int, title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

/** A detail; with a [term] a tap opens what it means under it. */
@Composable
private fun InfoRow(label: String, value: String, link: Boolean = false, term: StreamTerm? = null, onClick: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val tap = onClick ?: if (term != null) { { open = !open } } else null
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (open) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .let { if (tap != null) it.clickable(onClickLabel = if (term != null) stringResource(R.string.what_it_means) else null, onClick = tap) else it }.animateContentSize().padding(horizontal = if (open) 8.dp else 0.dp, vertical = 6.dp),
    ) {
        val fg = if (open) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        Row(verticalAlignment = Alignment.Top) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (open) fg else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.38f))
            Spacer(Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = if (link) MaterialTheme.colorScheme.primary else fg, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.62f))
        }
        if (open && term != null) Text(stringResource(term.meaning), style = MaterialTheme.typography.bodyMedium, color = fg, modifier = Modifier.padding(top = 6.dp))
    }
}
