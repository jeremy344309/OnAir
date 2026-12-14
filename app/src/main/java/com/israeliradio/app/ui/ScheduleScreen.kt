package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.schedule.ISRAEL
import com.israeliradio.app.schedule.Program
import com.israeliradio.app.schedule.ScheduleRepository
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(vm: PlayerViewModel, player: PlayerUi, favorites: List<Station>, selectedId: String?, onSelect: (String) -> Unit) {
    val c = LocalContext.current.container
    val hebrew = isHebrew()
    val stations = remember(favorites) {
        val withSchedule = c.catalog.withSchedule()
        (favorites.filter { f -> withSchedule.any { it.id == f.id } } + withSchedule).distinctBy { it.id }
    }
    if (stations.isEmpty()) {
        MessageBox(stringResource(R.string.schedule_none)); return
    }
    val station = stations.firstOrNull { it.id == selectedId }
        ?: stations.firstOrNull { it.id == player.station?.id }
        ?: stations.first()
    var dayOffset by remember { mutableIntStateOf(0) }
    val zone = remember { ZoneId.systemDefault() }

    // Ticks every 30 s so the "Now" highlight moves along.
    val now by produceState(Instant.now()) { while (true) { delay(30_000); value = Instant.now() } }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.tab_schedule)) })
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(stations, key = { it.id }) { st ->
                FilterChip(
                    selected = st.id == station.id,
                    onClick = { onSelect(st.id) },
                    label = { Text(st.displayName(hebrew)) },
                    leadingIcon = { StationLogo(st, 22.dp, corner = 6.dp) },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                listOf(R.string.today, R.string.tomorrow).forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = dayOffset == i,
                        onClick = { dayOffset = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(stringResource(label)) }
                }
            }
            Spacer(Modifier.width(8.dp))
            AssistChip(
                onClick = { vm.play(station) },
                label = { Text(stringResource(R.string.play)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_play), null) },
            )
        }

        val date = LocalDate.now(zone).plusDays(dayOffset.toLong())
        val (state, retry) = rememberLoad(station.id, date) {
            c.schedules.programsForDay(station, date, zone).filterNot { ScheduleRepository.isShortItem(it) }
        }
        when (state) {
            Load.Loading -> LoadingBox()
            is Load.Error -> MessageBox(stringResource(R.string.schedule_error), onRetry = retry)
            is Load.Ready -> {
                val list = state.value
                if (list.isEmpty()) MessageBox(stringResource(R.string.schedule_empty), onRetry = retry)
                else ProgramList(list, now, zone, dayOffset == 0)
            }
        }
    }
}

@Composable
private fun ProgramList(list: List<Program>, now: Instant, zone: ZoneId, isToday: Boolean) {
    val fmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val showIsrael = zone.rules.getOffset(now) != ISRAEL.rules.getOffset(now)
    val listState = rememberLazyListState()
    val currentIndex = list.indexOfFirst { it.contains(now) }
    LaunchedEffect(list) {
        if (isToday && currentIndex > 0) listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(list, key = { _, p -> p.start.toEpochMilli() }) { _, p ->
            val current = p.contains(now)
            val past = p.end?.isBefore(now) == true
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Column(Modifier.width(72.dp)) {
                    Text(
                        p.start.atZone(zone).format(fmt),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (past && !current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    if (showIsrael) {
                        Text(
                            stringResource(R.string.israel_time_fmt, p.start.atZone(ISRAEL).format(fmt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (p.typical) "~ " else "") + p.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (current) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.now),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    p.host?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(16.dp)) {
                if (showIsrael) Text(stringResource(R.string.schedule_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (list.any { it.typical }) {
                    Spacer(Modifier.height(4.dp))
                    Text("~ " + stringResource(R.string.schedule_typical), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
