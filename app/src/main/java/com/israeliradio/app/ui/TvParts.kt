package com.israeliradio.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.tv.Place
import com.israeliradio.app.tv.TvBrowse
import com.israeliradio.app.tv.TvChannel
import com.israeliradio.app.tv.TvPlaces
import com.israeliradio.app.tv.TvProgram
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// ---------------------------------------------------------------- names

@Composable
fun placeName(country: String): String = placeName(country, LocalConfiguration.current.locales[0], stringResource(R.string.place_international), stringResource(R.string.place_other))

fun placeName(country: String, locale: Locale, international: String, other: String): String = when (country) { "" -> other; TvPlaces.INTERNATIONAL -> international; else -> countryName(country, locale) }

/** Short enough for a chip: "US" rather than "United States". */
@Composable
fun placeShort(country: String): String = if (isHebrew()) placeName(country) else when (country) { "US" -> "US"; "GB" -> "UK"; "AE" -> "UAE"; else -> placeName(country) }

/** The letters on a country's tile. */
fun placeCode(country: String): String = when (country) { "" -> "…"; "GB" -> "UK"; else -> country }

private val PLACE_COLORS = listOf(0xFF2F5FA8, 0xFFA8433F, 0xFF5B4A9C, 0xFF2C7A6F, 0xFF7A5A28, 0xFF8A4470, 0xFF3F7040, 0xFF4B6076).map { Color(it) }
fun placeColor(country: String): Color = when (country) { "IL" -> PLACE_COLORS[0]; "US" -> PLACE_COLORS[1]; "GB" -> PLACE_COLORS[2]; "FR" -> PLACE_COLORS[3]; TvPlaces.INTERNATIONAL, "" -> PLACE_COLORS[4]; else -> PLACE_COLORS[(country.hashCode() and 0x7fffffff) % PLACE_COLORS.size] }

/** A category in the app's language, or under the name you gave it; a list's own word stays as it is. */
@Composable
fun categoryName(key: String, own: Map<String, String> = emptyMap()): String = own[key] ?: when (key) {
    "general" -> stringResource(R.string.cat_general); "news" -> stringResource(R.string.cat_news); "entertainment" -> stringResource(R.string.cat_entertainment); "movies" -> stringResource(R.string.cat_movies)
    "kids" -> stringResource(R.string.cat_kids); "sports" -> stringResource(R.string.cat_sports); "documentary" -> stringResource(R.string.cat_documentary); "music" -> stringResource(R.string.cat_music)
    "lifestyle" -> stringResource(R.string.cat_lifestyle); "culture" -> stringResource(R.string.cat_culture); "religion" -> stringResource(R.string.cat_religion); "weather" -> stringResource(R.string.cat_weather)
    "shopping" -> stringResource(R.string.cat_shopping); "" -> stringResource(R.string.cat_other); else -> key
}

fun categoryIcon(key: String): Int = when (key) {
    "general" -> R.drawable.tv_cat_general; "news" -> R.drawable.tv_cat_news; "entertainment" -> R.drawable.tv_cat_entertainment; "movies" -> R.drawable.tv_cat_movies; "kids" -> R.drawable.tv_cat_kids; "sports" -> R.drawable.tv_cat_sports
    "documentary" -> R.drawable.tv_cat_documentary; "music" -> R.drawable.tv_cat_music; "lifestyle" -> R.drawable.tv_cat_lifestyle; "culture" -> R.drawable.tv_cat_culture; "religion" -> R.drawable.tv_cat_religion
    "weather" -> R.drawable.tv_cat_weather; "shopping" -> R.drawable.tv_cat_shopping; else -> R.drawable.tv_cat_other
}

/** A part of a category ("Soccer") in the app's language when it is a common one. */
@Composable
fun subName(sub: String): String = when (TvPlaces.key(sub)) { "soccer", "football" -> stringResource(R.string.sub_soccer); "basketball" -> stringResource(R.string.sub_basketball); "tennis" -> stringResource(R.string.sub_tennis); else -> SPORT_NAMES[sub]?.let { stringResource(it) } ?: sub }

