package com.israeliradio.app.playback

import android.content.Context

object MediaIds {
    const val ROOT = "root"
    const val FAVORITES = "fav"
    const val RECENT = "recent"
    const val ISRAEL = "il"
    const val BROWSE = "browse"
    const val USA = "browse/us"
    const val COUNTRIES = "browse/countries"
    const val CATEGORIES = "browse/categories"
    const val NOW_INFO = "nowinfo"
    const val INFO_PREFIX = "nowinfo/"
    const val MY_STREAMS = "browse/mine"
    const val LANGUAGES = "browse/languages"
    const val LANGUAGE_PREFIX = "lang/"
    /** Marks a queue that is to be played as it is, without the rest of a folder. */
    const val EXACT = "com.israeliradio.app.EXACT"
    /** The ids of the list a station was chosen in. */
    const val FROM = "com.israeliradio.app.FROM"
    const val COUNTRY_PREFIX = "country/"
    const val TAG_PREFIX = "tag/"
    const val MY_FILES = "browse/files"
    const val FILE_FOLDER_PREFIX = "files/"
}

/** Curated categories offered in the app and in the car (tag on radio-browser.info). */
data class Category(val tag: String, val en: String, val he: String)

val CATEGORIES = listOf(
    Category("news", "News", "חדשות"),
    Category("talk", "Talk", "שיחות"),
    Category("pop", "Pop", "פופ"),
    Category("hits", "Hits", "להיטים"),
    Category("rock", "Rock", "רוק"),
    Category("oldies", "Oldies", "נוסטלגיה"),
    Category("80s", "80s", "שנות ה־80"),
    Category("jazz", "Jazz", "ג׳אז"),
    Category("classical", "Classical", "קלאסית"),
    Category("jewish", "Jewish", "יהודית"),
    Category("religious", "Religious", "דתית"),
    Category("mizrahi", "Mizrahi", "מזרחית"),
    Category("sports", "Sports", "ספורט"),
    Category("country", "Country", "קאנטרי"),
    Category("hip hop", "Hip hop", "היפ הופ"),
    Category("electronic", "Electronic", "אלקטרונית"),
    Category("chillout", "Chill", "רגוע"),
    Category("kids", "Kids", "ילדים"),
)

fun isHebrewUi(context: Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 33) AppLanguage.saved(context).takeIf { it.isNotEmpty() }?.let { return it == "iw" || it == "he" }
    val lang = context.resources.configuration.locales[0].language
    return lang == "iw" || lang == "he"
}
