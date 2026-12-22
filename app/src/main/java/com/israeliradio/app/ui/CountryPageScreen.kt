package com.israeliradio.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.data.CountryPage
import com.israeliradio.app.data.Station

@Composable
fun kindLabel(kind: CountryPage.Kind?): String = when (kind) {
    null -> stringResource(R.string.country_top)
    CountryPage.Kind.NEWS -> "📰 " + stringResource(R.string.country_news)
    CountryPage.Kind.HITS -> "🔥 " + stringResource(R.string.country_hits)
    CountryPage.Kind.MUSIC -> "🎶 " + stringResource(R.string.country_music)
    CountryPage.Kind.SPORTS -> "⚽ " + stringResource(R.string.country_sports)
    CountryPage.Kind.RELIGION -> "🕊️ " + stringResource(R.string.country_religion)
    CountryPage.Kind.ABROAD -> "🌍 " + stringResource(R.string.country_abroad)
}

/** A country: most popular stations, then rows by kind, then the full list. */
@Composable
fun CountryPageScreen(
    vm: PlayerViewModel, player: PlayerUi, favoriteIds: Set<String>, code: String,
    row: @Composable (Station) -> Unit, onSeeAll: (CountryPage.Kind?) -> Unit,
) {
    val (state, retry) = rememberLoad("country", code) { vm.discover.countryPage(code) }
    when (state) {
        Load.Loading -> LoadingBox()
        is Load.Error -> MessageBox(stringResource(R.string.load_error), onRetry = retry)
        is Load.Ready -> {
            var page by remember(state.value) { mutableStateOf(state.value) }
            // The stations at the front of each row are tried in the background; ones that don't answer leave the page.
            LaunchedEffect(state.value) { runCatching { vm.checkCountry(code, state.value) }.getOrNull()?.let { page = it } }
            if (page.all.isEmpty()) { MessageBox(stringResource(R.string.no_results)); return }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "top") {
                    RowHeader(kindLabel(null), stringResource(R.string.country_top_sub), stringResource(R.string.see_all)) { onSeeAll(null) }
                    StationCardRow(page.top, player, favoriteIds, vm)
                }
                page.sections.forEach { s ->
                    item(key = "sec:" + s.kind.name) {
                        RowHeader(kindLabel(s.kind), null, stringResource(R.string.see_all)) { onSeeAll(s.kind) }
                        StationCardRow(s.stations.take(20), player, favoriteIds, vm)
                    }
                }
                item(key = "allh") { RowHeader(stringResource(R.string.country_all)) }
                items(page.all, key = { "a" + it.id }) { st ->
                    row(st)
                    HorizontalDivider(Modifier.padding(start = 80.dp), thickness = 0.5.dp)
                }
            }
        }
    }
}
