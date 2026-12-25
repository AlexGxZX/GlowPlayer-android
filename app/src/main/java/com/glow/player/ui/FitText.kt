package com.glow.player.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * 2.5: подпись, которая не обрезается. Не влезла — сначала берём короткий вариант [short], потом уменьшаем шрифт
 * (не мельче [min] от задуманного). В одну строку должна войти вся подпись, в несколько — самое длинное слово:
 * так «Агрессивное» не рвётся посередине. Пиксельный шрифт подгоняет себя сам (PixelText).
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = 1,
    short: String? = null,
    min: Float = 0.6f,
) {
    if (pixelUi()) {
        Text(
            short ?: text, modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, textAlign = textAlign,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val measurer = rememberTextMeasurer(cacheSize = 4)
    val base = LocalTextStyle.current
    val lang = I18n.lang
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart) {
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val (shown, scale) = remember(text, short, room, base, fontSize, fontWeight, letterSpacing, lang, density, maxLines) {
            val style = base.merge(fontSize = fontSize, fontWeight = fontWeight, letterSpacing = letterSpacing)
            fun need(s: String): Int {
                val full = I18n.tr(s)
                // Запас в пиксель: ширина слова отдельно и в строке округляется по-разному.
                val parts = if (maxLines == 1) listOf(full) else full.split(' ', '\n')
                return parts.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } + 1
            }
            val wide = need(text)
            when {
                wide <= room -> text to 1f
                short != null -> short to (room.toFloat() / need(short)).coerceIn(min, 1f)
                else -> text to (room.toFloat() / wide).coerceIn(min, 1f)
            }
        }
        Text(
            shown, color = color, fontSize = fontSize * scale, fontWeight = fontWeight,
            letterSpacing = if (letterSpacing.isSp) letterSpacing * scale else letterSpacing,
            lineHeight = lineHeight, textAlign = textAlign, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        )
    }
}
