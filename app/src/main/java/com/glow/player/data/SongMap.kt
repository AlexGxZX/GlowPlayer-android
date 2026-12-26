package com.glow.player.data

import androidx.compose.runtime.Immutable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PartKind(val title: String) {
    INTRO("Вступление"), VERSE("Куплет"), CHORUS("Припев"), BREAK("Затишье"), BUILD("Нарастание"), OUTRO("Концовка")
}

/** Часть песни: начало и конец в секундах, громкость 0…1. */
@Immutable
data class SongPart(val from: Float, val to: Float, val kind: PartKind, val energy: Float)

/** Дроп: время в секундах и сила 0…1. */
@Immutable
data class SongDrop(val at: Float, val power: Float)

/** Отрезок для петли, мс. */
@Immutable
data class LoopSpan(val from: Double, val to: Double)

/**
 * Glow X: карта трека, та же, что на ПК с 1.39 (`audio/structure.rs`). Всё время — от начала трека.
 * На ней стоят петля ровно в бит, прыжок к припеву, переходы по тактам и бег под шаг.
 */
@Immutable
class SongMap(
    val duration: Float,
    val bpm: Float,
    /** Насколько ровный ритм, 0…1. */
    val steady: Float,
    val beats: FloatArray,
    /** Номер первой сильной доли среди [beats] (0…3). */
    val bar: Int,
    val parts: List<SongPart>,
    val drops: List<SongDrop>,
    /** Громкость через каждые 0,5 с, 0…255. */
    val energy: ByteArray,
    /** Резкость через каждые 0,5 с, 0…255: крик и дисторшн поднимают её надолго. */
    val harsh: ByteArray,
    /** Почерк: низ, середина, верх подряд, по [SongMapper.PRINT] значений. */
    val print: ByteArray,
) {
    /** По такому ритму можно ставить петлю и сводить. */
    val rhythmic: Boolean get() = beats.size >= 16 && steady > 0.12f

    fun partAt(sec: Float): SongPart? = parts.lastOrNull { it.from <= sec }

    /**
     * Куда прыгать к припеву: ближайший впереди ([forward]) или позади. Если припева не слышно, подходит сильный дроп.
     * null — прыгать некуда.
     */
    fun chorusFrom(sec: Float, forward: Boolean): Float? {
        val marks = (parts.filter { it.kind == PartKind.CHORUS }.map { it.from } + drops.filter { it.power >= 0.4f }.map { it.at })
            .sorted()
        return if (forward) marks.firstOrNull { it > sec + 1f } else marks.lastOrNull { it < sec - 2f }
    }

    /** Начала припевов, сек. */
    val choruses: List<Float> by lazy(LazyThreadSafetyMode.PUBLICATION) { parts.filter { it.kind == PartKind.CHORUS }.map { it.from } }

    /**
     * Петля в [beatsLong] долей, в которую попадает [sec]. Длина от такта — начинается с такта, короче — с доли.
     * null — ритма нет или место за краем песни.
     */
    fun loopAt(sec: Double, beatsLong: Int): LoopSpan? {
        if (!rhythmic || beatsLong < 1) return null
        var i = beats.binarySearch(sec.toFloat())
        if (i < 0) i = -i - 2
        if (i < 0) return null
        // От такта и длиннее — от сильной доли; короче — от ближайшей кратной доли.
        val grid = beatsLong.coerceAtMost(4)
        var start = i - Math.floorMod(i - bar, grid)
        if (start < 0) start += grid
        // У последних тактов песни конца петли может не быть — берём предыдущие.
        while (start + beatsLong >= beats.size) start -= grid
        if (start < 0) return null
        return LoopSpan(beats[start] * 1000.0, beats[start + beatsLong] * 1000.0)
    }

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream(4096)
        DataOutputStream(bytes).use { o ->
            o.writeFloat(duration); o.writeFloat(bpm); o.writeFloat(steady); o.writeByte(bar)
            // Доли — промежутками в 0,1 мс: вдвое меньше, чем числа с точкой.
            o.writeInt(beats.size)
            var last = 0
            beats.forEach { b ->
                val t = (b * 10_000f).roundToInt()
                o.writeShort((t - last).coerceIn(0, 65535))
                last += (t - last).coerceIn(0, 65535)
            }
            o.writeShort(parts.size)
            parts.forEach { o.writeFloat(it.from); o.writeFloat(it.to); o.writeByte(it.kind.ordinal); o.writeFloat(it.energy) }
            o.writeShort(drops.size)
            drops.forEach { o.writeFloat(it.at); o.writeFloat(it.power) }
            for (a in arrayOf(energy, harsh, print)) { o.writeInt(a.size); o.write(a) }
        }
        return bytes.toByteArray()
    }

    companion object {
        fun decode(data: ByteArray): SongMap = DataInputStream(ByteArrayInputStream(data)).use { i ->
            fun size(max: Int): Int = i.readInt().also { require(it in 0..max) { "размер $it" } }
            val dur = i.readFloat(); val bpm = i.readFloat(); val steady = i.readFloat(); val bar = i.readByte().toInt()
            var t = 0
            val beats = FloatArray(size(200_000)) { t += i.readUnsignedShort(); t / 10_000f }
            val parts = List(i.readUnsignedShort()) { SongPart(i.readFloat(), i.readFloat(), PartKind.entries[i.readByte().toInt()], i.readFloat()) }
            val drops = List(i.readUnsignedShort()) { SongDrop(i.readFloat(), i.readFloat()) }
            fun block() = ByteArray(size(1_000_000)).also(i::readFully)
            SongMap(dur, bpm, steady, beats, bar, parts, drops, block(), block(), block())
        }

        /** Одинаковы ли карты с точностью записи (для проверок). */
        fun same(a: SongMap, b: SongMap): Boolean = a.beats.size == b.beats.size && a.bar == b.bar && a.parts == b.parts &&
            a.drops == b.drops && a.beats.indices.all { abs(a.beats[it] - b.beats[it]) < 0.001f } &&
            a.energy.contentEquals(b.energy) && a.harsh.contentEquals(b.harsh) && a.print.contentEquals(b.print)
    }
}
