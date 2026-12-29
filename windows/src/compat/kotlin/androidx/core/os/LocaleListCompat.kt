package androidx.core.os

data class LocaleListCompat internal constructor(private val tags: String) {
    val isEmpty: Boolean get() = tags.isEmpty()
    fun toLanguageTags(): String = tags
    companion object { fun getEmptyLocaleList() = LocaleListCompat(""); fun forLanguageTags(t: String) = LocaleListCompat(t) }
}
