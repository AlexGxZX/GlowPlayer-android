package com.glow.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/*
 * 1.5 — кастомизация. Все новые настройки внешнего вида живут в одном объекте [Look],
 * который хранится в настройках одной JSON-строкой.
 */

enum class CoverShape(val title: String) { SQUARE("Квадрат"), ROUNDED("Скруглённая"), CIRCLE("Круг"), VINYL("Пластинка"), EARS("С ушками"), BLOB("Капля"), ARCH("Арка"), HEX("Шестиугольник"), SQUIRCLE("Сквиркл") }
enum class ProgressKind(val title: String) { LINE("Линия"), WAVE("Волна"), DOTS("Точки"), PAW("Лапка"), SYMBOL("Свой символ"), BAR("Толстая"), SEGMENTS("Сегменты"), GLOW("Светящаяся"), BLOCKS("Точечный дисплей") }
enum class SideButton(val title: String) { SHUFFLE("Перемешать"), REPEAT("Повтор"), LIKE("Избранное"), QUEUE("Очередь"), LYRICS("Текст"), NONE("Ничего") }
enum class PlayerBg(val title: String) { STYLE("Как в стиле"), IMAGE("Своя картинка"), BLUR("Размытая обложка"), GRADIENT("Градиент"), LIGHTS("Световые пятна"), WAVES("Жидкие волны"), PARTICLES("Частицы") }
enum class ListDensity(val title: String, val scale: Float) { COMPACT("Компактно", 0.8f), NORMAL("Обычно", 1f), LARGE("Крупно", 1.22f) }
enum class RowKind(val title: String) { COVER("С обложкой"), NUMBER("С номером"), PLAIN("Без обложек"), TILE("Плитка") }
enum class MarkKind(val title: String) { AUTO("Как в стиле"), BARS("Столбики"), STARS("Созвездие"), DOT("Точка"), NOTE("Нотка") }
enum class SkyKind(val title: String) { CLOUDS("Облака"), SNOW("Снег"), FIREFLIES("Светлячки") }
enum class Motion(val title: String) { SMOOTH("Плавные"), FAST("Быстрые"), OFF("Без анимаций") }
enum class WidgetTint(val title: String) { DARK("Тёмный"), ACCENT("Акцент"), LIGHT("Светлый") }
enum class Haptics(val title: String) { OFF("Выкл"), LIGHT("Лёгкая"), STRONG("Сильная") }

/** Блоки экрана плеера в конструкторе. */
enum class PlayerBlock(val title: String) {
    COVER("Обложка"), TITLE("Название"), WAVE("Волна трека"), PROGRESS("Прогресс"),
    CONTROLS("Кнопки"), LINKS("Текст и очередь"), TECH("Тех. информация"), NEXT("Следующий трек"),
}

/** Слот расписания: с какого часа и какой стиль (имя AppStyle или «theme:<id>»), какая тема. */
data class ScheduleSlot(val title: String, val hour: Int, val style: String, val mode: ThemeMode)

/** Переход экрана плеера при смене альбома (1.9). */
enum class AlbumAnim(val title: String) {
    OFF("Нет"),
    FADE("Плавно"),
    SLIDE("Сдвиг"),
    DEPTH("Из глубины"),
}

/** 1.11: режимы визуализатора. */
enum class VisMode(val title: String) {
    BARS("Столбики"), MIRROR("Зеркало"), WAVE("Волна"), RINGS("Кольца"), CIRCLE("Круг"), SCOPE("Осциллограф"), STEREO("Стерео"),
}

/** 1.11: палитры визуализатора. */
enum class VisPalette(val title: String) {
    COVER("Из обложки"), ACCENT("Акцент"), NEON("Неон"), FIRE("Огонь"), ICE("Лёд"), MONO("Белый"),
}

/** 1.11: готовые пресеты визуализатора. */
data class VisPreset(val name: String, val mode: VisMode, val palette: VisPalette, val sens: Float, val smooth: Float, val cover: Boolean) {
    fun applyTo(l: Look) = l.copy(visMode = mode, visPalette = palette, visSens = sens, visSmooth = smooth, visCover = cover)
    fun same(l: Look) = applyTo(l) == l

    companion object {
        val BUILT_IN = listOf(
            VisPreset("Клуб", VisMode.MIRROR, VisPalette.NEON, 1.3f, 0.35f, false),
            VisPreset("Спокойно", VisMode.WAVE, VisPalette.COVER, 0.9f, 0.85f, true),
            VisPreset("Ретро", VisMode.BARS, VisPalette.FIRE, 1.1f, 0.5f, false),
            VisPreset("Космос", VisMode.RINGS, VisPalette.ICE, 1.0f, 0.7f, true),
            VisPreset("Лаборатория", VisMode.SCOPE, VisPalette.MONO, 1.2f, 0.4f, false),
            VisPreset("Стерео", VisMode.STEREO, VisPalette.COVER, 1.0f, 0.6f, false),
        )
    }
}