private val SPORT_NAMES = mapOf(
    "american_football" to R.string.sport_american_football, "baseball" to R.string.sport_baseball, "hockey" to R.string.sport_hockey, "table_tennis" to R.string.sport_table_tennis, "volleyball" to R.string.sport_volleyball,
    "handball" to R.string.sport_handball, "wrestling" to R.string.sport_wrestling, "fighting" to R.string.sport_fighting, "athletics" to R.string.sport_athletics, "gymnastics" to R.string.sport_gymnastics,
    "swimming" to R.string.sport_swimming, "cycling" to R.string.sport_cycling, "motorsport" to R.string.sport_motorsport, "golf" to R.string.sport_golf, "rugby" to R.string.sport_rugby, "cricket" to R.string.sport_cricket,
    "winter" to R.string.sport_winter, "horses" to R.string.sport_horses, "table_games" to R.string.sport_table_games, "esports" to R.string.sport_esports,
)

/** What the guides say about sports; asked for only where [on]. */
@Composable
fun rememberSports(on: Boolean): com.israeliradio.app.tv.SportShows = if (on) LocalContext.current.container.tvGuide.sports.collectAsStateWithLifecycle().value else com.israeliradio.app.tv.SportShows.NONE

/** "Today 21:00: Harbor against Metro", for a programme that hasn't begun. */
@Composable
fun soonText(p: TvProgram): String {
    val day = java.time.Instant.ofEpochMilli(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return stringResource(R.string.sport_from_fmt, if (day == java.time.LocalDate.now()) clockTime(p.start) else dayName(day) + " " + clockTime(p.start), own(p.title))
}

/** The channels as the TV pages show them: filtered, sorted into countries and categories once, for every page alike. */
@Composable
fun rememberBrowse(filtered: Boolean = true): TvBrowse = LocalContext.current.container.tvGuide.let { if (filtered) it.browse else it.browseAll }.collectAsStateWithLifecycle().value

// (Asked once for each: drawing decides nothing here.)
private val flags = ConcurrentHashMap<String, String>()
/** The country's flag as this device can draw it; "" when it can't (some TV boxes have no flags in their font). */
fun flagOf(country: String): String = if (country.length != 2) "" else flags.getOrPut(country) { com.israeliradio.app.playback.flagEmoji(country).takeIf { f -> runCatching { android.graphics.Paint().hasGlyph(f) }.getOrDefault(false) }.orEmpty() }

/** A country's flag; its letters where the device has no flags, a globe for the whole world. Says nothing aloud: the name stands beside it. */
@Composable
fun Flag(country: String, modifier: Modifier = Modifier, height: Dp = 30.dp) {
    val flag = remember(country) { flagOf(country) }; val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Box(modifier.size(height * 4 / 3, height).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (flag.isNotEmpty()) Text(flag, fontSize = (height.value * .92f / scale).sp, lineHeight = (height.value / scale).sp, maxLines = 1, softWrap = false)
        else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(height * .27f)).background(placeColor(country)), contentAlignment = Alignment.Center) {
            if (country == TvPlaces.INTERNATIONAL) Icon(painterResource(R.drawable.ic_public), null, Modifier.size(height * .7f), tint = Color.White)
            else Text(placeCode(country), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (height.value * .45f / scale).sp, lineHeight = (height.value * .6f / scale).sp, maxLines = 1)
        }
    }
}

/** A chip's words with the country's flag before them. */
@Composable
fun placeChip(country: String): String = flagOf(country).let { if (it.isEmpty()) "" else "$it " } + placeShort(country)

