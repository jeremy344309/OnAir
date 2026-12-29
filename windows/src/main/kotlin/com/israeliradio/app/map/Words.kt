package com.israeliradio.app.map

import org.jetbrains.skia.Color
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.paragraph.Alignment
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle

/** Words on the map with an edge around them; laid out once and kept. */
class Words {
    class One(val body: Paragraph, val edge: Paragraph?, val width: Float, val height: Float) { fun draw(c: org.jetbrains.skia.Canvas, x: Float, y: Float) { edge?.paint(c, x, y); body.paint(c, x, y) } }
    private data class Key(val t: String, val size: Int, val color: Int, val edge: Int, val bold: Boolean, val most: Int)
    private val kept = object : LinkedHashMap<Key, One>(512, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Key, One>): Boolean = (size > 900).also { if (it) { e.value.body.close(); e.value.edge?.close() } } }
    private val fonts = FontCollection().apply { setDefaultFontManager(FontMgr.default) }
    /** [most]: broken into lines of this width. */
    fun of(t: String, size: Float, color: Int, edge: Int = 0, bold: Boolean = false, most: Float = 1_000f): One = kept.getOrPut(Key(t, (size * 4).toInt(), color, edge, bold, most.toInt())) {
        fun lay(p: Paint): Paragraph { val s = TextStyle().apply { fontSize = size; fontFamilies = arrayOf("Segoe UI", "Arial"); fontStyle = if (bold) FontStyle.BOLD else FontStyle.NORMAL; foreground = p }
            return ParagraphBuilder(ParagraphStyle().apply { alignment = Alignment.CENTER; textStyle = s; maxLinesCount = 3 }, fonts).pushStyle(s).addText(t).build().layout(most).also { q -> q.layout(kotlin.math.ceil(q.longestLine) + 1f) } }
        val body = lay(Paint().apply { this.color = color; isAntiAlias = true }); One(body, if (Color.getA(edge) == 0) null else lay(Paint().apply { this.color = edge; mode = PaintMode.STROKE; strokeWidth = size * .28f; strokeJoin = PaintStrokeJoin.ROUND; isAntiAlias = true }), body.maxWidth, body.height)
    }
}
