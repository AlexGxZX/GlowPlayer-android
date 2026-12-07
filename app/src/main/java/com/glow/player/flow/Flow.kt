package com.glow.player.flow

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 1.14 — Glow Flow: правила «Когда → Сделать».
 *
 * Схема версионирована: у файла есть формат [FORMAT], у каждого триггера и действия —
 * минимальный уровень Glow ([FlowTrigger.level], [FlowAction.level]). Уровень этой сборки — [LEVEL].
 * Незнакомый триггер/действие (например, схема пришла с ПК новее) не теряется:
 * правило сохраняется как есть, помечается предупреждением и не запускается, остальные работают.
 */
object FlowSpec {
    const val FORMAT = 1
    /** Уровень возможностей Glow Flow в этой версии приложения. Растёт, когда добавляются триггеры или действия. */
    const val LEVEL = 1
}

enum class FlowTrigger(val title: String, val level: Int = 1) {
    BT_ON("Подключился Bluetooth"),
    BT_OFF("Отключился Bluetooth"),
    WIRED_ON("Подключили наушники"),
    WIRED_OFF("Отключили наушники"),
    CHARGE_ON("Поставили на зарядку"),
    CHARGE_OFF("Сняли с зарядки"),
    TIME("Наступило время"),
}

enum class FlowAction(val title: String, val level: Int = 1) {
    PLAY_PLAYLIST("Включить плейлист"),
    PLAY_SMART("Включить подборку"),
    SHUFFLE_ALL("Перемешать всю музыку"),
    RESUME("Продолжить"),
    PAUSE("Пауза"),
    STYLE("Сменить стиль"),
    VOLUME("Громкость"),
    SLEEP("Таймер сна"),
}

/** Шаг правила. [type] хранится строкой, чтобы незнакомое действие из новой версии не потерялось. */
data class FlowStep(val type: String, val arg: String = "") {
    val action: FlowAction? get() = runCatching { FlowAction.valueOf(type) }.getOrNull()
}

data class FlowRule(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String = "",
    val enabled: Boolean = true,
    /** Имя [FlowTrigger] строкой (см. [FlowStep.type]). */
    val trigger: String = FlowTrigger.BT_ON.name,
    /** Для Bluetooth — часть имени устройства (пусто — любое), для времени — «ЧЧ:ММ». */
    val arg: String = "",
    /** Дни недели битами: пн = 1, вт = 2 … вс = 64. 127 — каждый день. */
    val days: Int = 127,
    val steps: List<FlowStep> = emptyList(),
    /** Минимальный уровень Glow, указанный автором схемы (ПК может поставить больше). */
    val minLevel: Int = 1,
) {
    val triggerKind: FlowTrigger? get() = runCatching { FlowTrigger.valueOf(trigger) }.getOrNull()

    /** Почему правило не запустится в этой версии; null — всё понятно. */
    val problem: String?
        get() = when {
            minLevel > FlowSpec.LEVEL || (triggerKind?.level ?: 0) > FlowSpec.LEVEL -> "Нужна более новая версия Glow"
            triggerKind == null -> "Незнакомое условие «$trigger» — обнови Glow"
            steps.any { (it.action?.level ?: Int.MAX_VALUE) > FlowSpec.LEVEL } -> "Есть незнакомые действия — обнови Glow"
            steps.isEmpty() -> "Нет ни одного действия"
            else -> null
        }

    val runnable: Boolean get() = enabled && problem == null

    fun dayOn(d: Int) = days and (1 shl d) != 0

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("on", enabled)
        .put("when", trigger).put("arg", arg).put("days", days).put("min", minLevel)
        .put("do", JSONArray().apply { steps.forEach { put(JSONObject().put("t", it.type).put("a", it.arg)) } })

    companion object {
        fun fromJson(o: JSONObject): FlowRule = FlowRule(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
            name = o.optString("name"),
            enabled = o.optBoolean("on", true),
            trigger = o.optString("when"),
            arg = o.optString("arg"),
            days = o.optInt("days", 127).coerceIn(0, 127),
            minLevel = o.optInt("min", 1),
            steps = o.optJSONArray("do")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { FlowStep(it.optString("t"), it.optString("a")) } }
            } ?: emptyList(),
        )

        /** Готовые примеры для пустого экрана. */
        fun examples(): List<FlowRule> = listOf(
            FlowRule(name = "Машина", trigger = FlowTrigger.BT_ON.name, steps = listOf(FlowStep(FlowAction.VOLUME.name, "60"), FlowStep(FlowAction.RESUME.name))),
            FlowRule(name = "Сняли наушники", trigger = FlowTrigger.WIRED_OFF.name, steps = listOf(FlowStep(FlowAction.PAUSE.name))),
            FlowRule(name = "Перед сном", trigger = FlowTrigger.TIME.name, arg = "23:00", steps = listOf(FlowStep(FlowAction.SLEEP.name, "30"))),
        )
    }
}

/** Файл flow.json: {"glow":"flow","v":1,"rules":[…]}. */
class FlowStore(context: Context) {
    private val file = File(context.filesDir, "flow.json")
    private val _rules = MutableStateFlow<List<FlowRule>>(emptyList())
    val rules: StateFlow<List<FlowRule>> = _rules

    suspend fun load() = withContext(Dispatchers.IO) {
        _rules.value = runCatching { parse(file.readText()) }.getOrDefault(emptyList())
    }

    suspend fun set(list: List<FlowRule>) {
        _rules.value = list
        withContext(Dispatchers.IO) { runCatching { file.writeText(encode(list)) } }
    }

    companion object {
        fun encode(list: List<FlowRule>): String = JSONObject()
            .put("glow", "flow").put("v", FlowSpec.FORMAT)
            .put("rules", JSONArray().apply { list.forEach { put(it.toJson()) } })
            .toString()

        fun parse(text: String): List<FlowRule> {
            val o = JSONObject(text)
            val a = o.optJSONArray("rules") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(FlowRule::fromJson) }
        }
    }
}
