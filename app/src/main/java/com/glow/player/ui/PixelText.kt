package com.glow.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.glow.player.R
import kotlin.math.roundToInt

/** Пиксельный ли это шрифт (стиль Dot Matrix или выбор «Пиксельный» в настройках). */
internal fun isPixelFont(family: FontFamily?): Boolean =
    (family as? FontListFontFamily)?.fonts?.any { (it as? ResourceFont)?.resId == R.font.press_start_regular } == true

/** Интерфейс сейчас набран пиксельным шрифтом. */
@Composable
internal fun pixelUi(): Boolean = isPixelFont(androidx.compose.material3.LocalTextStyle.current.fontFamily)

/**
 * Текст пиксельным шрифтом: размер подбирается под место прямо при измерении ([PixelFit]), поэтому
 * нет ни лишней перерисовки, ни мигания в списках. [style] — уже слитый стиль, цвет отдельно в [color].
 */
@Composable
internal fun PixelText(
    text: AnnotatedString,
    modifier: Modifier,
    color: Color,
    style: TextStyle,
    overflow: TextOverflow,
    softWrap: Boolean,
    maxLines: Int,
    onTextLayout: ((TextLayoutResult) -> Unit)?,
) {
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val drawn = remember { mutableStateOf<TextLayoutResult?>(null) }
    val policy = remember(text, style, overflow, softWrap, maxLines, measurer, onTextLayout) {
        PixelTextPolicy(text, style, overflow, softWrap, maxLines, measurer) {
            drawn.value = it
            onTextLayout?.invoke(it)
        }
    }
    Layout(
        content = {},
        modifier = modifier
            .semantics { this.text = text }
            .drawBehind {
                val r = drawn.value ?: return@drawBehind
                if (style.brush != null) drawText(r) else drawText(r, color = color)
            },
        measurePolicy = policy,
    )
}

private class PixelTextPolicy(
    private val text: AnnotatedString,
    private val style: TextStyle,
    private val overflow: TextOverflow,
    private val softWrap: Boolean,
    private val maxLines: Int,
    private val measurer: TextMeasurer,
    private val onResult: (TextLayoutResult) -> Unit,
) : MeasurePolicy {

    private fun Density.start(): Int {
        val size: TextUnit = if (style.fontSize.isSpecified && style.fontSize.isSp) style.fontSize else 14.sp
        return PixelFit.start(size.toPx(), size.value, density)
    }

    private fun Density.run(scope: MeasureScope?, c: Constraints): TextLayoutResult {
        val w = c.maxWidth.takeIf { c.hasBoundedWidth }
        val h = c.maxHeight.takeIf { c.hasBoundedHeight }
        val size = PixelFit.pick(text.text, start(), density, w, h, if (softWrap) maxLines else 1)
        return measurer.measure(
            text = text,
            style = style.copy(
                fontSize = size.toFloat().toSp(),
                lineHeight = PixelFit.lineHeight(size).toFloat().toSp(),
                // Поджатие букв и поддельный жирный смазывают точки.
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Normal,
                fontStyle = FontStyle.Normal,
                fontSynthesis = FontSynthesis.None,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            ),
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            constraints = c,
            layoutDirection = scope?.layoutDirection ?: androidx.compose.ui.unit.LayoutDirection.Ltr,
            density = this,
        )
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val r = run(this, constraints)
        onResult(r)
        return layout(
            r.size.width, r.size.height,
            mapOf(FirstBaseline to r.firstBaseline.roundToInt(), LastBaseline to r.lastBaseline.roundToInt()),
        ) {}
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        PixelFit.longestWord(text.text) * PixelFit.crispMin(density)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        run(null, Constraints()).size.width

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        run(null, Constraints(maxWidth = width)).size.height

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        minIntrinsicHeight(measurables, width)
}
