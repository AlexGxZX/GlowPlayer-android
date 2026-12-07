package com.glow.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppSettings
import com.glow.player.data.EQ_BANDS
import com.glow.player.data.PeqFilter
import com.glow.player.playback.AudioFx
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Разбор профилей AutoEQ: ParametricEQ.txt (фильтры) или GraphicEQ.txt (кривая). */
object AutoEq {
    data class Parsed(val preamp: Float, val filters: List<PeqFilter>?, val bands: List<Float>?)

    fun parse(text: String): Parsed? {
        val preamp = Regex("""Preamp:\s*(-?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
        // Filter 1: ON PK Fc 105 Hz Gain -2.3 dB Q 0.70
        val rx = Regex("""Filter\s*\d+:\s*(ON|OFF)\s+(PK|PEQ|LSC|LS|HSC|HS)\s+Fc\s+([\d.]+)\s*Hz\s+Gain\s+(-?[\d.]+)\s*dB(?:\s+Q\s+([\d.]+))?""", RegexOption.IGNORE_CASE)
        val filters = rx.findAll(text).map { m ->
            val type = when (m.groupValues[2].uppercase()) {
                "LSC", "LS" -> 1
                "HSC", "HS" -> 2
                else -> 0
            }
            PeqFilter(
                type = type,
                freq = m.groupValues[3].toFloat(),
                gain = m.groupValues[4].toFloat(),
                q = m.groupValues[5].toFloatOrNull() ?: 0.71f,
                on = m.groupValues[1].equals("ON", true),
            )
        }.toList()
        if (filters.isNotEmpty()) return Parsed(preamp, filters.take(16), null)
        // GraphicEQ: 20 -6.2; 21 -6.1; ...
        val g = Regex("""GraphicEQ:\s*(.+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1) ?: return null
        val pts = g.split(';').mapNotNull { p ->
            val v = p.trim().split(Regex("\\s+"))
            if (v.size < 2) null else v[0].toFloatOrNull()?.let { f -> v[1].toFloatOrNull()?.let { f to it } }
        }.sortedBy { it.first }
        if (pts.size < 2) return null
        // Переводим кривую в 10 полос: значение на каждой частоте полосы (интерполяция в логарифме).
        val bands = AudioFx.FREQUENCIES.map { fc ->
            val i = pts.indexOfFirst { it.first >= fc }
            when {
                i <= 0 -> pts.first().second
                else -> {
                    val (f0, g0) = pts[i - 1]
                    val (f1, g1) = pts[i]
                    val k = ((ln(fc) - ln(f0)) / (ln(f1) - ln(f0))).coerceIn(0f, 1f)
                    g0 + (g1 - g0) * k
                }
            }.coerceIn(-12f, 12f)
        }
        return Parsed(preamp, null, bands.take(EQ_BANDS))
    }
}

/** Частотная характеристика набора фильтров (дБ) — для кривой на экране. */
private fun response(filters: List<PeqFilter>, freq: Double, rate: Double = 48000.0): Double {
    var total = 0.0
    for (f in filters) {
        if (!f.on || kotlin.math.abs(f.gain) < 0.05f) continue
        val a = 10.0.pow(f.gain / 40.0)
        val w0 = 2 * PI * f.freq / rate
        val alpha = sin(w0) / (2 * f.q.coerceAtLeast(0.1f))
        val cw = cos(w0)
        val (b, ac) = when (f.type) {
            1, 2 -> {
                val low = f.type == 1
                val sq = 2 * sqrt(a) * alpha
                if (low) doubleArrayOf(
                    a * ((a + 1) - (a - 1) * cw + sq), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sq),
                ) to doubleArrayOf((a + 1) + (a - 1) * cw + sq, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sq)
                else doubleArrayOf(
                    a * ((a + 1) + (a - 1) * cw + sq), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sq),
                ) to doubleArrayOf((a + 1) - (a - 1) * cw + sq, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sq)
            }
            else -> doubleArrayOf(1 + alpha * a, -2 * cw, 1 - alpha * a) to doubleArrayOf(1 + alpha / a, -2 * cw, 1 - alpha / a)
        }
        val w = 2 * PI * freq / rate
        fun mag(c: DoubleArray): Double {
            val re = c[0] + c[1] * cos(w) + c[2] * cos(2 * w)
            val im = -(c[1] * sin(w) + c[2] * sin(2 * w))
            return sqrt(re * re + im * im)
        }
        total += 20 * log10(mag(b) / mag(ac))
    }
    return total
}

private val TYPE_NAMES = listOf("Пик", "Низ", "Верх")

