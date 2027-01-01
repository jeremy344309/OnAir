package com.israeliradio.app.tv

import com.israeliradio.app.songinfo.hasHebrew
import kotlinx.serialization.Serializable

/** One link of a channel. Links can hold private keys: they are never logged or shown. */
@Serializable
data class TvSource(
    val url: String,
    /** What sets this link apart, when the list says ("with subtitles"). */
    val name: String? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** A different version of the channel (burnt-in subtitles): used by itself only when nothing else works. */
    val special: Boolean = false,
    /** What the list says about its picture, in lines (1080); null: nothing. */
    val quality: Int? = null,
    /** The link is a web page: its website's own player shows the channel. Null: an ordinary broadcast. */
    val web: com.israeliradio.app.web.WebPage? = null,
    /** The address as the list has it, when another one is opened: what is remembered about the link hangs on this one. */
    val listed: String? = null,
) {
    override fun toString() = "TvSource(…)"
}

/** One entry of a playlist file, as read. */
data class RawChannel(
    val name: String, val url: String, val guideId: String?, val number: Int?, val logo: String?, val group: String?,
    val userAgent: String? = null, val referrer: String? = null,
    /** What the list says about the channel's country and language, as written there. */
    val country: String? = null, val language: String? = null,
    /** Lines of the picture, when the list says. */
    val quality: Int? = null,
    /** The address is a web page. */
    val web: com.israeliradio.app.web.WebPage? = null,
) {
    override fun toString() = "RawChannel($number)"
}

/** A playlist as read: its channels, the guide links it names, and how many lines couldn't be used. */
class RawList(val channels: List<RawChannel>, val guides: List<String>, val skipped: Int, /** the numbers of those lines */ val badLines: List<Int> = emptyList())

@Serializable
data class TvChannel(
    /** Stays the same when the list is updated or added again. */
    val id: String,
    val number: Int? = null,
    /** The name as the list gives it, often "English | עברית". */
    val name: String,
    val guideId: String? = null,
    val logo: String? = null,
    val group: String = "",
    val sources: List<TvSource> = emptyList(),
    /** A backup entry that was attached to its main channel (shown only when asked for). */
    val backupOf: String? = null,
    /** Two letters ("IL"), [TvPlaces.INTERNATIONAL], or null when nobody says. */
    val country: String? = null,
    /** One of [TvPlaces.CATEGORIES], or the list's own word. */
    val category: String? = null,
    /** A part of the category ("Soccer"). */
    val sub: String? = null,
    /** Two-letter languages of the sound, the main one first. */
    val languages: List<String> = emptyList(),
    /** Another picture of the channel, for when the list has none or its own is gone. */
    val logo2: String? = null,
) {
    override fun toString() = "TvChannel($id)"
    // (A country before the name isn't a name.)
    private val sides: List<String> get() = if ('|' !in name) listOf(name.trim()).filter { it.isNotEmpty() } else CountryPrefix.of(name).second
    /** The name in the app's language, when the list has both. */
    fun displayName(hebrew: Boolean): String = sides.firstOrNull { hasHebrew(it) == hebrew } ?: sides.firstOrNull() ?: name
    val names: List<String> get() = sides.ifEmpty { listOf(name) }
    /** Every link of it is a web page. */
    val isWeb: Boolean get() = sources.isNotEmpty() && sources.all { it.web != null }
    /** Every link of it is a video on YouTube: it opens in YouTube. */
    val isVideo: Boolean get() = sources.isNotEmpty() && sources.all { it.web != null && com.israeliradio.app.web.YouTubeLink.of(it.url) != null }
}

/** A playlist you added: from a file ([url] null) or a link. */
@Serializable
data class TvList(
    val id: String,
    val name: String,
    val url: String? = null,
    val updatedAt: Long = 0,
    val channels: List<TvChannel> = emptyList(),
    val guides: List<String> = emptyList(),
    /** Guide links taken over from lists that were removed: a new copy of this list doesn't have them. */
    val kept: List<String> = emptyList(),
    /** A locked list: what opens its next copy ([ListLock.keyOf]). */
    val lock: String? = null,
    /** What its text was ([M3uReader.hash]): the same again is nothing new. */
    val print: String? = null,
) {
    override fun toString() = "TvList(${channels.size})"
}

@Serializable
data class TvLists(
    val lists: List<TvList> = emptyList(),
    /** 0: from before 2.2, when ids were worked out at each start and channels had no country. */
    val version: Int = 0,
) {
    override fun toString() = "TvLists(${lists.size})"
    companion object { const val NOW = 2 }
}

enum class PictureSize { FIT, FILL, STRETCH }

/** A link's stand-in for remembering things about it: it stays the same when the list's order changes, and the link can't be read out of it. */
fun linkKey(s: TvSource): String = M3uReader.hash(s.listed ?: s.url)

/** What is remembered for one channel. */
@Serializable
data class ChannelMemory(
    val audio: String? = null,
    /** Subtitle language, "" = chosen off, null = never chosen. */
    val subtitles: String? = null,
    val size: PictureSize = PictureSize.FIT,
    /** Picture height really seen last time (1080, 720 …). */
    val seenHeight: Int? = null,
    /** The same for each of its links, by [linkKey] (never the link itself). */
    val seenBy: Map<String, Int> = emptyMap(),
    /** The version of the sound picked by hand ([SoundVersion.key]). */
    val sound: String? = null,
    /** The link picked by hand, by [linkKey]. */
    val link: String? = null,
    /** The guide channel picked by hand ("" = none). */
    val guideId: String? = null,
    /** Your own word on where the channel belongs, over the list's. */
    val country: String? = null,
    val category: String? = null,
    val language: String? = null,
    /** How much later its sound comes, in milliseconds ([SoundSync]). */
    val delay: Int? = null,
)

