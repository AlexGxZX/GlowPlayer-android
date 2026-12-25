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
    /** 2.0: формат 2 — добавились схемы из узлов (docs/GLOWFLOW.md). */
    const val FORMAT = 2
    /** Уровень возможностей Glow Flow в этой версии приложения. Растёт, когда добавляются триггеры или действия. */
    const val LEVEL = 3
}

enum class FlowTrigger(val title: String, val level: Int = 1) {
    BT_ON("Подключился Bluetooth"),
    BT_OFF("Отключился Bluetooth"),
    WIRED_ON("Подключили наушники"),
    WIRED_OFF("Отключили наушники"),
    CHARGE_ON("Поставили на зарядку"),
    CHARGE_OFF("Сняли с зарядки"),
    TIME("Наступило время"),
    APP_START("Открыли Glow", 2),
    PLAY_START("Началась музыка", 2),
    TRACK_CHANGE("Сменился трек", 2),
    VIDEO_START("Началось видео", 3),
    VIDEO_END("Видео досмотрено", 3),
}

/** 2.0: условия узла «если» (только в схемах). */
enum class FlowCond(val title: String, val level: Int = 2) {
    TIME_BETWEEN("Время между"),
    DAYS("День недели"),
    PLAYING("Играет музыка"),
    CHARGING("На зарядке"),
    HEADPHONES("Подключены наушники"),
    DEVICE("Подключено устройство"),
    BATTERY_BELOW("Заряд меньше"),
    VIDEO_LONGER("Видео длиннее, мин", 3),
    VIDEO_CHAPTERS("В видео есть главы", 3),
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
    NEXT("Следующий трек", 2),
    PREV("Предыдущий трек", 2),
    NOTIFY("Уведомление", 2),
    THEME("Своя тема", 2),
    VIS_PRESET("Пресет визуализатора", 2),
    VIDEO_AUDIO_ONLY("Видео: только звук", 3),
    VIDEO_PIP("Видео: картинка в картинке", 3),
    VIDEO_FULLSCREEN("Видео: повернуть на весь экран", 3),
    VIDEO_DIALOG("Видео: чёткие диалоги", 3),
    VIDEO_SPEED("Видео: скорость", 3),
    VIDEO_GLOW("Видео: свечение", 3),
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

/** 2.0: узел схемы. [kind]: when / if / do / wait. [type] строкой — незнакомое не теряется. */
data class FlowNode(val id: String, val kind: String, val type: String, val arg: String = "") {
    val known: Boolean
        get() = when (kind) {
            "when" -> runCatching { FlowTrigger.valueOf(type) }.getOrNull()?.let { it.level <= FlowSpec.LEVEL } == true
            "if" -> runCatching { FlowCond.valueOf(type) }.getOrNull()?.let { it.level <= FlowSpec.LEVEL } == true
            "do" -> runCatching { FlowAction.valueOf(type) }.getOrNull()?.let { it.level <= FlowSpec.LEVEL } == true
            "wait" -> type == "DELAY"
            else -> false
        }