/** Репозиторий выпусков Glow для Android: теги vX.Y.Z с подписанным APK. */
const val DEFAULT_UPDATE_REPO = "AlexGxZX/GlowPlayer-android"

data class Look(
    val themeId: String = "",
    val scheduleOn: Boolean = false,
    val slots: List<ScheduleSlot> = DEFAULT_SLOTS,
    val customPlayer: Boolean = false,
    /** Порядок блоков; «-» в начале — блок скрыт. */
    val blocks: List<String> = DEFAULT_BLOCKS,
    val coverShape: CoverShape = CoverShape.ROUNDED,
    val progress: ProgressKind = ProgressKind.LINE,
    val symbol: String = "●",
    val leftBtn: SideButton = SideButton.SHUFFLE,
    val rightBtn: SideButton = SideButton.REPEAT,
    val playerBg: PlayerBg = PlayerBg.STYLE,
    val density: ListDensity = ListDensity.NORMAL,
    val rowKind: RowKind = RowKind.COVER,
    val mark: MarkKind = MarkKind.AUTO,
    val stars: Int = 54,
    val cloudSpeed: Float = 1f,
    /** Падающие звёзды: 0 — нет, 1 — редко, 2 — обычно, 3 — часто. */
    val shooting: Int = 2,
    val sky: SkyKind = SkyKind.CLOUDS,
    /** Сила реакции на музыку, 0..2. */
    val beat: Float = 1f,
    val motion: Motion = Motion.SMOOTH,
    val widgetAlpha: Float = 0.9f,
    val widgetRadius: Int = 24,
    val widgetTint: WidgetTint = WidgetTint.DARK,
    val haptics: Haptics = Haptics.LIGHT,
    val clickSound: Boolean = false,
    val notifLike: Boolean = true,
    val notifShuffle: Boolean = true,
    val notifRepeat: Boolean = true,
    /** USB-ЦАП без пересчёта звука (Android 14+). */
    val bitPerfect: Boolean = false,
    /** Репозиторий GitHub для проверки обновлений («владелец/репозиторий»). */
    val updateRepo: String = DEFAULT_UPDATE_REPO,
    val lastUpdateCheck: Long = 0L,
    /** 1.9: цвета всего интерфейса из обложки — для любого стиля. */
    val coverScheme: Boolean = false,
    /** 1.9: режим «Глубина» — уровни, тени, наклон и пространственные переходы. */
    val depth: Boolean = false,
    /** 1.9: как экран плеера меняется при смене альбома. */
    val albumAnim: AlbumAnim = AlbumAnim.DEPTH,
    /** 1.10: ширина обложки в своём плеере, % ширины экрана (50–100). */
    val coverSize: Int = 88,
    /** 1.10: название и исполнитель по центру. */
    val titleCenter: Boolean = false,
    /** 1.10: свои пресеты плеера. */
    val presets: List<PlayerPreset> = emptyList(),
    /** 1.11: визуализатор. */
    val visMode: VisMode = VisMode.CIRCLE,
    val visPalette: VisPalette = VisPalette.COVER,
    val visSens: Float = 1f,
    val visSmooth: Float = 0.6f,
    val visCover: Boolean = true,
    /** 1.13: синхронизация с ПК сама, без открытия экрана. */
    val autoSync: Boolean = true,
    /** 1.14: Dashboard — порядок виджетов главной; «-» в начале — скрыт. */
    val home: List<String> = DEFAULT_HOME,
    /** 2.0: раскладка и формы своего плеера (.glowplayer v2). */
    val pstyle: PlayerStyle = PlayerStyle(),
    /** 2.0: «окно» вокруг плеера в стилях Material Glass и Glass. */
    val glassCard: Boolean = false,
    /** 2.0: схемы Flow работают и при закрытом Glow. */
    val flowBackground: Boolean = false,
    /** 2.0: доп. источники обложек (iTunes, Deezer). */
    val moreSources: Boolean = true,
    /** 2.4.1: базы текстов, которые выключил пользователь (id из [LyricsBase]), и поиск без нажатия. */
    val lyricsOff: Set<String> = emptySet(),
    val lyricsAuto: Boolean = false,
    /** 2.2: Яндекс Музыка (онлайн-дополнение по кнопке) и её качество: lossless, hq, nq. */
    val ymOn: Boolean = false,
    val ymQuality: String = "hq",
    /** 2.2: прокси для онлайн-функций («хост:порт» или socks5://хост:порт); пусто — напрямую. */
    val proxy: String = "",
    /** 2.5: «Умный микс» — перемешивание и продолжение очереди подбирают близкий темп. */
    val tempoMix: Boolean = false,
    /** 2.5: подсказки — значки «?» у настроек, точки «новое», тур уже предлагали. */
    val helpMarks: Boolean = true,
    val newDots: Boolean = true,
    val tourDone: Boolean = false,
    /** Какие новинки уже видел; null — ещё не решили (первый запуск 2.5). */
    val newSeen: Set<String>? = null,
    /** Glow X, песня в руках: каждый жест обложки можно выключить (общий выключатель — coverGestures). */
    val handDisc: Boolean = true,
    val handThrow: Boolean = true,
    val handStretch: Boolean = true,
    val handLoop: Boolean = true,
    /** Удержал песню в списке — её можно бросить. */
    val listThrow: Boolean = true,
    /** Slowed и nightcore меняют темп, а голос остаётся прежним. */
    val keepVoice: Boolean = true,
    /** Щелчки громкости, перемотка цепляется за припев, лайк бьётся. */
    val liveButtons: Boolean = true,
    /** Сколько секунд песни в одном обороте диска. */
    val discTurn: Int = 8,
) {
    val visibleBlocks: List<PlayerBlock>
        get() = blocks.filterNot { it.startsWith("-") }.mapNotNull { runCatching { PlayerBlock.valueOf(it) }.getOrNull() }

    fun encode(): String = JSONObject().apply {
        put("theme", themeId); put("sch", scheduleOn)
        put("slots", JSONArray().apply { slots.forEach { put(JSONObject().put("t", it.title).put("h", it.hour).put("s", it.style).put("m", it.mode.name)) } })
        put("cp", customPlayer); put("blocks", blocks.joinToString(","))
        put("cs", coverShape.name); put("pr", progress.name); put("sym", symbol)
        put("lb", leftBtn.name); put("rb", rightBtn.name); put("pbg", playerBg.name)
        put("den", density.name); put("row", rowKind.name); put("mark", mark.name)
        put("stars", stars); put("cspd", cloudSpeed.toDouble()); put("shoot", shooting); put("sky", sky.name)
        put("beat", beat.toDouble()); put("motion", motion.name)
        put("wa", widgetAlpha.toDouble()); put("wr", widgetRadius); put("wt", widgetTint.name)
        put("hap", haptics.name); put("snd", clickSound)
        put("nl", notifLike); put("ns", notifShuffle); put("nr", notifRepeat)
        put("bp", bitPerfect); put("repo", updateRepo); put("upd", lastUpdateCheck)
        put("cvs", coverScheme); put("dep", depth); put("aa", albumAnim.name)
        put("csz", coverSize); put("tc", titleCenter)
        put("vmd", visMode.name); put("vpl", visPalette.name); put("vse", visSens.toDouble()); put("vsm", visSmooth.toDouble()); put("vco", visCover); put("asy", autoSync)
        put("home", home.joinToString(","))
        put("pst", pstyle.toJson().also { o -> pstyle.pc.takeIf { it.isNotBlank() }?.let { runCatching { o.put("pc", JSONObject(it)) } } })
        put("gc", glassCard); put("fbg", flowBackground); put("mos", moreSources); put("lso", JSONArray(lyricsOff.toList())); put("lsa", lyricsAuto)
        put("ym", ymOn); put("ymq", ymQuality); put("pxy", proxy)
        put("tmx", tempoMix); put("hlp", helpMarks); put("nwd", newDots); put("tour", tourDone); newSeen?.let { put("nws", JSONArray(it.toList())) }
        put("hdc", handDisc); put("htr", handThrow); put("hst", handStretch); put("hlo", handLoop); put("ltr", listThrow)
        put("kvo", keepVoice); put("lbt", liveButtons); put("dtn", discTurn)
        put("pp", JSONArray().apply { presets.forEach { put(it.toJson()) } })
    }.toString()

    companion object {
        val DEFAULT_HOME = listOf("CONTINUE", "MIXES", "RECENT", "FLOW", "TODAY", "PLAYLISTS", "TREASURES", "MOOD", "QUICK")
        val DEFAULT_BLOCKS = listOf("COVER", "TITLE", "WAVE", "PROGRESS", "CONTROLS", "LINKS", "-TECH", "-NEXT")
        val DEFAULT_SLOTS = listOf(
            ScheduleSlot("Утро", 6, AppStyle.MONET_LIGHT.name, ThemeMode.STYLE),
            ScheduleSlot("День", 11, AppStyle.MATERIAL_YOU.name, ThemeMode.LIGHT),
            ScheduleSlot("Вечер", 18, AppStyle.AURA.name, ThemeMode.DARK),
            ScheduleSlot("Ночь", 22, AppStyle.MOON_CAT.name, ThemeMode.STYLE),
        )

        private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, def: E): E =
            runCatching { enumValueOf<E>(optString(key)) }.getOrDefault(def)

        fun decode(s: String?): Look {
            if (s.isNullOrBlank()) return Look()
            return runCatching {
                val o = JSONObject(s)
                val d = Look()
                Look(
                    themeId = o.optString("theme"),
                    scheduleOn = o.optBoolean("sch"),
                    slots = o.optJSONArray("slots")?.let { a ->
                        (0 until a.length()).map { i ->
                            val x = a.getJSONObject(i)
                            ScheduleSlot(x.optString("t"), x.optInt("h"), x.optString("s"), runCatching { ThemeMode.valueOf(x.optString("m")) }.getOrDefault(ThemeMode.STYLE))
                        }
                    }?.takeIf { it.size == 4 } ?: d.slots,
                    customPlayer = o.optBoolean("cp"),
                    blocks = o.optString("blocks").split(',').filter { it.isNotBlank() }.ifEmpty { d.blocks },
                    coverShape = o.enum("cs", d.coverShape),
                    progress = o.enum("pr", d.progress),
                    symbol = o.optString("sym", d.symbol).ifBlank { d.symbol },
                    leftBtn = o.enum("lb", d.leftBtn),
                    rightBtn = o.enum("rb", d.rightBtn),
                    playerBg = o.enum("pbg", d.playerBg),
                    density = o.enum("den", d.density),
                    rowKind = o.enum("row", d.rowKind),
                    mark = o.enum("mark", d.mark),
                    stars = o.optInt("stars", d.stars),
                    cloudSpeed = o.optDouble("cspd", 1.0).toFloat(),
                    shooting = o.optInt("shoot", d.shooting),
                    sky = o.enum("sky", d.sky),
                    beat = o.optDouble("beat", 1.0).toFloat(),
                    motion = o.enum("motion", d.motion),
                    widgetAlpha = o.optDouble("wa", 0.9).toFloat(),
                    widgetRadius = o.optInt("wr", d.widgetRadius),
                    widgetTint = o.enum("wt", d.widgetTint),
                    haptics = o.enum("hap", d.haptics),
                    clickSound = o.optBoolean("snd"),
                    notifLike = o.optBoolean("nl", true),
                    notifShuffle = o.optBoolean("ns", true),
                    notifRepeat = o.optBoolean("nr", true),
                    bitPerfect = o.optBoolean("bp"),
                    // Пустое поле (старые настройки) — официальный репозиторий Android-версии.
                    updateRepo = o.optString("repo").ifBlank { DEFAULT_UPDATE_REPO },
                    lastUpdateCheck = o.optLong("upd"),
                    coverScheme = o.optBoolean("cvs"),
                    depth = o.optBoolean("dep"),
                    albumAnim = o.enum("aa", d.albumAnim),
                    coverSize = o.optInt("csz", d.coverSize).coerceIn(40, 100),
                    titleCenter = o.optBoolean("tc"),
                    visMode = o.enum("vmd", d.visMode),
                    visPalette = o.enum("vpl", d.visPalette),
                    visSens = o.optDouble("vse", 1.0).toFloat().coerceIn(0.5f, 2f),
                    visSmooth = o.optDouble("vsm", 0.6).toFloat().coerceIn(0f, 1f),
                    visCover = o.optBoolean("vco", true),
                    autoSync = o.optBoolean("asy", true),
                    home = o.optString("home").split(',').filter { it.isNotBlank() }.ifEmpty { d.home },
                    pstyle = o.optJSONObject("pst")?.let { PlayerStyle.fromJson(it, it.optJSONObject("pc")) } ?: d.pstyle,
                    glassCard = o.optBoolean("gc"),
                    flowBackground = o.optBoolean("fbg"),
                    moreSources = o.optBoolean("mos", true),
                    // До 2.4.1 «Доп. источники» выключали и тексты: тогда остаётся одна LRCLIB, как и было.
                    lyricsOff = o.optJSONArray("lso")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
                        ?: if (o.optBoolean("mos", true)) emptySet() else LyricsBase.entries.filter { it != LyricsBase.LRCLIB }.map { it.id }.toSet(),
                    lyricsAuto = o.optBoolean("lsa"),
                    ymOn = o.optBoolean("ym"),
                    ymQuality = o.optString("ymq").ifBlank { "hq" },
                    proxy = o.optString("pxy"),
                    tempoMix = o.optBoolean("tmx"),
                    helpMarks = o.optBoolean("hlp", true),
                    newDots = o.optBoolean("nwd", true),
                    tourDone = o.optBoolean("tour"),
                    newSeen = o.optJSONArray("nws")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() },
                    handDisc = o.optBoolean("hdc", true),
                    handThrow = o.optBoolean("htr", true),
                    handStretch = o.optBoolean("hst", true),
                    handLoop = o.optBoolean("hlo", true),
                    listThrow = o.optBoolean("ltr", true),
                    keepVoice = o.optBoolean("kvo", true),
                    liveButtons = o.optBoolean("lbt", true),
                    discTurn = o.optInt("dtn", d.discTurn).coerceIn(2, 30),
                    presets = o.optJSONArray("pp")?.let { a -> (0 until a.length()).mapNotNull { i -> PlayerPreset.fromJson(a.optJSONObject(i)) } } ?: emptyList(),
                )
            }.getOrDefault(Look())
        }
    }
}

