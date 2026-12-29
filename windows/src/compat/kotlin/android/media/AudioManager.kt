package android.media

/** The app's own volume, which is what the wheel and the keys change. */
class AudioManager {
    interface Volume { var level: Float }
    fun getStreamMaxVolume(s: Int) = 100
    fun getStreamVolume(s: Int) = ((volume?.level ?: 1f) * 100 + .5f).toInt()
    fun setStreamVolume(s: Int, v: Int, flags: Int) { volume?.level = (v / 100f).coerceIn(0f, 1f) }
    companion object { const val STREAM_MUSIC = 3; @Volatile var volume: Volume? = null }
}
