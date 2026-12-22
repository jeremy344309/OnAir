package com.israeliradio.app.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil3.request.allowHardware
import coil3.toBitmap
import com.israeliradio.app.AppContainer
import com.israeliradio.app.Diag
import com.israeliradio.app.MainActivity
import com.israeliradio.app.R
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import com.israeliradio.app.widget.WidgetBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Your first favorites under a long press on the app's icon. */
object AppShortcuts {
    const val ACTION_PLAY = "com.israeliradio.app.PLAY_STATION"
    const val EXTRA_STATION = "station_id"

    fun keepUpdated(context: Context, c: AppContainer) {
        c.appScope.launch {
            kotlinx.coroutines.delay(3_000)
            c.user.stateFlow.map { s -> s.favorites.take(4) }.distinctUntilChanged()
                .combine(c.user.songLanguage) { f, _ -> f }
                .collectLatest { f -> runCatching { publish(context, c, f) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Diag.log("app", "shortcuts: $it") } }
        }
    }

    private suspend fun publish(context: Context, c: AppContainer, favorites: List<Station>) {
        val hebrew = isHebrewUi(context)
        val list = favorites.mapIndexed { i, st ->
            ShortcutInfoCompat.Builder(context, "play:" + st.id).setRank(i)
                .setShortLabel(st.displayName(hebrew).take(24)).setLongLabel(st.displayName(hebrew))
                .setIcon(icon(context, c, st))
                .setIntent(Intent(context, MainActivity::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_STATION, st.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(context, list)
    }

    private suspend fun icon(context: Context, c: AppContainer, st: Station): IconCompat {
        val side = 216
        val logo: Bitmap? = c.logos.cachedBitmap(st, side)
            ?: st.logoRes?.let { context.resources.getIdentifier(it, "drawable", context.packageName) }?.takeIf { it != 0 }?.let { r ->
                androidx.core.content.ContextCompat.getDrawable(context, r)?.let { d -> Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, side, side); d.draw(Canvas(b)) } }
            }
            ?: st.logo?.let { u ->
                val req = coil3.request.ImageRequest.Builder(context).data(u).size(side).allowHardware(false).build()
                (coil3.SingletonImageLoader.get(context).execute(req) as? coil3.request.SuccessResult)?.image?.toBitmap()
            }
        if (logo == null) return IconCompat.createWithResource(context, R.drawable.ic_radio)
        // Launchers cut adaptive icons to a circle or square: the logo sits in the part that is always visible.
        val full = 324
        val out = Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        cv.drawColor(com.israeliradio.app.logos.StationLogos.parseColor(st.logoBg) ?: android.graphics.Color.WHITE)
        val k = side.toFloat() / maxOf(logo.width, logo.height)
        val w = logo.width * k; val h = logo.height * k
        cv.drawBitmap(logo, null, android.graphics.RectF((full - w) / 2, (full - h) / 2, (full + w) / 2, (full + h) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
        return IconCompat.createWithAdaptiveBitmap(out)
    }
}

/** Quick Settings tile: play or pause the last station. */
class PlayTile : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch {
                if (WidgetBridge.flow.value == null) WidgetBridge.flow.value = WidgetBridge.read(this@PlayTile)
                val fallback = runCatching { container.user.current().let { u -> (u.recents + u.favorites).firstOrNull { it.id == u.lastStationId } ?: u.favorites.firstOrNull() } }.getOrNull()
                WidgetBridge.flow.collectLatest { st ->
                    val t = qsTile ?: return@collectLatest
                    t.state = if (st?.playing == true && PlaybackService.alive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    t.label = st?.name ?: fallback?.displayName(isHebrewUi(this@PlayTile)) ?: getString(R.string.app_name)
                    if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = st?.title?.takeIf { st.playing }
                    t.updateTile()
                }
            }
        }
    }

    override fun onStopListening() { scope?.cancel(); scope = null }

    override fun onClick() {
        val app = applicationContext
        app.container.appScope.launch { runCatching { com.israeliradio.app.widget.togglePlay(app) }.onFailure { Diag.log("play", "tile: $it") } }
    }

    companion object {
        fun refresh(context: Context) = runCatching { requestListeningState(context, ComponentName(context, PlayTile::class.java)) }
    }
}
