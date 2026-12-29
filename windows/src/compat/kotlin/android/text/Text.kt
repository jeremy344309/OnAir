package android.text

import android.graphics.Paint

class TextPaint(p: Paint) : Paint(p)
object TextUtils {
    enum class TruncateAt { START, MIDDLE, END, MARQUEE }
    fun ellipsize(t: CharSequence, p: TextPaint, room: Float, where: TruncateAt): CharSequence {
        val s = t.toString(); if (p.measureText(s) <= room) return s
        var lo = 0; var hi = s.length; while (lo < hi) { val m = (lo + hi + 1) / 2; if (p.measureText(s.take(m).trimEnd() + "…") <= room) lo = m else hi = m - 1 }
        return s.take(lo).trimEnd() + "…"
    }
}