/** Редактор параметрического эквалайзера: свои фильтры или загруженный профиль AutoEQ. */
@Composable
fun ParametricEditor(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onImportAutoEq: () -> Unit,
    onOpenAutoEqSite: () -> Unit,
    card: Modifier,
) {
    val ui = LocalUi.current
    val t = ui.t
    var filters by remember(settings.peqFilters) { mutableStateOf(settings.peqFilters) }
    fun commit(list: List<PeqFilter>) {
        filters = list
        onChange { it.copy(peqFilters = list, eqEnabled = true, peqName = if (it.peqName.isBlank()) "" else it.peqName) }
    }
    fun preview(list: List<PeqFilter>) {
        filters = list
        AudioFx.preview(peq = list)
    }

    Column(card.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Параметрический", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (settings.peqName.isNotBlank()) "Профиль: ${settings.peqName}" else "Свои фильтры: частота, усиление и ширина",
                    color = t.muted, fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        // Итоговая кривая.
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val w = size.width
            val h = size.height
            val maxDb = 12.0
            drawLine(t.line, Offset(0f, h / 2), Offset(w, h / 2), 1f)
            listOf(100f, 1000f, 10000f).forEach { f ->
                val x = (log10(f / 20f) / log10(20000f / 20f) * w)
                drawLine(t.line, Offset(x, 0f), Offset(x, h), 1f)
            }
            val path = Path()
            for (i in 0..120) {
                val f = 20.0 * (20000.0 / 20.0).pow(i / 120.0)
                val db = response(filters, f).coerceIn(-maxDb, maxDb)
                val x = w * i / 120f
                val y = (h / 2 - db / maxDb * h / 2).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, ui.accent, style = Stroke(2.5.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("20", "100", "1k", "10k", "20k").forEach { Text(it, color = t.muted, fontSize = 10.sp) }
        }
        Spacer(Modifier.height(12.dp))

        filters.forEachIndexed { i, f ->
            Column(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(t.surfaceStrong).padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TYPE_NAMES.forEachIndexed { ti, name ->
                        val on = f.type == ti
                        Text(
                            name, color = if (on) t.onPrimaryButton else t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (on) ui.accent else t.surface)
                                .clickable { commit(filters.toMutableList().also { it[i] = f.copy(type = ti) }) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    GlowSwitch(f.on, { on -> commit(filters.toMutableList().also { it[i] = f.copy(on = on) }) })
                    Icon(
                        Icons.Rounded.Close, "Удалить фильтр", tint = t.muted,
                        modifier = Modifier.size(34.dp).clip(CircleShape).clickable { commit(filters.filterIndexed { j, _ -> j != i }) }.padding(6.dp),
                    )
                }
                ParamRow("Частота", if (f.freq >= 1000) "%.1f кГц".format(f.freq / 1000) else "${f.freq.toInt()} Гц") {
                    // Логарифмическая шкала 20 Гц … 20 кГц.
                    val pos = (log10(f.freq / 20f) / 3f).coerceIn(0f, 1f)
                    AccentSlider(pos, 0f..1f, onValueChangeFinished = { commit(filters) }) { v ->
                        preview(filters.toMutableList().also { it[i] = f.copy(freq = 20f * 10f.pow(v * 3f)) })
                    }
                }
                ParamRow("Усиление", "%+.1f дБ".format(f.gain)) {
                    AccentSlider(f.gain, -12f..12f, onValueChangeFinished = { commit(filters) }) { v ->
                        preview(filters.toMutableList().also { it[i] = f.copy(gain = (v * 10).toInt() / 10f) })
                    }
                }
                ParamRow("Ширина (Q)", "%.2f".format(f.q)) {
                    AccentSlider(f.q, 0.2f..6f, onValueChangeFinished = { commit(filters) }) { v ->
                        preview(filters.toMutableList().also { it[i] = f.copy(q = (v * 100).toInt() / 100f) })
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (filters.size < 16) EqAction("+ Фильтр", Modifier.weight(1f)) { commit(filters + PeqFilter(freq = 1000f, q = 1f)) }
            EqAction("Загрузить AutoEQ", Modifier.weight(1.4f), primary = true, onClick = onImportAutoEq)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Профиль под свои наушники: найди их на autoeq.app, скачай «ParametricEQ.txt» и загрузи сюда. Работает без интернета.",
            color = t.muted, fontSize = 12.sp, lineHeight = 17.sp,
        )
        Text(
            "Открыть autoeq.app", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenAutoEqSite).padding(vertical = 6.dp),
        )
        if (filters.isNotEmpty()) {
            Text(
                "Сбросить фильтры", color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange { it.copy(peqFilters = emptyList(), peqName = "") } }.padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ParamRow(label: String, value: String, content: @Composable () -> Unit) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = ui.t.muted, fontSize = 12.sp)
        Text(value, color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
    content()
}

@Composable
private fun EqAction(text: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Text(
        text,
        color = if (primary) t.onPrimaryButton else t.text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) t.primaryButton else t.surfaceStrong)
            .border(1.dp, t.line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}
