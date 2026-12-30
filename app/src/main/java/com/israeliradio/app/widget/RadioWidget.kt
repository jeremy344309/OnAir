package com.israeliradio.app.widget

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.israeliradio.app.MainActivity
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.playback.PlaybackService
import com.israeliradio.app.playback.isHebrewUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Shared state between the player service and the home-screen widget. */
object WidgetBridge {
    private const val PREFS = "widget_state"
    private var lastKey: String? = null
    /** The latest state, watched by a widget that is on screen (changes show at once, not after Glance's session ends). */
    val flow = kotlinx.coroutines.flow.MutableStateFlow<State?>(null)

    fun publish(context: Context, stationId: String?, name: String?, title: String?, playing: Boolean) {
        val key = "$stationId|$name|$title|$playing"
        // (A test of the device isn't what you listen to.)
        if (key == lastKey || com.israeliradio.app.data.Quiet.on) return
        lastKey = key
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("id", stationId).putString("name", name).putString("title", title).putBoolean("playing", playing)
            .apply()
        flow.value = State(stationId, name, title, playing)
        val app = context.applicationContext
        app.container.appScope.launch { runCatching { RadioWidget().updateAll(app) } }
        com.israeliradio.app.playback.PlayTile.refresh(app)
    }

    data class State(val id: String?, val name: String?, val title: String?, val playing: Boolean)

    fun read(context: Context): State {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return State(p.getString("id", null), p.getString("name", null), p.getString("title", null), p.getBoolean("playing", false))
    }
}

class RadioWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(appContext: Context, id: GlanceId) {
        // The app's own language for the widget's texts (Android 8–12).
        val context = com.israeliradio.app.playback.AppLanguage.wrap(appContext)
        val c = context.container
        val state = WidgetBridge.flow.value ?: WidgetBridge.read(context).also { WidgetBridge.flow.value = it }
        val user = c.user.current()
        val favorites = user.favorites.take(5)
        val hebrew = isHebrewUi(context)
        val current = state.id?.let { c.registry[it] } ?: user.lastStationId?.let { c.registry[it] }
        // Official logos (saved on the phone) as small bitmaps; bundled tiles otherwise.
        val stations = (favorites + listOfNotNull(current)).distinctBy { it.id }
        stations.forEach { st -> runCatching { withTimeoutOrNull(4_000) { c.logos.ensure(st) } } }
        val logos: Map<String, ImageProvider> = stations.associate { st ->
            st.id to (c.logos.cachedBitmap(st, 128)?.let { ImageProvider(it) } ?: logoProvider(context, st))
        }
        provideContent {
            val live = WidgetBridge.flow.collectAsState().value ?: state
            val now = live.id?.let { c.registry[it] } ?: current
            GlanceTheme {
                WidgetContent(context, live, now, favorites, hebrew, logos)
            }
        }
    }
}

private fun logoProvider(context: Context, st: Station?): ImageProvider {
    val res = st?.logoRes?.let { context.resources.getIdentifier(it, "drawable", context.packageName) } ?: 0
    return ImageProvider(if (res != 0) res else R.drawable.logo_generic)
}

@Composable
private fun WidgetContent(
    context: Context,
    state: WidgetBridge.State,
    current: Station?,
    favorites: List<Station>,
    hebrew: Boolean,
    logos: Map<String, ImageProvider>,
) {
    val stationName = state.name ?: current?.displayName(hebrew) ?: context.getString(R.string.app_name)
    Column(
        modifier = GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp).padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = current?.let { logos[it.id] } ?: logoProvider(context, current),
                contentDescription = null,
                modifier = GlanceModifier.size(44.dp).cornerRadius(10.dp),
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    stationName,
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                )
                val sub = state.title ?: context.getString(if (state.playing) R.string.live else R.string.tap_to_play)
                Text(sub, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
            }
            Box(
                modifier = GlanceModifier.size(48.dp).cornerRadius(24.dp).background(GlanceTheme.colors.primary)
                    .clickable(actionRunCallback<TogglePlayAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = context.getString(if (state.playing) R.string.pause else R.string.play),
                    modifier = GlanceModifier.size(28.dp),
                    colorFilter = androidx.glance.ColorFilter.tint(GlanceTheme.colors.onPrimary),
                )
            }
        }
        if (favorites.isNotEmpty()) {
            Spacer(GlanceModifier.height(10.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                favorites.forEachIndexed { i, st ->
                    if (i > 0) Spacer(GlanceModifier.width(8.dp))
                    Image(
                        provider = logos[st.id] ?: logoProvider(context, st),
                        contentDescription = st.displayName(hebrew),
                        modifier = GlanceModifier.size(44.dp).cornerRadius(10.dp)
                            .clickable(actionRunCallback<PlayStationAction>(actionParametersOf(STATION_KEY to st.id))),
                    )
                }
            }
        }
    }
}

private val STATION_KEY = ActionParameters.Key<String>("station_id")

/**
 * Runs [block] on a player connection, then keeps the connection until playback has really started
 * (or paused): releasing it too early lets Android close the player before a slow station starts.
 */
private suspend fun withController(context: Context, block: (MediaController) -> Unit) = withContext(Dispatchers.Main) {
    val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
    val controller = withTimeout(8_000) { MediaController.Builder(context, token).buildAsync().await() }
    try {
        block(controller)
        withTimeoutOrNull(12_000) {
            while (true) {
                val settled = if (controller.playWhenReady) controller.isPlaying || controller.playerError != null else true
                if (settled) break
                delay(250)
            }
        }
        delay(300)
    } finally {
        controller.release()
    }
}

class PlayStationAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[STATION_KEY] ?: return
        withController(context) { c ->
            c.setMediaItem(MediaItem.Builder().setMediaId(id).build())
            c.prepare()
            c.play()
        }
    }
}

class TogglePlayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = togglePlay(context)
}

/** Plays the last station, or pauses (widget and Quick Settings tile). */
suspend fun togglePlay(context: Context) {
        val state = WidgetBridge.read(context)
        val lastId = state.id ?: context.container.user.current().let { it.lastStationId ?: it.favorites.firstOrNull()?.id }
        withController(context) { c ->
            // (A TV channel is in the radio's place in the car: this button means the radio.)
            val tv = context.container.tvHasThePlayer(); if (tv) context.container.stopTvForRadio()
            when {
                tv && lastId != null -> { c.setMediaItem(MediaItem.Builder().setMediaId(lastId).build()); c.prepare(); c.play() }
                c.isPlaying || c.playWhenReady -> c.pause()
                c.mediaItemCount > 0 -> { c.prepare(); c.play() }
                lastId != null -> { c.setMediaItem(MediaItem.Builder().setMediaId(lastId).build()); c.prepare(); c.play() }
            }
        }
}

class RadioWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RadioWidget()
}