/** The languages and kinds of channels to show. Empty: everything. */
@Serializable
data class TvFilter(val languages: Set<String> = emptySet(), val scheduled: Boolean = false, val answering: Boolean = false, /** the least picture height wanted ([TvQuality.HD] …), 0: any */ val picture: Int = 0, /** only broadcasts (false), only web pages (true); null: both */ val web: Boolean? = null) {
    val active: Boolean get() = languages.isNotEmpty() || scheduled || answering || picture > 0 || web != null
}

/** Everything about TV that you chose. Holds no links, so it can go into a backup file. */
@Serializable
data class TvPrefs(
    val favorites: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val order: List<String> = emptyList(),
    /** How the channels are put in order. Null: never chosen ([sorting]). */
    val sort: TvSort? = null,
    val groupNames: Map<String, String> = emptyMap(),
    val channels: Map<String, ChannelMemory> = emptyMap(),
    val last: String? = null,
    val startOnLast: Boolean = false,
    val showBackups: Boolean = false,
    val matchRefresh: Boolean = false,
    val guideOnMobile: Boolean = false,
    /** Mini window by itself when you leave the app while watching. */
    val autoPip: Boolean = true,
    /** The screen goes off while you watch: the sound goes on, and the picture is back when you are. */
    val screenOffSound: Boolean = true,
    /** Pictures of what is on in the channel lists. */
    val thumbnails: Boolean = true,
    val filter: TvFilter = TvFilter(),
    /** The channels are listed by category (false: by country). */
    val byCategory: Boolean = false,
    /** What the guide shows (null: every country, every category). */
    val guideCountry: String? = null,
    val guideCategory: String? = null,
    /** One sport ([Sports.KINDS]) when the category is sports. */
    val guideSport: String? = null,
    /** The guide as a grid with time across, instead of a list of what is on and what comes next. */
    val guideTimeline: Boolean = false,
    /** Guides show Israel's time instead of the phone's. */
    val israelTime: Boolean = false,
    /**
     * When the channels were last checked, and those that didn't answer on any link. Pages read them
     * from [LinkBook]; what is stored here is from before 2.5.
     */
    val checkedAt: Long = 0,
    val silent: Set<String> = emptySet(),
    val checkedCount: Int = 0,
    /** Hours to shift each guide's times by (guide link's hash → hours). */
    val guideShift: Map<String, Int> = emptyMap(),
    /** The lists go into Android's own backup, so they are there again after a new installation. Null: never asked. */
    val keepLists: Boolean? = null,
    /** How many lists there were: Android's backup brings this back even when it hasn't the lists themselves. */
    val listCount: Int = 0,
    /** Lists from a link are looked at once a day, and a newer copy takes the place of the old one. */
    val listsByThemselves: Boolean = true,
    val listsLookedAt: Long = 0,
) {
    /** The order in use: an order made by hand before there was a choice stays. */
    val sorting: TvSort get() = sort ?: if (order.isNotEmpty()) TvSort.OWN else TvSort.NUMBER
    /** 2.4 took a check that Android had cut off for an answer: when more than half "didn't answer", nothing is known. */
    fun withoutBadCheck(silentShown: Int = silent.size): TvPrefs =
        if (silent.isNotEmpty() && silentShown * 2 > checkedCount) copy(silent = emptySet(), checkedAt = 0, checkedCount = 0, filter = filter.copy(answering = false)) else this
}

/** One programme of the guide. Times in milliseconds since 1970. */
data class TvProgram(val channel: String, val start: Long, val end: Long, val title: String, val text: String? = null, /** the guide's own words for what kind of programme it is */ val tags: List<String> = emptyList()) {
    fun on(now: Long) = now in start until end
    fun minutesLeft(now: Long): Int = ((end - now + 59_999) / 60_000).toInt().coerceAtLeast(0)
    fun progress(now: Long): Float = if (end <= start) 0f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
}

/** A TV or TV box: no touch, a remote control. Test builds can be told to act like one. */
fun isTelevision(c: android.content.Context): Boolean {
    if (com.israeliradio.app.BuildConfig.DEBUG && c.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getBoolean("force_tv", false)) return true
    val ui = c.getSystemService(android.content.Context.UI_MODE_SERVICE) as? android.app.UiModeManager
    return ui?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION || c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
}

data class ScreenMode(val id: Int, val width: Int, val height: Int, val hz: Float)

/** The screen mode of the same size whose rate is a multiple of the pictures' rate; null when the current one fits or none does. */
fun fittingMode(current: ScreenMode, modes: List<ScreenMode>, fps: Float): Int? {
    fun off(hz: Float): Float { val n = Math.round(hz / fps).coerceAtLeast(1); return kotlin.math.abs(hz - n * fps) / hz }
    if (fps < 10 || off(current.hz) < .002f) return current.id
    return modes.filter { it.width == current.width && it.height == current.height && off(it.hz) < .002f }.maxByOrNull { it.hz }?.id
}
