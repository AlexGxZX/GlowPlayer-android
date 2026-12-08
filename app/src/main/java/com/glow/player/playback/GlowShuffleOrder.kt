package com.glow.player.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * 2.1.2: свой порядок перемешивания.
 * Стандартный (DefaultShuffleOrder) вставляет добавленные треки в случайное место перемешанной очереди,
 * поэтому «В конец очереди» при перемешивании мог оказаться позади текущего трека: в «Далее» его не видно,
 * а играл он потом. Здесь:
 * - добавленное в конец идёт в конец перемешанного порядка;
 * - вставленное в начало («Весь плейлист») — тоже в конец, чтобы его было видно в «Далее»;
 * - вставленное в середину («Играть следующим») встаёт сразу за треком, после которого вставили;
 * - новая очередь (setMediaItems) перемешивается случайно, как раньше.
 */
@UnstableApi
class GlowShuffleOrder private constructor(private val shuffled: IntArray, private val random: Random) : ShuffleOrder {

    constructor() : this(IntArray(0), Random(System.nanoTime()))

    private val positions = IntArray(shuffled.size).also { p -> shuffled.forEachIndexed { pos, v -> p[v] = pos } }

    override fun getLength(): Int = shuffled.size

    override fun getNextIndex(index: Int): Int {
        val pos = positions[index] + 1
        return if (pos < shuffled.size) shuffled[pos] else C.INDEX_UNSET
    }

    override fun getPreviousIndex(index: Int): Int {
        val pos = positions[index] - 1
        return if (pos >= 0) shuffled[pos] else C.INDEX_UNSET
    }

    override fun getLastIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled[shuffled.size - 1]

    override fun getFirstIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled[0]

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val next = Random(random.nextLong())
        if (shuffled.isEmpty()) {
            val all = IntArray(insertionCount) { it }
            for (i in all.size - 1 downTo 1) {
                val j = next.nextInt(i + 1)
                val t = all[i]; all[i] = all[j]; all[j] = t
            }
            return GlowShuffleOrder(all, next)
        }
        val shifted = ArrayList<Int>(shuffled.size + insertionCount)
        for (v in shuffled) shifted += if (v >= insertionIndex) v + insertionCount else v
        val added = List(insertionCount) { insertionIndex + it }
        val at = when {
            insertionIndex >= shuffled.size || insertionIndex == 0 -> shifted.size
            else -> shifted.indexOf(insertionIndex - 1) + 1
        }
        shifted.addAll(at, added)
        return GlowShuffleOrder(shifted.toIntArray(), next)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val n = indexToExclusive - indexFrom
        val out = ArrayList<Int>(shuffled.size)
        for (v in shuffled) {
            if (v in indexFrom until indexToExclusive) continue
            out += if (v >= indexToExclusive) v - n else v
        }
        return GlowShuffleOrder(out.toIntArray(), Random(random.nextLong()))
    }

    override fun cloneAndClear(): ShuffleOrder = GlowShuffleOrder(IntArray(0), Random(random.nextLong()))
}
