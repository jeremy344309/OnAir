package android.media

/** (A computer decodes as many pictures at a time as it is asked to.) */
class MediaCodecList(kind: Int) {
    class Capabilities { val maxSupportedInstances = 8 }
    class Info { val isEncoder = false; fun getCapabilitiesForType(t: String) = Capabilities() }
    val codecInfos: Array<Info> get() = arrayOf(Info())
    companion object { const val REGULAR_CODECS = 0 }
}