    /** Человеческое описание для списка на телефоне. */
    val label: String
        get() {
            val name = when (kind) {
                "when" -> runCatching { FlowTrigger.valueOf(type).title }.getOrNull()
                "if" -> runCatching { FlowCond.valueOf(type).title }.getOrNull()
                "do" -> runCatching { FlowAction.valueOf(type).title }.getOrNull()
                "wait" -> "Пауза, с"
                else -> null
            } ?: type
            return if (arg.isBlank()) name else "$name: $arg"
        }
}

/** Ребро [from] → [to]; [port] — "yes"/"no" у условия, пусто у остальных. */
data class FlowEdge(val from: String, val to: String, val port: String = "")

/** 2.0: схема из узлов (рисуется на ПК). Хранит данные редактора ПК ([pc]) без изменений. */
data class FlowGraph(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String = "",
    val enabled: Boolean = true,
    val minLevel: Int = 2,
    val src: String = "",
    val nodes: List<FlowNode> = emptyList(),
    val edges: List<FlowEdge> = emptyList(),
    val pc: String = "",
) {
    val problem: String?
        get() = when {
            minLevel > FlowSpec.LEVEL -> "Нужна более новая версия Glow"
            nodes.any { !it.known } -> "Есть незнакомые узлы — обнови Glow"
            nodes.none { it.kind == "when" } -> "Нет ни одного «Когда»"
            nodes.none { it.kind == "do" } -> "Нет ни одного действия"
            else -> null
        }
    val runnable: Boolean get() = enabled && problem == null
    val starts: List<FlowNode> get() = nodes.filter { it.kind == "when" }
    fun node(id: String) = nodes.firstOrNull { it.id == id }
    fun next(id: String, port: String = ""): List<FlowNode> =
        edges.filter { it.from == id && (port.isEmpty() || it.port == port) }.mapNotNull { node(it.to) }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("on", enabled).put("min", minLevel).put("src", src)
        .put("nodes", JSONArray().apply { nodes.forEach { put(JSONObject().put("id", it.id).put("k", it.kind).put("t", it.type).put("a", it.arg)) } })
        .put("edges", JSONArray().apply { edges.forEach { e -> put(JSONArray().put(e.from).put(e.to).apply { if (e.port.isNotEmpty()) put(e.port) }) } })
        .also { o -> if (pc.isNotBlank()) runCatching { o.put("pc", JSONObject(pc)) } }

    companion object {
        fun fromJson(o: JSONObject): FlowGraph = FlowGraph(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
            name = o.optString("name"),
            enabled = o.optBoolean("on", true),
            minLevel = o.optInt("min", 2),
            src = o.optString("src"),
            nodes = o.optJSONArray("nodes")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { FlowNode(it.optString("id"), it.optString("k"), it.optString("t"), it.optString("a")) } }
            } ?: emptyList(),
            edges = o.optJSONArray("edges")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { e -> if (e.length() >= 2) FlowEdge(e.optString(0), e.optString(1), e.optString(2, "")) else null } }
            } ?: emptyList(),
            pc = o.optJSONObject("pc")?.toString().orEmpty(),
        )
    }
}

/** Файл flow.json: {"glow":"flow","v":2,"rules":[…],"graphs":[…]}. */
class FlowStore(context: Context) {
    private val file = File(context.filesDir, "flow.json")
    private val _rules = MutableStateFlow<List<FlowRule>>(emptyList())
    val rules: StateFlow<List<FlowRule>> = _rules
    private val _graphs = MutableStateFlow<List<FlowGraph>>(emptyList())
    val graphs: StateFlow<List<FlowGraph>> = _graphs

    suspend fun load() = withContext(Dispatchers.IO) {
        val text = com.glow.player.data.SafeFile.read(file) { JSONObject(it); it }
        _rules.value = text?.let { runCatching { parse(it) }.getOrNull() } ?: emptyList()
        _graphs.value = text?.let { runCatching { parseGraphs(it) }.getOrNull() } ?: emptyList()
    }

    suspend fun set(list: List<FlowRule>) {
        _rules.value = list
        save()
    }

    suspend fun setGraphs(list: List<FlowGraph>) {
        _graphs.value = list
        save()
    }

    private suspend fun save() = withContext(Dispatchers.IO) { runCatching { com.glow.player.data.SafeFile.write(file, encode(_rules.value, _graphs.value)) } }

    companion object {
        fun encode(list: List<FlowRule>, graphs: List<FlowGraph> = emptyList()): String = JSONObject()
            .put("glow", "flow").put("v", FlowSpec.FORMAT)
            .put("rules", JSONArray().apply { list.forEach { put(it.toJson()) } })
            .put("graphs", JSONArray().apply { graphs.forEach { put(it.toJson()) } })
            .toString()

        fun parse(text: String): List<FlowRule> {
            val o = JSONObject(text)
            val a = o.optJSONArray("rules") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(FlowRule::fromJson) }
        }

        fun parseGraphs(text: String): List<FlowGraph> {
            val o = JSONObject(text)
            val a = o.optJSONArray("graphs") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(FlowGraph::fromJson) }
        }

        /** Синхронно — для приёмника событий, когда Glow закрыт. */
        fun readFile(context: Context): Pair<List<FlowRule>, List<FlowGraph>> {
            val text = runCatching { File(context.filesDir, "flow.json").readText() }.getOrNull() ?: return emptyList<FlowRule>() to emptyList()
            return (runCatching { parse(text) }.getOrNull() ?: emptyList()) to (runCatching { parseGraphs(text) }.getOrNull() ?: emptyList())
        }
    }
}
