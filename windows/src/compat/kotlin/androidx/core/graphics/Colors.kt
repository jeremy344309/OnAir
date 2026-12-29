package androidx.core.graphics

import android.graphics.Color

fun String.toColorInt(): Int = Color.parseColor(this)