/**
 * 1.10: пресет своего плеера. Файл .glowplayer — этот JSON с полями "glow":"player-preset" и "v".
 * Незнакомые поля из будущих версий пропускаются, незнакомые значения берутся по умолчанию.
 */
data class PlayerPreset(
    val name: String,
    val blocks: List<String> = Look.DEFAULT_BLOCKS,
    val coverShape: CoverShape = CoverShape.ROUNDED,
    val progress: ProgressKind = ProgressKind.LINE,
    val symbol: String = "●",
    val leftBtn: SideButton = SideButton.SHUFFLE,
    val rightBtn: SideButton = SideButton.REPEAT,
    val playerBg: PlayerBg = PlayerBg.STYLE,
    val coverSize: Int = 88,
    val titleCenter: Boolean = false,
    val albumAnim: AlbumAnim = AlbumAnim.DEPTH,
    /** 2.0: раздел "layout" (+ "pc"). */
    val style: PlayerStyle = PlayerStyle(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("glow", "player-preset").put("v", VERSION).put("name", name)
        .put("layout", style.toJson()).also { o -> style.pc.takeIf { it.isNotBlank() }?.let { runCatching { o.put("pc", JSONObject(it)) } } }
        .put("blocks", blocks.joinToString(",")).put("cs", coverShape.name).put("pr", progress.name).put("sym", symbol)
        .put("lb", leftBtn.name).put("rb", rightBtn.name).put("pbg", playerBg.name)
        .put("csz", coverSize).put("tc", titleCenter).put("aa", albumAnim.name)

    /** Применить к настройкам: включает свой плеер. Своя картинка фона не переносится между устройствами. */
    fun applyTo(l: Look): Look = l.copy(
        customPlayer = true, blocks = blocks, coverShape = coverShape, progress = progress, symbol = symbol,
        leftBtn = leftBtn, rightBtn = rightBtn, playerBg = playerBg, coverSize = coverSize, titleCenter = titleCenter, albumAnim = albumAnim,
        pstyle = style,
    )

    fun same(l: Look): Boolean = l.customPlayer && applyTo(l) == l

    companion object {
        const val VERSION = 2

        fun of(name: String, l: Look) = PlayerPreset(
            name, l.blocks, l.coverShape, l.progress, l.symbol, l.leftBtn, l.rightBtn,
            if (l.playerBg == PlayerBg.IMAGE) PlayerBg.STYLE else l.playerBg, l.coverSize, l.titleCenter, l.albumAnim, l.pstyle,
        )

        private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, def: E): E =
            runCatching { enumValueOf<E>(optString(key)) }.getOrDefault(def)

        fun fromJson(o: JSONObject?): PlayerPreset? {
            if (o == null || o.optString("glow", "player-preset") != "player-preset") return null
            val d = PlayerPreset("")
            val known = PlayerBlock.entries.map { it.name }.toSet()
            val blocks = o.optString("blocks").split(',').filter { it.removePrefix("-") in known }.ifEmpty { d.blocks }
            // Блоки, которых нет в файле (новые в этой версии), добавляем скрытыми.
            val full = blocks + known.filter { k -> blocks.none { it.removePrefix("-") == k } }.map { "-$it" }
            return PlayerPreset(
                name = o.optString("name").trim().take(40).ifBlank { "Пресет" },
                blocks = full,
                coverShape = o.enum("cs", d.coverShape),
                progress = o.enum("pr", d.progress),
                symbol = o.optString("sym", d.symbol).ifBlank { d.symbol }.take(2),
                leftBtn = o.enum("lb", d.leftBtn),
                rightBtn = o.enum("rb", d.rightBtn),
                playerBg = o.enum("pbg", d.playerBg).let { if (it == PlayerBg.IMAGE) PlayerBg.STYLE else it },
                coverSize = o.optInt("csz", d.coverSize).coerceIn(40, 100),
                titleCenter = o.optBoolean("tc"),
                albumAnim = o.enum("aa", d.albumAnim),
                style = PlayerStyle.fromJson(o.optJSONObject("layout"), o.optJSONObject("pc")),
            )
        }

        fun parse(text: String): PlayerPreset? = runCatching { fromJson(JSONObject(text)) }.getOrNull()

        /** Готовые пресеты. */
        val BUILT_IN = listOf(
            PlayerPreset("Классика"),
            PlayerPreset(
                "Минимум", blocks = listOf("COVER", "TITLE", "PROGRESS", "CONTROLS", "-WAVE", "-LINKS", "-TECH", "-NEXT"),
                coverShape = CoverShape.SQUARE, leftBtn = SideButton.NONE, rightBtn = SideButton.NONE, coverSize = 80, titleCenter = true,
            ),
            PlayerPreset(
                "Пластинка", blocks = listOf("COVER", "TITLE", "WAVE", "CONTROLS", "LINKS", "-PROGRESS", "-TECH", "-NEXT"),
                coverShape = CoverShape.VINYL, progress = ProgressKind.WAVE, playerBg = PlayerBg.BLUR, coverSize = 92, titleCenter = true,
            ),
            PlayerPreset(
                "Во весь экран", blocks = listOf("COVER", "TITLE", "PROGRESS", "CONTROLS", "NEXT", "-WAVE", "-LINKS", "-TECH"),
                coverShape = CoverShape.ROUNDED, playerBg = PlayerBg.BLUR, coverSize = 100, leftBtn = SideButton.LIKE, rightBtn = SideButton.QUEUE,
            ),
            PlayerPreset(
                "Для меломана", blocks = listOf("TITLE", "COVER", "TECH", "WAVE", "PROGRESS", "CONTROLS", "NEXT", "LINKS"),
                coverShape = CoverShape.ROUNDED, progress = ProgressKind.DOTS, playerBg = PlayerBg.GRADIENT, coverSize = 70,
                leftBtn = SideButton.LYRICS, rightBtn = SideButton.QUEUE,
            ),
        )
    }
}