/** "4K", "FHD" or "HD" beside a channel's name; nothing when nobody knows, or for an ordinary picture. */
@Composable
fun QualityTag(id: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val all by LocalContext.current.container.tvChannels.picture.collectAsStateWithLifecycle()
    val t = com.israeliradio.app.tv.TvQuality.badge(all[id]) ?: return
    val said = stringResource(R.string.picture_said_fmt, t)
    CappedText(1.2f) { Text(t, color = color, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = modifier.semantics { contentDescription = said }.border(1.dp, color.copy(alpha = .55f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) }
}

// ---------------------------------------------------------------- pictures

private val TILES = listOf(0xFF5A3350, 0xFF16324A, 0xFF3C2352, 0xFF174B47, 0xFF5C3F14, 0xFF1E2F52, 0xFF511F2A, 0xFF2D4A26, 0xFF3B3B52, 0xFF4A2F1C).map { Color(it) }
internal fun tileColor(id: String) = TILES[(id.hashCode() and 0x7fffffff) % TILES.size]

/** One or two letters that stand for a channel: "News 5" → "N5". */
internal fun initials(name: String): String {
    val w = name.split(Regex("[^\\p{L}\\p{N}+]+")).filter { it.isNotEmpty() }
    return when { w.isEmpty() -> "TV"; w.size == 1 -> w[0].take(if (w[0].length <= 2 || w[0][0].isDigit()) 2 else 1); else -> w[0].take(1) + (w.drop(1).firstOrNull { it[0].isDigit() }?.take(2) ?: w[1].take(1)) }.uppercase()
}

/** Pictures that turned out not to be there: not asked for again until the app starts anew. */
private val deadLogos = ConcurrentHashMap.newKeySet<String>()
/** Whether a logo is mostly light (it needs a dark tile), once it has been seen. */
private val lightLogos = ConcurrentHashMap<String, Boolean>()

private fun mostlyLight(b: Bitmap): Boolean {
    var sum = 0.0; var n = 0; val sx = (b.width / 16).coerceAtLeast(1); val sy = (b.height / 16).coerceAtLeast(1)
    for (y in 0 until b.height step sy) for (x in 0 until b.width step sx) { val p = b.getPixel(x, y); if (p ushr 24 > 128) { sum += (p shr 16 and 255) * .3 + (p shr 8 and 255) * .59 + (p and 255) * .11; n++ } }
    return n > 0 && sum / n > 185
}

/** A channel's logo on a tile; its initials while there is none (or its link is dead). */
@Composable
fun ChannelLogo(c: TvChannel, size: Dp, modifier: Modifier = Modifier, corner: Dp = size * .27f) {
    val links = remember(c.id, c.logo, c.logo2) { listOfNotNull(c.logo, c.logo2) }
    var at by remember(c.id, links) { mutableIntStateOf(0) }
    val link = links.drop(at).firstOrNull { it !in deadLogos }
    var seen by remember(link) { mutableStateOf(link != null && lightLogos.containsKey(link)) }
    val name = c.displayName(isHebrew())
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(if (seen) (if (lightLogos[link] == true) Color(0xFF23262E) else Color(0xFFF3F4F8)) else tileColor(c.id)), contentAlignment = Alignment.Center) {
        if (!seen) Text(remember(name) { initials(name) }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * .42f / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp, lineHeight = (size.value * .5f / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
        if (link != null) AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(link).size(160).allowHardware(false).build(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(size * .08f),
            onSuccess = { r -> if (!lightLogos.containsKey(link)) lightLogos[link] = runCatching { mostlyLight(r.result.image.toBitmap()) }.getOrDefault(false); seen = true },
            onError = { r ->
                // Gone or no picture: never asked again. No internet just now: only passed over this time.
                val e = r.result.throwable
                if (e is coil3.network.HttpException && e.response.code in 400..499 || e !is java.io.IOException && e !is coil3.network.HttpException) deadLogos += link
                at = links.indexOf(link) + 1
            },
        )
    }
}

/**
 * What a channel showed a few minutes ago. Asks for a picture only while it is in sight.
 * @param quiet the channel's logo stands beside it: an empty tile until there is a picture, not a second logo
 * @param badge the logo in the lower corner of the picture (until there is one: large, in the middle)
 */
@Composable
fun ChannelPicture(c: TvChannel, modifier: Modifier = Modifier, corner: Dp = 10.dp, quiet: Boolean = false, badge: Dp? = null, /** on Home: renewed less often */ calm: Boolean = false) {
    val thumbs = LocalContext.current.container.tvThumbs
    val all by thumbs.pictures.collectAsStateWithLifecycle()
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.lifecycle.compose.LifecycleStartEffect(c.id, lifecycleOwner = life) { thumbs.show(c.id, calm); onStopOrDispose { thumbs.hide(c.id) } }
    val minute = rememberNow(60_000); val t = all[c.id]?.takeIf { minute - it.at < 3 * 60 * 60_000L } // (What was on hours ago says nothing.)
    Box(modifier.clip(RoundedCornerShape(corner)).background(tileColor(c.id)), contentAlignment = Alignment.Center) {
        if (t == null) { if (quiet) Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(20.dp), tint = Color.White.copy(alpha = .28f)) else ChannelLogo(c, 40.dp) }
        else {
            AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(t.file).memoryCacheKey(t.file.name + t.at).build(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val old = ((minute - t.at) / 60_000).toInt()
            if (old > 15) CappedText(1f) { Text(stringResource(R.string.min_ago_fmt, old), color = Color.White, fontSize = 10.sp, maxLines = 1, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .62f)).padding(horizontal = 5.dp, vertical = 1.dp)) }
            if (badge != null) ChannelLogo(c, badge, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 9.dp).clip(RoundedCornerShape(badge * .27f + 2.dp)).background(MaterialTheme.colorScheme.surface).padding(2.dp))
        }
    }
}

