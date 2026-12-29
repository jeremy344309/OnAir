package androidx.core.content.res

import android.content.Context
import android.graphics.Typeface

object ResourcesCompat { private val made = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()
    fun getFont(c: Context, id: Int): Typeface? = made.getOrPut(id) { Typeface(org.jetbrains.skia.FontMgr.default.makeFromData(org.jetbrains.skia.Data.makeFromBytes(android.content.res.Resources.bytes(id))) ?: return null) } }