/** Применяет расписание: возвращает настройки с подставленным стилем и темой для этого часа. */
fun AppSettings.scheduled(hour: Int): AppSettings {
    if (!look.scheduleOn) return this
    val sorted = look.slots.sortedBy { it.hour }
    val slot = sorted.lastOrNull { it.hour <= hour } ?: sorted.last()
    return if (slot.style.startsWith("theme:")) {
        copy(look = look.copy(themeId = slot.style.removePrefix("theme:")), themeMode = slot.mode)
    } else {
        val st = runCatching { AppStyle.valueOf(slot.style) }.getOrNull() ?: return this
        copy(style = st, themeMode = slot.mode, look = look.copy(themeId = ""))
    }
}

// ------------------------------------------------------------------ свои темы

/**
 * Своя тема (1.12 — Glow Design Lab): стиль-основа, цвета (ARGB, 0 — взять из основы),
 * материалы, геометрия, анимации и экраны. Необязательные поля (null) — «не менять».
 * Файл .glowtheme — общий формат с ПК, описан в docs/GLOWTHEME.md.
 */
data class CustomTheme(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String = "Моя тема",
    val base: AppStyle = AppStyle.AURA,
    val bg: Int = 0,
    val surface: Int = 0,
    val text: Int = 0,
    val muted: Int = 0,
    val accent: Int = 0,
    val line: Int = 0,
    val radius: Int = -1,
    val coverRadius: Int = -1,
    val border: Float = 1f,
    val light: Boolean = false,
    /** 1.12: сила свечения, множитель к стилю (0..2). null — как в стиле. */
    val glow: Float? = null,
    /** 1.12: обводка карточек, dp (0..3). null — как в стиле. */
    val outline: Float? = null,
    val depth: Boolean? = null,
    val font: FontChoice? = null,
    val density: ListDensity? = null,
    val rows: RowKind? = null,
    val motion: Motion? = null,
    val albumAnim: AlbumAnim? = null,
    val beat: Float? = null,
    val animations: Boolean? = null,
    /** 1.12: вид экрана плеера. null — не менять. */
    val player: PlayerPreset? = null,
    /** 2.0 (v3, раздел fx): форма частиц, фон плеера, «окно» Glass-стилей. null — не менять. */
    val particles: ParticleShape? = null,
    val backdrop: Backdrop? = null,
    val card: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("glow", "theme"); put("v", FORMAT)
        // Плоские поля — их читают Glow до 1.12.
        put("id", id); put("name", name); put("base", base.name)
        put("bg", bg); put("surface", surface); put("text", text); put("muted", muted); put("accent", accent); put("line", line)
        put("radius", radius); put("cover", coverRadius); put("border", border.toDouble()); put("light", light)
        // Разделы 1.12 (цвета — #AARRGGBB, как на ПК).
        put("colors", JSONObject().apply {
            put("bg", hex(bg)); put("surface", hex(surface)); put("text", hex(text))
            put("muted", hex(muted)); put("accent", hex(accent)); put("line", hex(line))
        })
        put("material", JSONObject().apply {
            glow?.let { put("glow", it.toDouble()) }; outline?.let { put("outline", it.toDouble()) }; depth?.let { put("depth", it) }
        })
        put("geometry", JSONObject().apply {
            put("radius", radius); put("cover", coverRadius)
            font?.let { put("font", it.name) }; density?.let { put("density", it.name) }; rows?.let { put("rows", it.name) }
        })
        put("motion", JSONObject().apply {
            motion?.let { put("transitions", it.name) }; albumAnim?.let { put("album", it.name) }
            beat?.let { put("beat", it.toDouble()) }; animations?.let { put("animations", it) }
        })
        player?.let { put("player", it.toJson()) }
        put("fx", JSONObject().apply {
            particles?.let { put("particles", it.name) }; backdrop?.let { put("backdrop", it.name) }; card?.let { put("card", if (it) "ON" else "OFF") }
        })
    }

    /** Короткий код темы для обмена (base64 от JSON). */
    fun toCode(): String = "GLOW1:" + android.util.Base64.encodeToString(toJson().toString().toByteArray(), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)

    /** Настройки, которые тема меняет при применении (кроме цветов — они рисуются из темы). */
    fun applyTo(s: AppSettings): AppSettings {
        var l = s.look.copy(themeId = id)
        density?.let { l = l.copy(density = it) }
        rows?.let { l = l.copy(rowKind = it) }
        motion?.let { l = l.copy(motion = it) }
        albumAnim?.let { l = l.copy(albumAnim = it) }
        beat?.let { l = l.copy(beat = it) }
        depth?.let { l = l.copy(depth = it) }
        player?.let { l = it.applyTo(l) }
        card?.let { l = l.copy(glassCard = it) }
        return s.copy(
            style = base, look = l,
            particleShape = particles ?: s.particleShape,
            backdrop = backdrop ?: s.backdrop,
            font = font?.takeIf { it != FontChoice.CUSTOM } ?: s.font,
            animations = animations ?: s.animations,
        )
    }

    companion object {
        const val FORMAT = 3

        private fun hex(v: Int) = "#" + Integer.toHexString(v).uppercase().padStart(8, '0')

        /** «#RRGGBB», «#AARRGGBB» или число. Пусто или ошибка — 0 (из основы). */
        private fun color(o: JSONObject?, key: String, flat: Int): Int {
            if (o == null || !o.has(key)) return flat
            val v = o.opt(key)
            if (v is Number) return v.toInt()
            val h = v.toString().trim().removePrefix("#")
            val n = when (h.length) { 6 -> ("FF$h").toLongOrNull(16); 8 -> h.toLongOrNull(16); else -> null } ?: return flat
            return n.toInt()
        }

        private inline fun <reified E : Enum<E>> JSONObject?.enumOrNull(key: String): E? =
            this?.optString(key)?.takeIf { it.isNotBlank() }?.let { runCatching { enumValueOf<E>(it) }.getOrNull() }

        private fun JSONObject?.floatOrNull(key: String, range: ClosedFloatingPointRange<Float>): Float? =
            this?.takeIf { it.has(key) }?.optDouble(key)?.takeIf { !it.isNaN() }?.toFloat()?.coerceIn(range)

        private fun JSONObject?.boolOrNull(key: String): Boolean? = this?.takeIf { it.has(key) }?.optBoolean(key)

        fun fromJson(o: JSONObject, keepId: Boolean = true): CustomTheme {
            val colors = o.optJSONObject("colors")
            val mat = o.optJSONObject("material")
            val geo = o.optJSONObject("geometry")
            val mot = o.optJSONObject("motion")
            return CustomTheme(
                id = if (keepId) o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) } else UUID.randomUUID().toString().take(8),
                name = o.optString("name", "Тема").trim().take(40).ifBlank { "Тема" },
                // Стиль, которого нет на телефоне (например, только с ПК), — Aura.
                base = runCatching { AppStyle.valueOf(o.optString("base")) }.getOrDefault(AppStyle.AURA),
                bg = color(colors, "bg", o.optInt("bg")), surface = color(colors, "surface", o.optInt("surface")),
                text = color(colors, "text", o.optInt("text")), muted = color(colors, "muted", o.optInt("muted")),
                accent = color(colors, "accent", o.optInt("accent")), line = color(colors, "line", o.optInt("line")),
                radius = (geo?.optInt("radius", o.optInt("radius", -1)) ?: o.optInt("radius", -1)).coerceIn(-1, 40),
                coverRadius = (geo?.optInt("cover", o.optInt("cover", -1)) ?: o.optInt("cover", -1)).coerceIn(-1, 80),
                border = o.optDouble("border", 1.0).toFloat(), light = o.optBoolean("light"),
                glow = mat.floatOrNull("glow", 0f..2f),
                outline = mat.floatOrNull("outline", 0f..3f),
                depth = mat.boolOrNull("depth"),
                font = geo.enumOrNull<FontChoice>("font")?.takeIf { it != FontChoice.CUSTOM },
                density = geo.enumOrNull<ListDensity>("density"),
                rows = geo.enumOrNull<RowKind>("rows"),
                motion = mot.enumOrNull<Motion>("transitions"),
                albumAnim = mot.enumOrNull<AlbumAnim>("album"),
                beat = mot.floatOrNull("beat", 0f..2f),
                animations = mot.boolOrNull("animations"),
                player = o.optJSONObject("player")?.let { PlayerPreset.fromJson(it) },
                particles = o.optJSONObject("fx").enumOrNull<ParticleShape>("particles"),
                backdrop = o.optJSONObject("fx").enumOrNull<Backdrop>("backdrop"),
                card = o.optJSONObject("fx")?.optString("card")?.let { when (it) { "ON" -> true; "OFF" -> false; else -> null } },
            )
        }

        /** Читает и код «GLOW1:…», и сам JSON. */
        fun parse(text: String): CustomTheme? = runCatching {
            val t = text.trim()
            val json = if (t.startsWith("GLOW1:")) {
                String(android.util.Base64.decode(t.removePrefix("GLOW1:"), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE))
            } else t
            val o = JSONObject(json)
            val kind = o.optString("glow", "theme")
            if (kind != "theme") return@runCatching null
            fromJson(o, keepId = false)
        }.getOrNull()

        /** Версия формата файла (для предупреждения о файле из новой версии Glow). */
        fun formatOf(text: String): Int = runCatching {
            val t = text.trim()
            val json = if (t.startsWith("GLOW1:")) String(android.util.Base64.decode(t.removePrefix("GLOW1:"), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)) else t
            JSONObject(json).optInt("v", 1)
        }.getOrDefault(1)
    }
}