/** A sheet from below, open in full; on a TV box a window in the middle (a sheet there starts on its handle, which a remote can't use). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TvSheet(onClose: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    if (LocalBox.current) androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        androidx.compose.material3.Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) { Column(Modifier.padding(top = 20.dp), content = content) }
    } else androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), content = content)
}

/** How far a programme is. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color = MaterialTheme.colorScheme.primary, track: Color = LocalContentColor.current.copy(alpha = .2f)) {
    Box(modifier.height(height).clip(RoundedCornerShape(50)).background(track)) { Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(50)).background(color)) }
}

// ---------------------------------------------------------------- rows

/** A channel in a list: its logo, number and name, the programme and how much of it is left; what it shows at the end. Held: its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvRow(c: TvChannel, current: Boolean, p: TvProgram?, now: Long, favorite: Boolean, modifier: Modifier = Modifier, dark: Boolean = false, /** what the page is about, when it only comes later */ soon: TvProgram? = null, onMore: (() -> Unit)? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fg = when { current -> cs.onPrimaryContainer; dark -> Color.White; else -> cs.onSurface }; val soft = fg.copy(alpha = .78f)
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val name = c.displayName(isHebrew())
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (current) cs.primaryContainer else Color.Transparent)
            .combinedClickable(onLongClickLabel = if (onMore != null) stringResource(R.string.more_for_fmt, name) else null, onLongClick = onMore, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(c, 46.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                c.number?.let { Text(it.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = soft, maxLines = 1, modifier = Modifier.padding(end = 8.dp)) }
                Text(name, style = MaterialTheme.typography.labelLarge.byContent(), fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                QualityTag(c.id, Modifier.padding(start = 7.dp), soft)
                if (favorite) Icon(painterResource(R.drawable.ic_star), stringResource(R.string.in_favorites_station), Modifier.padding(start = 6.dp).size(15.dp), tint = soft)
            }
            if (soon != null) Text(soonText(soon), style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = FontWeight.Medium, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            else Text(p?.title ?: stringResource(R.string.no_schedule_short), style = MaterialTheme.typography.bodyLarge.byContent(), fontWeight = if (p != null) FontWeight.Medium else null, color = if (p != null) fg else soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (p != null && soon == null) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressLine(p.progress(now), Modifier.weight(1f), color = if (dark) Color.White else cs.primary, track = fg.copy(alpha = .2f)); Spacer(Modifier.width(10.dp))
                Text(minutesLeft(p, now), style = MaterialTheme.typography.bodySmall, color = soft, maxLines = 1)
            }
        }
        // (With very large text the words need the room more.)
        if (scale <= 1.6f) { Spacer(Modifier.width(12.dp)); ChannelPicture(c, Modifier.size(if (scale > 1.2f) 76.dp else 102.dp, if (scale > 1.2f) 44.dp else 60.dp), quiet = true) }
    }
}

