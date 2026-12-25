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
 * - новая очередь (setMediaItems) перемешивается случайно, а служба ставит играющий трек первым
 *   ([startingWith]) — иначе всё, что выпало раньше него, никогда бы не прозвучало.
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
            fresh = true
            return GlowShuffleOrder(randomOrder(insertionCount, next), next)
        }
        val shifted = ArrayList<Int>(shuffled.size + insertionCount)
        for (v in shuffled) shifted += if (v >= insertionIndex) v + insertionCount else v
        val added = List(insertionCount) { insertionIndex + it }
        val afterPrevious = insertAfter == (insertionIndex to insertionCount)
        if (afterPrevious) insertAfter = null
        val at = when {
            // «Играть следующим», когда играет последний по списку трек: место то же, что у «В конец очереди».
            afterPrevious && insertionIndex > 0 -> shifted.indexOf(insertionIndex - 1) + 1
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

    companion object {
        /** Подсказка от «Играть следующим»: (место вставки, сколько треков) — поставить сразу за предыдущим. */
        @Volatile var insertAfter: Pair<Int, Int>? = null

        /** Очередь только что собрана заново — порядок ещё не привязан к играющему треку. */
        @Volatile var fresh = false

        private fun randomOrder(count: Int, random: Random): IntArray {
            val all = IntArray(count) { it }
            for (i in all.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val t = all[i]; all[i] = all[j]; all[j] = t
            }
            return all
        }

        /** Случайный порядок, в котором трек [first] стоит первым: после него прозвучат все остальные. */
        fun startingWith(count: Int, first: Int): GlowShuffleOrder {
            val random = Random(System.nanoTime())
            val all = randomOrder(count, random)
            val at = all.indexOf(first)
            if (at > 0) { all[at] = all[0]; all[0] = first }
            return GlowShuffleOrder(all, random)
        }

        /** Готовый порядок (перетащили трек в «Далее»). */
        fun of(order: IntArray): GlowShuffleOrder = GlowShuffleOrder(order, Random(System.nanoTime()))
    }
}