class ThemeStore(context: Context) {
    private val file = File(context.filesDir, "themes.json")
    private val _themes = MutableStateFlow<List<CustomTheme>>(emptyList())
    val themes: StateFlow<List<CustomTheme>> = _themes

    suspend fun load() = withContext(Dispatchers.IO) {
        _themes.value = SafeFile.read(file) { text ->
            val a = JSONArray(text)
            (0 until a.length()).map { CustomTheme.fromJson(a.getJSONObject(it)) }
        } ?: emptyList()
    }

    private suspend fun save() = withContext(Dispatchers.IO) {
        val a = JSONArray().apply { _themes.value.forEach { put(it.toJson()) } }
        SafeFile.write(file, a.toString())
    }

    suspend fun put(t: CustomTheme) {
        _themes.value = if (_themes.value.any { it.id == t.id }) _themes.value.map { if (it.id == t.id) t else it } else _themes.value + t
        save()
    }

    suspend fun delete(id: String) {
        _themes.value = _themes.value.filterNot { it.id == id }
        save()
    }
}

// ------------------------------------------------------------------ вид плейлистов

/** Свой цвет и обложка плейлиста. Обложка лежит в filesDir/plcovers/<id>.jpg. */
class PlaylistLooks(private val context: Context) {
    private val file = File(context.filesDir, "playlist_looks.json")
    private val _colors = MutableStateFlow<Map<String, Int>>(emptyMap())
    val colors: StateFlow<Map<String, Int>> = _colors
    private val _covers = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** id → время изменения обложки (для перечитывания). */
    val covers: StateFlow<Map<String, Long>> = _covers

    fun coverFile(id: String) = File(File(context.filesDir, "plcovers").apply { mkdirs() }, "$id.jpg")

    suspend fun load() = withContext(Dispatchers.IO) {
        _colors.value = SafeFile.read(file) { text ->
            val o = JSONObject(text)
            o.keys().asSequence().associateWith { o.getInt(it) }
        } ?: emptyMap()
        _covers.value = File(context.filesDir, "plcovers").listFiles()?.associate { it.nameWithoutExtension to it.lastModified() } ?: emptyMap()
    }

    suspend fun setColor(id: String, color: Int?) = withContext(Dispatchers.IO) {
        _colors.value = if (color == null) _colors.value - id else _colors.value + (id to color)
        SafeFile.write(file, JSONObject(_colors.value as Map<*, *>).toString())
    }

    fun coverChanged(id: String, present: Boolean) {
        _covers.value = if (present) _covers.value + (id to System.currentTimeMillis()) else _covers.value - id
    }
}
