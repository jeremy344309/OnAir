package com.israeliradio.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.data.Station

/** Stations at (nearly) the same spot on the map, to pick from. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun StationStackSheet(
    stations: List<Station>,
    favoriteIds: Set<String>,
    currentId: String?,
    onDismiss: () -> Unit,
    onPlay: (Station) -> Unit,
    onToggleFavorite: (Station) -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            androidx.compose.ui.res.pluralStringResource(R.plurals.map_stack_fmt, stations.size, stations.size),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            items(stations.size, key = { stations[it].id }) { i ->
                val st = stations[i]
                StationRow(st, st.id in favoriteIds, st.id == currentId, onClick = { onPlay(st) }, onToggleFavorite = { onToggleFavorite(st) })
            }
        }
    }
}
