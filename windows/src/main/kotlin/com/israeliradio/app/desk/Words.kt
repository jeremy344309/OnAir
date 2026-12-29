package com.israeliradio.app.desk

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** Flags of countries: Windows' own letters have none, so the app brings them (from "flag-icons", MIT licence). */
object Flags {
    private val names: Map<String, Int> by lazy { Flags::class.java.getResource("/flags/names.txt")!!.readText().trim().split(' ').withIndex().associate { it.value to it.index } }
    val sheet: org.jetbrains.skia.Image by lazy { org.jetbrains.skia.Image.makeFromEncoded(Flags::class.java.getResource("/flags/flags.webp")!!.readBytes()) }
    private val bitmap: ImageBitmap by lazy { sheet.toComposeImageBitmap() }
    const val W = 96; const val H = 72; private const val ROW = 16
    /** Where a flag is in the sheet; -1: there is none. */
    fun at(country: String): Int = names[country.lowercase()] ?: -1
    fun box(i: Int): org.jetbrains.skia.Rect = org.jetbrains.skia.Rect.makeXYWH((i % ROW) * W + 1f, (i / ROW) * H + 1f, W - 2f, H - 2f)
    fun painter(i: Int) = BitmapPainter(bitmap, IntOffset((i % ROW) * W, (i / ROW) * H), IntSize(W, H), FilterQuality.Medium)
    /** The next flag in [t] from [from]: where it stands and which country's it is. */
    fun find(t: String, from: Int = 0): Pair<Int, String>? { var i = t.indexOf('\uD83C', from); while (i >= 0) { if (i + 3 < t.length && t[i + 1] in '\uDDE6'..'\uDDFF' && t[i + 2] == '\uD83C' && t[i + 3] in '\uDDE6'..'\uDDFF') return i to "${'a' + (t[i + 1] - '\uDDE6')}${'a' + (t[i + 3] - '\uDDE6')}"; i = t.indexOf('\uD83C', i + 1) }; return null }
}
private fun flagged(t: AnnotatedString): Pair<AnnotatedString, Map<String, InlineTextContent>>? {
    var f = Flags.find(t.text) ?: return null; val inside = HashMap<String, InlineTextContent>(); var at = 0
    val s = buildAnnotatedString { while (true) { append(t.subSequence(at, f.first)); val i = Flags.at(f.second)
        if (i < 0) append(f.second.uppercase()) else { inside[f.second] = InlineTextContent(Placeholder(1.34.em, 1.em, PlaceholderVerticalAlign.TextCenter)) { Image(Flags.painter(i), null, Modifier.fillMaxSize().clip(RoundedCornerShape(3.dp))) }; appendInlineContent(f.second, f.second.uppercase()) }
        at = f.first + 4; f = Flags.find(t.text, at) ?: break }; append(t.subSequence(at, t.length)) }
    return s to inside
}

@Composable
fun Text(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current, autoSize: androidx.compose.foundation.text.TextAutoSize? = null) {
    if ('\uD83C' in text && Flags.find(text) != null) return Text(AnnotatedString(text), modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight, overflow, softWrap, maxLines, minLines, emptyMap(), onTextLayout ?: {}, style)
    androidx.compose.material3.Text(text, modifier, color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style, autoSize = autoSize)
}
@Composable
fun Text(text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, inlineContent: Map<String, InlineTextContent> = emptyMap(), onTextLayout: (TextLayoutResult) -> Unit = {}, style: TextStyle = LocalTextStyle.current) {
    val f = if ('\uD83C' in text.text) flagged(text) else null
    androidx.compose.material3.Text(f?.first ?: text, modifier, color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, inlineContent = inlineContent + f?.second.orEmpty(), onTextLayout = onTextLayout, style = style)
}

/** A field for writing: while it has the keys, single letters aren't shortcuts. */
@Composable
fun OutlinedTextField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null, leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null, supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false, keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default, keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default, singleLine: Boolean = false, minLines: Int = 1, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, shape: Shape = androidx.compose.material3.OutlinedTextFieldDefaults.shape) {
    val me = androidx.compose.runtime.remember { Any() }; androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.israeliradio.app.win.writes(me, false) } }
    androidx.compose.material3.OutlinedTextField(value, onValueChange, modifier.onFocusChanged { com.israeliradio.app.win.writes(me, it.isFocused) }, enabled = enabled, label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon, supportingText = supportingText, isError = isError, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine, minLines = minLines, maxLines = maxLines, shape = shape)
}