/** A channel as a card: its picture, the programme, the channel. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCard(c: TvChannel, p: TvProgram?, now: Long, width: Dp, onMore: (() -> Unit)? = null, calm: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(width).clip(RoundedCornerShape(14.dp)).combinedClickable(onLongClickLabel = if (onMore != null) stringResource(R.string.more_options) else null, onLongClick = onMore, onClick = onClick)) {
        Box {
            ChannelPicture(c, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 14.dp, badge = 34.dp, calm = calm)
            if (p != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .35f))) { Box(Modifier.fillMaxHeight().fillMaxWidth(p.progress(now)).background(MaterialTheme.colorScheme.primary)) }
        }
        val name = c.displayName(isHebrew())
        Text(p?.title ?: name, style = MaterialTheme.typography.bodyMedium.byContent(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
        Text(if (p != null) own(name) + ", " + minutesLeft(p, now) else stringResource(R.string.no_schedule_short), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp, start = 2.dp))
    }
}

/** A country or category with what's in it and how many channels it has. */
@Composable
fun PlaceRow(p: Place, country: Boolean, own: Map<String, String>, onClick: () -> Unit) {
    val names = p.inside.take(4).map { if (country) categoryName(it.key, own) else placeName(it.key) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp).heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (country) Flag(p.key)
            else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(categoryIcon(p.key)), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (country) placeName(p.key) else categoryName(p.key, own), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (names.isNotEmpty()) Text(names.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            val n = androidx.compose.ui.res.pluralStringResource(R.plurals.channels_n, p.count, p.count)
            Text(p.count.toString(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp).semantics { contentDescription = n })
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f)))
    }
}

/** Two or three choices of which one is always on: "Channels | Guide". */
@Composable
fun PillSwitch(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    CappedText(1.5f) {
        Row(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(4.dp)) {
            options.forEachIndexed { i, t ->
                val on = i == selected
                Box(
                    Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) cs.primary else Color.Transparent)
                        .clickable(role = Role.Tab) { onSelect(i) }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }.padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(t, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) cs.onPrimary else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** A round choice; [on]: chosen. */
@Composable
fun Pill(text: String, on: Boolean, modifier: Modifier = Modifier, icon: Int? = null, min: Dp = 40.dp, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme; val box = LocalBox.current; val fg = if (on) (if (box) cs.onSecondaryContainer else cs.onPrimary) else cs.onSurface
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (on) (if (box) cs.secondaryContainer else cs.primary) else if (box) cs.surfaceContainerLow else cs.surfaceContainerHighest).clickable(role = Role.Button, onClick = onClick).semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }
            .heightIn(min = min).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(painterResource(icon), null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The main button of a page. On a TV box yellow says where the remote is, so there it is as quiet as the others. */
@Composable
fun mainButton() = if (LocalBox.current) androidx.compose.material3.ButtonDefaults.filledTonalButtonColors() else androidx.compose.material3.ButtonDefaults.buttonColors()

/** One of the big named buttons under the picture. */
@Composable
fun RowScope.BigButton(icon: Int, label: String, on: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if (on) cs.primaryContainer else cs.surfaceContainerHigh).clickable(role = Role.Button, onClick = onClick).heightIn(min = 68.dp).padding(horizontal = 2.dp, vertical = 10.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        val fg = if (on) cs.onPrimaryContainer else cs.onSurface
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = fg); Spacer(Modifier.height(6.dp))
        CappedText(1.15f) { Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}

/** A row that can be wider than the screen: what is chosen comes to its middle, so its neighbours can be seen too. */
class ChosenInSight(val scroll: androidx.compose.foundation.ScrollState, /** for the chosen one */ val here: Modifier)

@Composable
fun chosenInSight(chosen: Any?): ChosenInSight {
    val scroll = androidx.compose.foundation.rememberScrollState(); var middle by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    LaunchedEffect(chosen, middle, scroll.maxValue, scroll.viewportSize) {
        if (middle < 0 || scroll.maxValue !in 1 until Int.MAX_VALUE) return@LaunchedEffect
        val from = if (rtl) scroll.maxValue + scroll.viewportSize - middle else middle
        scroll.animateScrollTo((from - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue))
    }
    return ChosenInSight(scroll, Modifier.onPlaced { c -> middle = (c.positionInParent().x + c.size.width / 2).toInt() })
}
