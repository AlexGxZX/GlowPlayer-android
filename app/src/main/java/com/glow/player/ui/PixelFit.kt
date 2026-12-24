package com.glow.player.ui

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Подбор размера пиксельного шрифта (Press Start 2P) под отведённое место.
 *
 * Буквы этого шрифта нарисованы на сетке 8×8, и каждая шириной ровно в размер шрифта — почти вдвое шире обычных.
 * Поэтому размер здесь берётся меньше обычного и кратным 8 физическим пикселям (точки остаются ровными),
 * а ширина строки считается без измерения: число знаков × размер.
 */
internal object PixelFit {
    private const val GRID = 8
    /** Во сколько раз пиксельный шрифт мельче обычного: заглавные у него выше, поэтому читается так же. */
    private const val SCALE = 0.715f
    /** Мельче этого (в dp) — только если иначе не помещается слово. */
    private const val MIN_DP = 8f
    private const val HARD_MIN_DP = 6.5f
    /** Крупный системный шрифт учитывается до этого предела: дальше широкие буквы уже не помещаются. */
    private const val MAX_FONT_SCALE = 1.35f

    /** Наименьший чёткий размер, px. */
    fun crispMin(density: Float): Int = max(GRID, ceil(MIN_DP * density / GRID).toInt() * GRID)

    /** Размер, с которого начинается подбор, px. [sizePx] — обычный размер с учётом системного масштаба. */
    fun start(sizePx: Float, sizeSp: Float, density: Float): Int {
        val capped = min(sizePx, sizeSp * density * MAX_FONT_SCALE)
        return max(crispMin(density), (capped * SCALE / GRID).roundToInt() * GRID)
    }

    /** Высота строки: у шрифта нет своих отступов, без запаса строки слипаются. */
    fun lineHeight(size: Int): Int = (size * 1.4f).roundToInt()

    private fun length(s: String) = s.codePointCount(0, s.length)

    private fun isWide(c: Char) = c.code in 0x2E80..0x9FFF || c.code in 0xAC00..0xD7AF || c.code in 0xFF00..0xFFEF

    /** Самое длинное слово, которое нельзя перенести. Иероглифы переносятся по одному. */
    fun longestWord(text: String): Int {
        var best = 0
        var cur = 0
        text.forEach { c ->
            when {
                c.isWhitespace() || isWide(c) -> { best = max(best, cur); cur = 0; if (isWide(c)) best = max(best, 1) }
                c.isLowSurrogate() -> Unit
                else -> { cur++; if (c == '-') { best = max(best, cur); cur = 0 } }
            }
        }
        return max(best, cur)
    }

    /** Сколько строк займёт текст, если в строку входит [cols] знаков. */
    fun lines(text: String, cols: Int): Int {
        if (cols <= 0) return Int.MAX_VALUE
        var total = 0
        text.split('\n').forEach { par ->
            var rows = 1
            var used = 0
            par.split(' ').forEachIndexed { i, word ->
                val n = length(word)
                val gap = if (i == 0) 0 else 1
                if (used + gap + n <= cols) {
                    used += gap + n
                } else {
                    if (used > 0) rows++
                    // Слово длиннее строки рвётся.
                    rows += (max(n, 1) - 1) / cols
                    used = if (n == 0) 0 else (n - 1) % cols + 1
                }
            }
            total += rows
        }
        return total
    }

    /**
     * Размер в px для места [maxW]×[maxH] (null — не ограничено): самый крупный чёткий шаг, при котором слова не рвутся
     * и текст входит в [maxLines]. Если не входит даже самый мелкий — одно длинное слово ужимается точно по ширине,
     * остальное берёт мелкий шаг и заканчивается многоточием.
     */
    fun pick(text: String, start: Int, density: Float, maxW: Int?, maxH: Int?, maxLines: Int): Int {
        if (maxW == null || text.isEmpty()) return start
        val word = longestWord(text)
        val floorSize = crispMin(density)
        var size = start
        while (size >= floorSize) {
            val rows = lines(text, maxW / size)
            if (word * size <= maxW && rows <= maxLines && (maxH == null || rows * lineHeight(size) <= maxH)) return size
            size -= GRID
        }
        if (word > 0 && word * floorSize > maxW && (maxLines > 1 || word == length(text))) {
            val exact = floor(maxW / word.toFloat()).toInt()
            if (exact >= HARD_MIN_DP * density) return exact
        }
        return floorSize
    }
}
