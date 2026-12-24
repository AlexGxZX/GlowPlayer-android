package com.glow.player.ui

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * Язык интерфейса. Весь текст проходит через [Text] ниже: в английском режиме
 * русская строка ищется в таблице [EnStrings]; числа и имена в «кавычках» подставляются обратно.
 * Названия треков и исполнителей в таблице не найдутся и остаются как есть.
 */
object I18n {
    var lang by mutableStateOf("ru")
    private val cache = HashMap<String, String>()
    private val token = Regex("«[^»]*»|\\d+(?:[.,]\\d+)?")

    private fun hasCyrillic(s: String) = s.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    fun tr(s: String): String {
        if (lang != "en" || s.isEmpty() || !hasCyrillic(s)) return s
        synchronized(cache) { cache[s]?.let { return it } }
        val values = ArrayList<String>()
        val key = token.replace(s) { m ->
            if (m.value.startsWith("«")) { values += tr(m.value.substring(1, m.value.length - 1)); "«#»" }
            else { values += m.value; "#" }
        }
        var en = EnStrings.map[key.lowercase()]
        if (en == null) {
            // Строка из нескольких частей через « · » — переводим каждую.
            en = if (s.contains(" · ")) s.split(" · ").joinToString(" · ") { tr(it) } else s
            synchronized(cache) { if (cache.size < 4000) cache[s] = en }
            return en
        }
        val sb = StringBuilder()
        var i = 0
        for (ch in en) {
            if (ch == '#' && i < values.size) sb.append(values[i++]) else sb.append(ch)
        }
        var out = sb.toString()
        val letters = s.filter { it.isLetter() }
        if (letters.isNotEmpty() && letters == letters.uppercase()) out = out.uppercase()
        else if (out.any { it.isLetter() } && out.filter { it.isLetter() } == out.filter { it.isLetter() }.uppercase()) {
            out = out.lowercase().replaceFirstChar { it.uppercase() }
        }
        synchronized(cache) { if (cache.size < 4000) cache[s] = out }
        return out
    }

    fun reset() = synchronized(cache) { cache.clear() }
}

/** Текст интерфейса с переводом. Подменяет material3.Text во всём пакете ui. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
    /** Сколько строк можно занять пиксельным шрифтом: он вдвое шире, и длинному названию одной мало. */
    pixelLines: Int = maxLines,
) {
    val lang = I18n.lang
    val shown = remember(text, lang) { I18n.tr(text) }
    if (isPixelFont(fontFamily ?: style.fontFamily)) {
        PixelText(
            text = remember(shown) { AnnotatedString(shown) }, modifier = modifier,
            color = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } },
            style = style.merge(fontSize = fontSize, fontFamily = fontFamily, textAlign = textAlign ?: TextAlign.Unspecified, textDecoration = textDecoration),
            overflow = overflow, softWrap = softWrap, maxLines = pixelLines, onTextLayout = onTextLayout,
        )
        return
    }
    androidx.compose.material3.Text(
        text = shown, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
        fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow,
        softWrap = softWrap, maxLines = maxLines, minLines = minLines,
        onTextLayout = { onTextLayout?.invoke(it) }, style = style,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    if (inlineContent.isEmpty() && isPixelFont(fontFamily ?: style.fontFamily)) {
        PixelText(
            text = text, modifier = modifier,
            color = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } },
            style = style.merge(fontSize = fontSize, fontFamily = fontFamily, textAlign = textAlign ?: TextAlign.Unspecified, textDecoration = textDecoration),
            overflow = overflow, softWrap = softWrap, maxLines = maxLines, onTextLayout = onTextLayout,
        )
        return
    }
    androidx.compose.material3.Text(
        text = text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
        fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow,
        softWrap = softWrap, maxLines = maxLines, minLines = minLines, inlineContent = inlineContent,
        onTextLayout = onTextLayout, style = style,
    )
}
