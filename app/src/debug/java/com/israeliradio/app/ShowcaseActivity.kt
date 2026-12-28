package com.israeliradio.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.israeliradio.app.songinfo.SongInfo
import com.israeliradio.app.songinfo.SongPerson
import com.israeliradio.app.ui.CoverAndPeople
import com.israeliradio.app.ui.CreditRow
import com.israeliradio.app.ui.Face
import com.israeliradio.app.ui.HostPictures
import com.israeliradio.app.ui.isLarge
import com.israeliradio.app.ui.PicturesChoice
import com.israeliradio.app.ui.PlayerLayout
import com.israeliradio.app.ui.PlayerRoom
import com.israeliradio.app.ui.SongCredits
import com.israeliradio.app.ui.SongTitle
import com.israeliradio.app.ui.roleText

/** Test builds only: the player's arrangements with invented people and drawn faces, in any screen size and text size. */
class ShowcaseActivity : ComponentActivity() {
    data class Show(val layout: PlayerLayout = PlayerLayout.ROW, val people: Int = 4, val he: Boolean = false, val text: Float = 1f, val width: Int = 390, val height: Int = 844, val look: String = "NIGHT", val searching: Boolean = false, val page: String = "player", val moving: com.israeliradio.app.ui.VisualizerStyle = com.israeliradio.app.ui.VisualizerStyle.BARS)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Page(show) }
    }

    @androidx.compose.runtime.Composable
    private fun Page(s: Show) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            // Any phone's size on this one's screen.
            val d = minOf(constraints.maxWidth / s.width.toFloat(), constraints.maxHeight / s.height.toFloat())
            CompositionLocalProvider(LocalDensity provides Density(d, s.text), LocalLayoutDirection provides if (s.he) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                com.israeliradio.app.ui.theme.OnAirTheme(look = s.look) { Box(Modifier.size(s.width.dp, s.height.dp).background(MaterialTheme.colorScheme.surface)) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) { if (s.page == "choice") Column(Modifier.padding(top = 60.dp).verticalScroll(rememberScrollState())) { PicturesChoice(s.layout, true, false) {} } else Player(s) } } }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Player(s: Show) = Column {
        val faces = FACES.take(9).let { l -> if (s.page == "host") l.takeLast(1) + l.take(s.people - 1).map { it.copy(host = true) } else if (s.people <= 0) emptyList() else (l.take(s.people - 1) + l.last()).take(s.people) }
            .mapIndexed { i, p -> Face((if (s.he) HE else EN)[FACES.indexOf(FACES.first { it.name == p.name })], roleText(p, s.he), face(i), p.host, p) }.let { l -> l.take(s.layout.places.coerceAtLeast(if (s.page == "host") 2 else 0)) }
        Column(Modifier.fillMaxWidth().padding(top = 44.dp, bottom = 10.dp).height(44.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("Harbor FM", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); Text(if (s.he) "תוכנית הבוקר" else "Morning show", style = MaterialTheme.typography.labelSmall) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val room = PlayerRoom(maxWidth, maxHeight, s.text, s.moving, file = false, years = true); val all = maxHeight; val d = LocalDensity.current
            val title: @androidx.compose.runtime.Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (s.page == "host") Text(if (s.he) "העיר בשמונה" else "The City at Eight", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    else { SongTitle(SongInfo("Noa Arbel", if (s.he) "סירות נייר" else "Paper Boats", year = 2019), s.he); Text(if (s.he) "נועה ארבל" else "Noa Arbel", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            val cover: @androidx.compose.runtime.Composable (androidx.compose.ui.unit.Dp, Boolean) -> Unit = { z, _ -> Box(Modifier.size(z).clip(RoundedCornerShape(28.dp)).background(Color(0xFFF4A259))) }
            val moving: @androidx.compose.runtime.Composable (androidx.compose.ui.unit.Dp) -> Unit = { h -> Column { Box(Modifier.padding(horizontal = 6.dp).fillMaxWidth().height(h).clip(RoundedCornerShape(20.dp)).background(Color(0xFF14122B))); if (s.moving.isLarge) Spacer(Modifier.height(42.dp)) } }
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.page == "host") { HostPictures(faces, room, s.he) {}; Spacer(Modifier.height(10.dp)); moving(com.israeliradio.app.ui.hostSizes(room, faces.size).moving); Spacer(Modifier.height(8.dp)); title(); Spacer(Modifier.height(12.dp)) }
                else CoverAndPeople(s.layout, room, faces, s.searching, s.he, cover = cover, moving = moving, title = title) {}
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).onGloballyPositioned { below = with(d) { (all - (it.positionInParent().y + it.size.height).toDp()).value } }, contentAlignment = Alignment.CenterStart) { Text(if (s.he) "  שיר    מילים    תובנות    לוח" else "  Song    Lyrics    Insights    Schedule", maxLines = 1) }
                Box(Modifier.padding(horizontal = 20.dp)) { SongCredits(if (s.he) listOf(CreditRow("אלבום", emptyList(), "נמל קטן", true), CreditRow("כותבים נוספים", listOf(SongPerson("תום גליל")))) else listOf(CreditRow("Album", emptyList(), "Small Harbor", true), CreditRow("Other writers", listOf(SongPerson("Tom Galil")))), s.he, true, true, {}, {}) }
            }
        }
        Box(Modifier.fillMaxWidth().height(66.dp).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) { Buttons() }
        Box(Modifier.fillMaxWidth().height(64.dp).background(MaterialTheme.colorScheme.surfaceContainer))
    }

    @androidx.compose.runtime.Composable
    private fun Buttons() = androidx.compose.foundation.layout.Row(Modifier.padding(8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { for (z in listOf(48, 60, 48)) Box(Modifier.size(z.dp).clip(CircleShape).background(if (z == 60) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .55f))) }

    companion object {
        var show by mutableStateOf(Show())
        /** How far above the end of the page the tabs end (negative: they don't fit). */
        @Volatile var below = 0f
        private val EN = listOf("Noa Arbel", "Kyrre Gørvell-Dahll", "Dan Peretz", "Lior Katz", "Tom Galil", "Eitan Barzilay", "Mia Holm", "Ada Quist", "Yael Stern")
        private val HE = listOf("נועה ארבל", "יונתן בן-אבו הולצמן", "דן פרץ", "ליאור כץ", "תום גליל", "איתן ברזילי", "מיה הולם", "עדה קוויסט", "יעל שטרן")
        private val FACES = EN.mapIndexed { i, n -> SongPerson(n, performer = i == 0, words = i <= 1, music = i == 2 || i == 0, writer = i > 2, host = i == 8, info = com.israeliradio.app.songinfo.PersonInfo(n, found = true, isGroup = i == 0, active = i == 0, born = listOf("1998", "1959-06-24", "1932-02-26")[i % 3], died = if (i == 2) "2003-09-12" else null)) }
        private val COLORS = intArrayOf(0xFFC75D7B.toInt(), 0xFF5A8F7B.toInt(), 0xFF3F7CB5.toInt(), 0xFF8E6BB0.toInt())
        private val drawn = HashMap<Int, Bitmap>()
        private fun face(i: Int): Bitmap = drawn.getOrPut(i) { Bitmap.createBitmap(300, 380, Bitmap.Config.ARGB_8888).also { b -> val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
            c.drawColor(COLORS[i % 4]); p.color = 0xFF3A2430.toInt(); c.drawOval(75f, 60f, 225f, 270f, p); p.color = 0xFFF2C09A.toInt(); c.drawOval(95f, 85f, 205f, 235f, p); p.color = 0xFFF2F0E0.toInt(); c.drawOval(30f, 260f, 270f, 520f, p)
            p.color = 0xFF222222.toInt(); c.drawCircle(130f, 150f, 8f, p); c.drawCircle(170f, 150f, 8f, p) } }
    }
}
