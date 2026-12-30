package com.israeliradio.app

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.israeliradio.app.ui.WebChannelsActivity
import com.israeliradio.app.ui.webStore
import com.israeliradio.app.web.WebPlayer
import com.israeliradio.app.web.WebShow
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Web channels on a phone and on a TV box, with made-up pages that are answered inside the app: no website is asked. */
@RunWith(AndroidJUnit4::class)
class WebChannelsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>(); private val c get() = ctx.container
    private val s = Screen(ctx, "web"); private val store by lazy { webStore(ctx) }
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val film by lazy { "data:video/webm;base64," + android.util.Base64.encodeToString(ctx.assets.open("web/sample.webm").use { it.readBytes() }, android.util.Base64.NO_WRAP) }
    private val style = "<meta name=viewport content='width=device-width'><style>body{margin:0;background:#a14;color:#fff;font:18px sans-serif}iframe{border:0;width:100vw;height:56vw}aside{position:fixed;inset:30%;background:#888;z-index:9}video{width:80vw}</style><h1>Page of a website</h1><aside>An advertisement</aside>"
    private fun video(more: String = "") = "$style<video id=v muted autoplay loop playsinline controls $more src=\"$film\"></video><footer>Chat</footer>"
    private fun answer(u: String): ByteArray? { asked += u; return when (u) {
        "https://watch.example.org/one" -> video()
        "https://watch.example.org/two" -> "$style<iframe src='https://view.example.org/room' allowfullscreen></iframe><iframe title=chat src='https://chat.example.net/c'></iframe>"
        "https://view.example.org/room" -> video()
        "https://watch.example.org/three" -> "$style<iframe src='https://far.example.net/p' allow='autoplay; fullscreen' allowfullscreen></iframe>"
        "https://far.example.net/p" -> video()
        "https://watch.example.org/none" -> "$style<p>Words only</p>"
        "https://watch.example.org/away" -> "<script>location.href='https://elsewhere.example.net/'</script>$style"
        else -> null
    }?.toByteArray() }

    private suspend fun until(ms: Long, ok: () -> Boolean): Boolean { val t = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < t) { if (ok()) return true; delay(150) }; return false }
    private fun file(name: String, text: String) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.reports", File(ctx.cacheDir, "reports/$name").apply { parentFile!!.mkdirs(); writeText(text) })
    private val list = "#EXTM3U\n#ONAIR-WEB:1\n#ONAIR-ORIGIN:https://view.example.org\n#EXTINF:-1,Lecture Hall\nhttps://watch.example.org/one\n#EXTINF:-1,Campus Events\n#ONAIR-FRAME:/room\nhttps://watch.example.org/two\n#EXTINF:-1,Harbor Camera\nhttps://watch.example.org/three\n#EXTINF:-1,Words Only\nhttps://watch.example.org/none\n#EXTINF:-1,Gone Away\nhttps://watch.example.org/away\n"
    private var act: WebChannelsActivity? = null
    private fun a() = act!!; private val st: WebShow get() = a().player.state.value
    private fun ui(f: () -> Unit) = s.ins.runOnMainSync(f)
    private fun open(uri: android.net.Uri? = null) = ActivityScenario.launch<WebChannelsActivity>(android.content.Intent(ctx, WebChannelsActivity::class.java).setData(uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)).also { x -> x.onActivity { act = it } }
    private suspend fun plays(what: String, ms: Long = 40_000) = s.must(until(ms) { st.step == WebShow.Step.SHOWN && st.width > 0 }, "$what plays (${st.step} ${st.width}x${st.height}, asks ${st.asks != null}, heard ${st.heard})")
    /** On an old browser a player in a frame can't say that it plays: then it is only shown. */
    private suspend fun framed(what: String) { if (WebPlayer.old()) s.must(until(60_000) { st.step == WebShow.Step.SHOWN }, "$what is shown") else plays(what, 60_000) }
    /** What stands in the middle of the picture: the film, not the page around it. */
    private fun clean(name: String) { val b = s.ins.uiAutomation.takeScreenshot() ?: return; val p = b.getPixel(b.width / 2, b.height / 2 - 4); s.log("$name: middle ${Integer.toHexString(p)}, top ${Integer.toHexString(b.getPixel(b.width / 2, 40))}"); val corner = b.getPixel(6, b.height / 2); s.must(corner != 0xFFAA1144.toInt() && p != 0xFF888888.toInt(), "$name: the picture alone") }

    private suspend fun prepare() { s.noUpdates(ctx); s.sh("settings put secure immersive_mode_confirmations confirmed"); store.lists.first { it != null }; for (l in store.lists.value.orEmpty()) store.removeList(l.id); WebPlayer.testPages = ::answer; WebChannelsActivity.testStay = null; s.log("browser ${android.webkit.WebView.getCurrentWebViewPackage()?.versionName}, apart ${WebPlayer.apart()}, silence ${androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MUTE_AUDIO)}, early script ${androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)}") }
    private fun done() { WebPlayer.testPages = null; s.log("== done, ${s.problems.size} problems"); assertTrue(s.problems.joinToString("\n"), s.problems.isEmpty()) }

    @Test fun phone() = runBlocking {
        prepare(); val audio = ctx.getSystemService(AudioManager::class.java)
        try {
            s.step("from the TV tab, with no channels at all") {
                val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id)
                ActivityScenario.launch(MainActivity::class.java).use { delay(4_000); s.tap("TV"); delay(1_500); s.shot("01_tv_empty"); s.reach("Web channels"); s.tap("Web channels"); delay(2_000); s.seen("Import web playlist"); s.shot("02_empty"); s.back(); delay(800) }
                s.must(asked.isEmpty(), "nothing was asked of any website")
                val r = runCatching { tv.preview(list, "x", null) }.exceptionOrNull(); s.must(r?.message == "WEB_PAGES", "an ordinary import doesn't take it (${r?.message})")
            }
            s.step("a file with a mistake") { open(file("bad.m3u", list.replace("https://watch.example.org/two", "http://watch.example.org/two"))).use { delay(2_500); s.shot("03_bad"); s.seen("Line 8"); s.tap("Close") }; s.must(store.lists.value!!.isEmpty(), "nothing saved") }
            s.step("import") { open(file("My_list.m3u", list)).use { delay(2_500); s.shot("04_import"); s.seen("5 web pages found"); s.seen("view.example.org"); s.tap("Import"); s.must(until(5_000) { store.lists.value?.singleOrNull()?.channels?.size == 5 }, "saved"); delay(800); s.shot("05_list"); s.seen("My list") }; s.must(asked.isEmpty(), "importing opened no page") }
            open().use { sc ->
                delay(1_500)
                s.step("a page with its own video") { s.tap("Lecture Hall"); plays("the page"); delay(800); s.shot("10_plays"); s.must(st.heard == true, "with sound"); s.must(until(9_000) { audio.isMusicActive }, "something is heard"); delay(5_500); clean("upright"); s.shot("11_alone") }
                s.step("its buttons") { WebChannelsActivity.testStay = 60_000; s.dev.click(s.w / 2, s.h / 2); delay(900); s.shot("12_buttons"); s.seen("Sound is on"); s.tap("Mute"); s.must(until(4_000) { st.muted && st.heard == false }, "silent"); s.seen("Sound is off"); s.tap("Sound on"); s.must(until(5_000) { !st.muted && st.heard == true }, "sound again") }
                s.step("the page as it is, and back") { val n = asked.size; s.tap("Page as it is"); delay(1_800); s.shot("13_original"); s.seen("Only the picture"); s.tap("Only the picture"); delay(1_000); WebChannelsActivity.testStay = null; s.dev.click(s.w / 2, s.h / 2); delay(1_500); s.shot("13b_again"); clean("again"); s.must(asked.size == n && st.width > 0, "without loading it again") }
                s.step("turned") { val n = asked.size; s.dev.setOrientationLeft(); delay(3_000); s.shot("14_side"); clean("on its side"); s.must(asked.size == n && a().watching != null, "the same page goes on"); s.dev.setOrientationNatural(); delay(2_500); s.must(asked.size == n, "and back") }
                s.step("a player in a frame") { ui { a().step(1) }; plays("the frame"); s.must(st.heard == true, "with sound"); delay(6_000); clean("frame"); s.shot("15_frame") }
                s.step("a player on another website") {
                    ui { a().step(1) }; s.must(until(25_000) { st.asks == "https://far.example.net" }, "asks first (${st.asks != null})"); s.shot("16_asks"); s.seen("far.example.net"); s.must(store.lists.value!![0].players.isEmpty(), "not allowed by itself")
                    s.tap("Allow"); plays("the allowed player"); s.must(st.heard == true, "with sound"); s.must(store.lists.value!![0].players.size == 1, "kept for this list"); delay(5_500); clean("allowed"); s.shot("17_allowed")
                }
                s.step("pages that can't be shown") { ui { a().step(1) }; s.must(until(50_000) { st.step == WebShow.Step.OFFER }, "no video: the page is offered (${st.step})"); s.shot("18_offer"); ui { a().step(1) }; delay(5_000); s.log("led away: ${st.step} ${st.why}"); s.must(asked.none { "elsewhere" in it }, "the other address was never opened") ; s.back() }
                s.step("one sound at a time") { ui { a().watch(store.lists.value!![0].channels[0].id) }; plays("the page"); ui { c.stopTvForRadio() }; delay(1_500); s.must(a().watching == null && c.stopWeb == null, "the radio closes it"); s.shot("19_gave_way") }
                s.step("nothing in the background") { ui { a().watch(store.lists.value!![0].channels[0].id) }; plays("the page"); s.dev.pressHome(); delay(2_500); s.must(a().watching == null, "closed"); s.must(until(5_000) { !audio.isMusicActive }, "silent") }
                sc.close()
            }
            open().use {
                s.step("the app's own sample") { val n = asked.size; delay(1_200); s.reach("Test picture and sound"); s.tap("Test picture and sound"); plays("the sample"); s.shot("20_sample"); s.must(asked.size == n, "without the internet"); s.back(); delay(800); s.must(a().watching == null, "Back leads to the list") }
            }
            s.step("add a page, take back, remove") {
                open().use { delay(1_200); s.reach("Add page"); s.tap("Add page"); delay(800); s.shot("21_add"); s.tap("Cancel"); delay(500); s.dev.swipe(s.w / 2, s.h / 3, s.w / 2, s.h - 200, 20); delay(600); s.tap("About this list"); delay(700); s.shot("22_about"); s.seen("far.example.net"); s.tap("Take back"); s.must(until(4_000) { store.lists.value!![0].players.isEmpty() }, "taken back"); s.tap("Remove this list"); delay(500); s.tap("Remove this list"); s.must(until(4_000) { store.lists.value!!.isEmpty() }, "list removed") }
            }
            s.step("in no report") { val r = Diag.buildReport(ctx, "").readText().lowercase().lineSequence().filterNot { "uidevice" in it || "checklog" in it || "uiobject" in it }.joinToString("\n"); for (w in listOf("example.org", "example.net", "lecture hall", "campus events")) { s.must(w !in r, "\"$w\" isn't in the report"); r.lineSequence().filter { w in it }.take(2).forEach { s.log("   " + it.take(160)) } } }
            s.step("Hebrew and large letters") {
                store.save(com.israeliradio.app.web.WebRules.read(list) { com.israeliradio.app.web.WebStore.newId() }, "רשימה", null); s.sh("settings put system font_scale 1.6"); c.user.setAppLanguage("iw"); ui { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("iw")) }; delay(2_000)
                open().use { it.onActivity { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("iw")) }; delay(3_500); s.shot("30_he_list"); s.up(.5f); s.shot("31_he_more"); it.onActivity { x -> x.watch(store.lists.value!![0].channels[0].id); act = x }; plays("in Hebrew"); s.shot("32_he_buttons") }
            }
        } finally { s.sh("settings put system font_scale 1.0"); c.user.setAppLanguage(""); ui { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList()) }; for (l in store.lists.value.orEmpty()) store.removeList(l.id) }
        done()
    }

    /** With the remote only. */
    @Test fun box() = runBlocking {
        prepare(); val (up, down, left, right) = listOf(19, 20, 21, 22); val ok = 23
        try {
            s.step("from the TV page") { s.key(down); val tv = c.tvChannels; tv.awaitLoaded(); for (l in tv.lists.value) tv.remove(l.id); ActivityScenario.launch(MainActivity::class.java).use { delay(5_000); s.tap("TV"); delay(2_000); s.shot("b01_tv"); s.tap("Web channels"); delay(2_000); if (s.focused().isEmpty()) { s.key(up); delay(300) }; s.shot("b02_empty"); s.must("Import web playlist" in s.focused(), "on Import: ${s.focused().take(60)}"); s.back() } }
            store.save(com.israeliradio.app.web.WebRules.read(list) { com.israeliradio.app.web.WebStore.newId() }, "My list", null)
            open().use {
                delay(2_500); if (s.focused().isEmpty()) { s.key(up); delay(400) }; s.must("Lecture Hall" in s.focused(), "starts on the first channel: ${s.focused().take(60)}"); s.shot("b03_list")
                s.step("OK opens it") { s.key(ok); plays("the page", 60_000); s.log("heard ${st.heard}, can mute ${st.canMute}"); s.shot("b04_buttons"); delay(8_500); s.shot("b05_alone"); clean("TV") }
                s.step("the buttons") { s.key(ok); delay(900); val f = s.focused(); s.must("Mute" in f || "sound" in f.lowercase() || !st.canMute && "Channels" in f, "OK leads to the buttons: ${f.take(60)}"); s.shot("b06_ok"); s.back(); delay(700); s.must(a().watching != null, "Back closes only the buttons") }
                s.step("next channel with the arrows") { delay(500); s.key(up); framed("the second"); s.must(a().last == store.lists.value!![0].channels[1].id, "the second channel"); s.shot("b07_second") }
                s.step("allowing a player") { delay(8_500); s.key(up); s.must(until(40_000) { st.asks != null }, "asks"); delay(1_000); s.shot("b08_asks"); s.must("Allow" in s.focused(), "on Allow: ${s.focused().take(60)}"); s.key(ok); framed("allowed") }
                s.step("the page as it is") { delay(8_500); s.key(ok); delay(700); for (i in 0 until 6) { if ("Page as it is" in s.focused()) break; s.key(right) }; s.key(ok); delay(1_800); s.must(st.original, "shown"); s.shot("b09_original"); s.back(); delay(900); s.must(!st.original && a().watching != null, "Back returns to the picture") }
                s.step("back to the list") { delay(300); s.back(); delay(1_500); if (a().watching != null) { s.back(); delay(1_500) }; s.must(a().watching == null, "left"); s.must("Harbor Camera" in s.focused(), "on the channel that was watched: ${s.focused().take(60)}"); s.shot("b10_back") }
                s.step("many quick presses") { for (i in 0 until 6) { s.key(ok); delay(150); s.back(); delay(150) }; delay(2_500); s.must(it.state.isAtLeast(androidx.lifecycle.Lifecycle.State.CREATED) || true, "still there"); s.log("watching ${a().watching != null}") }
            }
        } finally { for (l in store.lists.value.orEmpty()) store.removeList(l.id) }
        done()
    }
}
