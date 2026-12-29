package android.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.israeliradio.app.win.AvInput

/** What a music or video file says about itself, and a picture out of it. */
class MediaMetadataRetriever {
    private var a: AvInput? = null; private var tags: Map<String, String> = emptyMap()
    fun setDataSource(c: Context, u: Uri) = open(AvInput.linkOf(u.toString()))
    fun setDataSource(path: String) = open("file:$path")
    private fun open(l: String) { release(); val x = AvInput(l, mapOf("protocol_whitelist" to "file,crypto,data")); a = x; x.open(); tags = x.tags() }
    fun extractMetadata(k: Int): String? { val x = a ?: return null; fun t(vararg n: String) = n.firstNotNullOfOrNull { tags[it] }
        return when (k) {
            METADATA_KEY_TITLE -> t("title"); METADATA_KEY_ARTIST -> t("artist", "author"); METADATA_KEY_ALBUMARTIST -> t("album_artist", "albumartist"); METADATA_KEY_ALBUM -> t("album"); METADATA_KEY_YEAR -> t("year", "date", "tyer"); METADATA_KEY_DATE -> t("date", "tdrc", "originaldate"); METADATA_KEY_GENRE -> t("genre")
            METADATA_KEY_DURATION -> x.seconds.takeIf { it > 0 }?.let { (it * 1000).toLong().toString() }
            METADATA_KEY_MIMETYPE -> kind()?.let { "audio/$it" }; METADATA_KEY_BITRATE -> sound()?.bitrate?.takeIf { it > 0 }?.toString(); METADATA_KEY_SAMPLERATE -> sound()?.rate?.toString(); METADATA_KEY_BITS_PER_SAMPLE -> sound()?.bits?.takeIf { it > 0 }?.toString()
            else -> null
        } }
    private var looked = false
    internal fun sound(): com.israeliradio.app.win.SoundFacts? { val x = a ?: return null; if (!looked) { looked = true; runCatching { x.sound() } }; return x.facts }
    private fun kind() = when (val c = sound()?.codec) { null -> null; "mp3" -> "mpeg"; "aac" -> "mp4a-latm"; "vorbis" -> "ogg"; else -> if (c.startsWith("pcm")) "wav" else c }
    val embeddedPicture: ByteArray? get() = a?.cover()
    fun getFrameAtTime(us: Long, how: Int): Bitmap? = getScaledFrameAtTime(us, how, 1920, 1080)
    fun getScaledFrameAtTime(us: Long, how: Int, w: Int, h: Int): Bitmap? = a?.picture(us / 1000, w)?.let { (px, x, y) -> Bitmap.createBitmap(px, x, y, Bitmap.Config.ARGB_8888) }
    fun release() { a?.close(); a = null }
    companion object {
        const val METADATA_KEY_ALBUM = 1; const val METADATA_KEY_ARTIST = 2; const val METADATA_KEY_DATE = 5; const val METADATA_KEY_GENRE = 6; const val METADATA_KEY_TITLE = 7; const val METADATA_KEY_YEAR = 8; const val METADATA_KEY_DURATION = 9; const val METADATA_KEY_MIMETYPE = 12; const val METADATA_KEY_ALBUMARTIST = 13; const val METADATA_KEY_BITRATE = 20; const val METADATA_KEY_SAMPLERATE = 38; const val METADATA_KEY_BITS_PER_SAMPLE = 39
        const val OPTION_CLOSEST_SYNC = 2
    }
}
class MediaFormat(private val s: Map<String, String>, private val i: Map<String, Int>) { fun getString(k: String): String? = s[k]; fun getInteger(k: String): Int = i.getValue(k); fun containsKey(k: String) = k in i || k in s; companion object { const val KEY_MIME = "mime"; const val KEY_SAMPLE_RATE = "rate"; const val KEY_CHANNEL_COUNT = "channels" } }
class MediaExtractor {
    private val r = MediaMetadataRetriever(); private var f: MediaFormat? = null
    fun setDataSource(c: Context, u: Uri, h: Map<String, String>?) { r.setDataSource(c, u); f = r.sound()?.let { MediaFormat(mapOf(MediaFormat.KEY_MIME to (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "audio/raw")), mapOf(MediaFormat.KEY_SAMPLE_RATE to it.rate, MediaFormat.KEY_CHANNEL_COUNT to it.channels)) } }
    val trackCount: Int get() = if (f == null) 0 else 1; fun getTrackFormat(i: Int) = f!!; fun release() = r.release()
}
