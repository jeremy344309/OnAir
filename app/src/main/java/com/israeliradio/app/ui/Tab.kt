package com.israeliradio.app.ui

import com.israeliradio.app.R

enum class Tab(val label: Int, val icon: Int) {
    FAVORITES(R.string.tab_home, R.drawable.ic_home),
    BROWSE(R.string.tab_radio, R.drawable.ic_radio),
    TV(R.string.tab_tv, R.drawable.ic_tv),
    /** Not a tab any more (the guides are inside Radio and TV). The name stays: a screen Android saved before the update can still hold it. */
    GUIDE(R.string.tab_guide, R.drawable.ic_guide),
    LIBRARY(R.string.tab_media, R.drawable.ic_media),
}
