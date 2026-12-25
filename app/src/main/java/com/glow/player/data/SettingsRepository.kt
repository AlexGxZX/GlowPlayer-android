package com.glow.player.data

import com.glow.player.R

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

enum class AppStyle(val title: String, val subtitle: String, val minimal: Boolean = false, val md3: Boolean = false, val night: Boolean = false) {
    AURA("Aura", "Свечение"),
    DYNAMIC("Dynamic Art", "Цвет обложки"),
    PREMIUM("Dark Premium", "Золото на чёрном"),
    LIGHT("Clean Light", "Светлая"),
    SWISS("Swiss", "Типографика"),
    GLASS("Glass", "Стекло"),
    HOLO("Holographic", "Переливы"),
    ORGANIC("Organic", "Живые формы"),
    IMMERSIVE("Immersive", "Обложка — всё"),
    MATERIAL_GLASS("Material Glass", "Material You + стекло"),

    // 1.1 — минимализм
    MONO("Mono", "Только обложки в цвете", true),
    NORDIC("Nordic", "Спокойный", true),
    GALLERY("Gallery", "Обложки в центре", true),
    BRUTALIST("Brutalist", "Жёсткая типографика", true),
    MODULAR("Modular", "Из одинаковых модулей", true),
    CHAMPAGNE("Champagne", "Шампань и графит", true),
    AERO("Aero", "Воздушный", true),
    DOT_MATRIX("Dot Matrix", "Точечный дисплей", true),

    // 1.2 — Material 3
    MATERIAL_YOU("Material You", "Чистый MD3", md3 = true),
    EXPRESSIVE("Expressive", "Живые формы", md3 = true),
    TONAL_CARDS("Tonal Cards", "Крупные карточки", md3 = true),
    MONET_LIGHT("Monet Light", "Пастель из обложки", md3 = true),
    AMOLED_YOU("AMOLED You", "Чёрный + цвет", md3 = true),
    WAVY("Wavy", "Волнистый прогресс", md3 = true),

    // 1.4 — Ночь
    MOON_CAT("Лунный кот", "Луна и спящий кот", night = true),
    FAIRY_TALE("Сказка", "Окно в ночь", night = true),
    KITTY("Котик", "Ушки и лапки", night = true),
    NIGHT_CASTLE("Ночной замок", "Замок под луной", night = true),
}

/** Один фильтр параметрического эквалайзера. type: 0 — пик, 1 — низкая полка, 2 — высокая полка. */
data class PeqFilter(val type: Int = 0, val freq: Float = 1000f, val gain: Float = 0f, val q: Float = 1f, val on: Boolean = true) {
    fun encode() = "$type,$freq,$gain,$q,${if (on) 1 else 0}"

    companion object {
        fun decodeList(s: String?): List<PeqFilter> = s.orEmpty().split(';').mapNotNull { p ->
            val f = p.split(',')
            if (f.size < 5) null else runCatching {
                PeqFilter(f[0].toInt(), f[1].toFloat(), f[2].toFloat(), f[3].toFloat(), f[4] == "1")
            }.getOrNull()
        }
        fun encodeList(l: List<PeqFilter>) = l.joinToString(";") { it.encode() }
    }
}

/** Что делать, когда звук нужен другому приложению. */
enum class CallAction(val title: String) {
    PAUSE_RESUME("Пауза и продолжить"),
    PAUSE("Пауза без продолжения"),
}

enum class DuckAction(val title: String) {
    DUCK("Приглушить"),
    PAUSE("Поставить на паузу"),
    IGNORE("Не реагировать"),
}

/** Светлая или тёмная тема поверх любого стиля. */
enum class ThemeMode(val title: String) {
    STYLE("Как в стиле"),
    SYSTEM("Как в системе"),
    DARK("Тёмная"),
    LIGHT("Светлая"),
}

/** Сила стеклянного эффекта (Glass и Material Glass). */
enum class GlassLevel(val title: String, val subtitle: String) {
    SUBTLE("Subtle", "Лёгкое размытие, почти непрозрачно"),
    BALANCED("Balanced", "Прозрачность, отражения и блики"),
    EXTREME("Extreme", "Сильное размытие и преломление"),
}

enum class AlbumLayout(val title: String) {
    GRID2("Сетка 2"),
    GRID3("Сетка 3"),
    LIST("Список"),
}

enum class TrackDensity(val title: String) {
    COMPACT("Компактно"),
    NORMAL("Обычно"),
    LARGE("Крупно"),
}

/** Откуда берётся акцентный цвет. */
enum class AccentMode(val title: String) {
    COVER("Из обложки"),
    CUSTOM("Свой"),
    MIX("Смешать"),
}

/** Как показывать обложку на экране плеера. */
enum class CoverStyle(val title: String) {
    SQUARE("Квадрат"),
    ROUND("Круг"),
    VINYL("Винил"),
    FULL("Во весь экран"),
}

/** Как «живёт» обложка. */
enum class CoverMotion(val title: String) {
    NONE("Нет"),
    BREATHE("Дыхание"),
    PARALLAX("Параллакс"),
    KEN_BURNS("Ken Burns"),
    BEAT("Бит"),
}

/** Фон экрана плеера. */
enum class Backdrop(val title: String) {
    GLOW("Свечение"),
    BLUR_COVER("Размытая обложка"),
    GRADIENT("Градиенты"),
    LIGHTS("Световые пятна"),
    WAVES("Жидкие волны"),
    PARTICLES("Частицы"),
}

enum class ProgressStyle(val title: String) {
    LINE("Линия"),
    THICK("Толстая"),
    WAVE("Волна"),
}

/** Что делать на 2 и 3 нажатия кнопки гарнитуры. */
enum class HeadsetAction(val title: String) {
    NEXT("Следующий трек"),
    PREVIOUS("Предыдущий трек"),
    FORWARD("Вперёд на 10 с"),
    REWIND("Назад на 10 с"),
    NOTHING("Ничего"),
}

enum class FontChoice(val title: String, val res: Int = 0) {
    SYSTEM("Системный"),
    SERIF("С засечками"),
    MONO("Моноширинный"),
    CONDENSED("Узкий"),
    // 2.0.1: шрифты стилей — можно взять в любую тему и в плеер.
    PIXEL("Пиксельный · Dot Matrix", R.font.press_start_regular),
    UNBOUNDED("Unbounded · Aura", R.font.unbounded_regular),
    PACIFICO("Pacifico · Dynamic", R.font.pacifico_regular),
    CORMORANT("Cormorant · Premium", R.font.cormorant_regular),
    INTER("Inter · Clean Light", R.font.inter_regular),
    ORBITRON("Orbitron · Holo", R.font.orbitron_medium),
    FRAUNCES("Fraunces · Organic", R.font.fraunces_regular),
    BEBAS("Bebas · Immersive", R.font.bebas_regular),
    SPACE_MONO("Space Mono · Mono", R.font.space_mono_regular),
    PLAYFAIR("Playfair · Gallery", R.font.playfair_regular),
    BUNGEE("Bungee · Brutalist", R.font.bungee_regular),
    CAVEAT("Caveat · Expressive", R.font.caveat_medium),
    CUSTOM("Свой файл"),
}

enum class ParticleShape(val title: String) {
    AUTO("По стилю"),
    GLOW("Огоньки"),
    SPARK("Искры"),
    STAR("Звёзды"),
    HEART("Сердца"),
    NOTE("Ноты"),
    SQUARE("Квадраты"),
    TRIANGLE("Треугольники"),
    RING("Кольца"),
    BUBBLE("Пузыри"),
    SNOW("Снежинки"),
    PETAL("Лепестки"),
    CONFETTI("Конфетти"),
    MIX("Всё вперемешку"),
}

enum class TrackSort(val title: String) {
    ADDED("Новые сверху"),
    TITLE("Название"),
    ARTIST("Исполнитель"),
    ALBUM("Альбом"),
    DURATION("Длительность"),
    RATING("По оценке"),
    PLAYS("Прослушивания"),
}

const val EQ_BANDS = 10

/** Вкладки нижней панели по умолчанию (имена LibTab). */
val DEFAULT_NAV = listOf("HOME", "TRACKS", "ALBUMS", "ARTISTS", "PLAYLISTS")

@Immutable
data class AppSettings(
    val style: AppStyle = AppStyle.AURA,
    // Цвет
    val accentMode: AccentMode = AccentMode.COVER,
    val customAccent: Int = 0xFF9B5CFF.toInt(),
    val glow: Float = 0.75f,
    val animations: Boolean = true,
    // Партиклы
    val particles: Boolean = true,
    val particleIntensity: Float = 0.7f,
    /** Сдвиг партиклов относительно звука, мс. Подбирается под телефон и наушники. */
    val particleSyncMs: Int = 180,
    // Звук
    val eqEnabled: Boolean = false,
    val eqBands: List<Float> = List(EQ_BANDS) { 0f },
    val eqPreset: String = "Ровный",
    val customPresets: Map<String, List<Float>> = emptyMap(),
    val preampDb: Float = 0f,
    val balance: Float = 0f,
    val replayGain: Boolean = true,
    // Экран плеера
    val coverStyle: CoverStyle = CoverStyle.SQUARE,
    val coverScale: Float = 1f,
    val progressStyle: ProgressStyle = ProgressStyle.LINE,
    val coverMotion: CoverMotion = CoverMotion.BEAT,
    val backdrop: Backdrop = Backdrop.GLOW,
    val minimalMode: Boolean = false,
    val bottomNav: Boolean = true,
    val showAlbum: Boolean = true,
    val showFavorite: Boolean = true,
    val showShuffleRepeat: Boolean = true,
    val showQueueButton: Boolean = true,
    // Шрифт и стекло
    val font: FontChoice = FontChoice.SYSTEM,
    val glassBlur: Boolean = true,
    val glassLevel: GlassLevel = GlassLevel.BALANCED,
    val themeMode: ThemeMode = ThemeMode.STYLE,
    val twoPane: Boolean = true,
    // 1.3
    val parametric: Boolean = false,
    val peqFilters: List<PeqFilter> = emptyList(),
    val peqName: String = "",
    val callAction: CallAction = CallAction.PAUSE_RESUME,
    val duckAction: DuckAction = DuckAction.DUCK,
    val mixWithOthers: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    val language: String = "ru",
    val carMode: Boolean = false,
    /** Ночные стили: нарисованная сцена вместо обложки. */
    val nightScene: Boolean = false,
    /** «Живая ночь»: плывущие облака, мерцающие звёзды, созвездие у играющего трека. */
    val liveNight: Boolean = true,
    /** «Живая ночь» и в остальных стилях. */
    val liveNightAll: Boolean = false,
    /** Свой фон: путь к картинке в папке приложения («» — нет). */
    val customBg: String = "",
    /** Затемнение своего фона, 0..0.9. */
    val bgDim: Float = 0.45f,
    /** Размытие своего фона в dp (Android 12+). */
    val bgBlur: Float = 0f,
    /** 1.5: вся кастомизация внешнего вида (темы, расписание, конструктор плеера…). */
    val look: Look = Look(),
    val onlineFeatures: Boolean = true,
    // Гарнитура
    val headsetDouble: HeadsetAction = HeadsetAction.NEXT,
    val headsetTriple: HeadsetAction = HeadsetAction.PREVIOUS,
    val resumeOnConnect: Boolean = true,
    // Воспроизведение
    val crossfadeSec: Int = 0,
    val crossfadeInAlbum: Boolean = false,
    val fadeIn: Boolean = true,
    val smartShuffle: Boolean = true,
    val noRepeatHours: Int = 0,
    val continueAlbum: Boolean = true,
    // Тексты
    val lyricsFolder: String = "",
    /** Папка с .cue — большие файлы альбомов делятся на треки. */
    val cueFolder: String = "",
    // Медиатека
    val trackSort: TrackSort = TrackSort.ADDED,
    val particleShape: ParticleShape = ParticleShape.AUTO,
    val albumLayout: AlbumLayout = AlbumLayout.GRID2,
    val trackDensity: TrackDensity = TrackDensity.NORMAL,
    val artistCircles: Boolean = true,
    val backgroundAnalysis: Boolean = true,
    val autoContinue: Boolean = true,
    val favorites: Set<String> = emptySet(),
    val excludedFolders: Set<String> = emptySet(),
    // 1.0
    val deviceEq: Boolean = false,
    val deviceProfiles: Map<String, String> = emptyMap(),
    val autoLoudness: Boolean = true,
    // 2.1: эффекты в аудиопотоке
    val monoAudio: Boolean = false,
    /** Кроссфид для наушников: 0 — выкл, 1 — мягкий, 2 — средний, 3 — сильный. */
    val crossfeed: Int = 0,
    val nightMode: Boolean = false,
    val trimSilence: Boolean = false,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val resumeLong: Boolean = true,
    val notifButtons: Boolean = true,
    val coverGestures: Boolean = true,
    val oneHand: Boolean = false,
    val navTabs: List<String> = DEFAULT_NAV,
    val batterySaver: Boolean = true,
    val alarmEnabled: Boolean = false,
    val alarmHour: Int = 8,
    val alarmMinute: Int = 0,
    val alarmDays: Set<Int> = setOf(1, 2, 3, 4, 5),
    val alarmSource: String = "",
    val alarmRampSec: Int = 60,
    val backupFolder: String = "",
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val style = stringPreferencesKey("style")
        val accentMode = stringPreferencesKey("accent_mode")
        val customAccent = intPreferencesKey("custom_accent")
        val legacyFromCover = booleanPreferencesKey("color_from_cover")
        val glow = floatPreferencesKey("glow")
        val animations = booleanPreferencesKey("animations")
        val particles = booleanPreferencesKey("particles")
        val particleIntensity = floatPreferencesKey("particle_intensity")
        val particleSync = intPreferencesKey("particle_sync_ms")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqBands = stringPreferencesKey("eq_bands")
        val eqPreset = stringPreferencesKey("eq_preset")
        val customPresets = stringSetPreferencesKey("eq_custom_presets")
        val preamp = floatPreferencesKey("preamp_db")
        val balance = floatPreferencesKey("balance")
        val replayGain = booleanPreferencesKey("replay_gain")
        val coverStyle = stringPreferencesKey("cover_style")
        val coverScale = floatPreferencesKey("cover_scale")
        val progressStyle = stringPreferencesKey("progress_style")
        val coverMotion = stringPreferencesKey("cover_motion")
        val backdrop = stringPreferencesKey("backdrop")
        val minimal = booleanPreferencesKey("minimal_mode")
        val showAlbum = booleanPreferencesKey("show_album")
        val showFavorite = booleanPreferencesKey("show_favorite")
        val showShuffleRepeat = booleanPreferencesKey("show_shuffle_repeat")
        val showQueue = booleanPreferencesKey("show_queue")
        val font = stringPreferencesKey("font")
        val glassBlur = booleanPreferencesKey("glass_blur")
        val glassLevel = stringPreferencesKey("glass_level")
        val themeMode = stringPreferencesKey("theme_mode")
        val twoPane = booleanPreferencesKey("two_pane")
        val parametric = booleanPreferencesKey("eq_parametric")
        val peqFilters = stringPreferencesKey("peq_filters")
        val peqName = stringPreferencesKey("peq_name")
        val callAction = stringPreferencesKey("call_action")
        val duckAction = stringPreferencesKey("duck_action")
        val mixWithOthers = booleanPreferencesKey("mix_with_others")
        val searchHistory = stringPreferencesKey("search_history")
        val language = stringPreferencesKey("language")
        val carMode = booleanPreferencesKey("car_mode")
        val nightScene = booleanPreferencesKey("night_scene")
        val liveNight = booleanPreferencesKey("live_night")
        val liveNightAll = booleanPreferencesKey("live_night_all")
        val customBg = stringPreferencesKey("custom_bg")
        val bgDim = floatPreferencesKey("bg_dim")
        val bgBlur = floatPreferencesKey("bg_blur")
        val look = stringPreferencesKey("look")
        val onlineFeatures = booleanPreferencesKey("online_features")
        val bottomNav = booleanPreferencesKey("bottom_nav")
        val headsetDouble = stringPreferencesKey("headset_double")
        val headsetTriple = stringPreferencesKey("headset_triple")
        val resumeOnConnect = booleanPreferencesKey("resume_on_connect")
        val crossfade = intPreferencesKey("crossfade_sec")
        val crossfadeInAlbum = booleanPreferencesKey("crossfade_in_album")
        val fadeIn = booleanPreferencesKey("fade_in")
        val smartShuffle = booleanPreferencesKey("smart_shuffle")
        val noRepeat = intPreferencesKey("no_repeat_hours")
        val continueAlbum = booleanPreferencesKey("continue_album")
        val lyricsFolder = stringPreferencesKey("lyrics_folder")
        val cueFolder = stringPreferencesKey("cue_folder")
        val trackSort = stringPreferencesKey("track_sort")
        val particleShape = stringPreferencesKey("particle_shape")
        val albumLayout = stringPreferencesKey("album_layout")
        val trackDensity = stringPreferencesKey("track_density")
        val artistCircles = booleanPreferencesKey("artist_circles")
        val bgAnalysis = booleanPreferencesKey("background_analysis")
        val autoContinue = booleanPreferencesKey("auto_continue")
        val favorites = stringSetPreferencesKey("favorites")
        val excluded = stringSetPreferencesKey("excluded_folders")
        val deviceEq = booleanPreferencesKey("device_eq")
        val deviceProfiles = stringSetPreferencesKey("device_profiles")
        val autoLoudness = booleanPreferencesKey("auto_loudness")
        val monoAudio = booleanPreferencesKey("mono_audio")
        val crossfeed = intPreferencesKey("crossfeed")
        val nightMode = booleanPreferencesKey("night_mode")
        val trimSilence = booleanPreferencesKey("trim_silence")
        val speed = floatPreferencesKey("speed")
        val pitch = floatPreferencesKey("pitch")
        val resumeLong = booleanPreferencesKey("resume_long")
        val notifButtons = booleanPreferencesKey("notif_buttons")
        val coverGestures = booleanPreferencesKey("cover_gestures")
        val oneHand = booleanPreferencesKey("one_hand")
        val navTabs = stringPreferencesKey("nav_tabs")
        val batterySaver = booleanPreferencesKey("battery_saver")
        val alarmEnabled = booleanPreferencesKey("alarm_enabled")
        val alarmHour = intPreferencesKey("alarm_hour")
        val alarmMinute = intPreferencesKey("alarm_minute")
        val alarmDays = stringSetPreferencesKey("alarm_days")
        val alarmSource = stringPreferencesKey("alarm_source")
        val alarmRampSec = intPreferencesKey("alarm_ramp")
        val backupFolder = stringPreferencesKey("backup_folder")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    private fun parseBands(s: String?): List<Float> {
        val list = s?.split(',')?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
        return if (list.size == EQ_BANDS) list else List(EQ_BANDS) { 0f }
    }

    private fun Preferences.toSettings(): AppSettings {
        val legacyCover = this[Keys.legacyFromCover]
        return AppSettings(
            style = this[Keys.style]?.let { n -> AppStyle.entries.firstOrNull { it.name == n } } ?: AppStyle.AURA,
            accentMode = this[Keys.accentMode]?.let { n -> AccentMode.entries.firstOrNull { it.name == n } }
                ?: if (legacyCover == false) AccentMode.CUSTOM else AccentMode.COVER,
            customAccent = this[Keys.customAccent] ?: 0xFF9B5CFF.toInt(),
            glow = this[Keys.glow] ?: 0.75f,
            animations = this[Keys.animations] ?: true,
            particles = this[Keys.particles] ?: true,
            particleIntensity = this[Keys.particleIntensity] ?: 0.7f,
            particleSyncMs = this[Keys.particleSync] ?: 180,
            eqEnabled = this[Keys.eqEnabled] ?: false,
            eqBands = parseBands(this[Keys.eqBands]),
            eqPreset = this[Keys.eqPreset] ?: "Ровный",
            customPresets = (this[Keys.customPresets] ?: emptySet()).mapNotNull { line ->
                val name = line.substringBefore('=', "")
                val bands = parseBands(line.substringAfter('=', ""))
                if (name.isBlank()) null else name to bands
            }.toMap(),
            preampDb = this[Keys.preamp] ?: 0f,
            balance = this[Keys.balance] ?: 0f,
            replayGain = this[Keys.replayGain] ?: true,
            coverStyle = enumOr(this[Keys.coverStyle], CoverStyle.SQUARE),
            coverScale = this[Keys.coverScale] ?: 1f,
            progressStyle = enumOr(this[Keys.progressStyle], ProgressStyle.LINE),
            coverMotion = enumOr(this[Keys.coverMotion], CoverMotion.BEAT),
            backdrop = enumOr(this[Keys.backdrop], Backdrop.GLOW),
            minimalMode = this[Keys.minimal] ?: false,
            bottomNav = this[Keys.bottomNav] ?: true,
            showAlbum = this[Keys.showAlbum] ?: true,
            showFavorite = this[Keys.showFavorite] ?: true,
            showShuffleRepeat = this[Keys.showShuffleRepeat] ?: true,
            showQueueButton = this[Keys.showQueue] ?: true,
            font = enumOr(this[Keys.font], FontChoice.SYSTEM),
            glassBlur = this[Keys.glassBlur] ?: true,
            glassLevel = enumOr(this[Keys.glassLevel], GlassLevel.BALANCED),
            themeMode = enumOr(this[Keys.themeMode], ThemeMode.STYLE),
            twoPane = this[Keys.twoPane] ?: true,
            parametric = this[Keys.parametric] ?: false,
            peqFilters = PeqFilter.decodeList(this[Keys.peqFilters]),
            peqName = this[Keys.peqName] ?: "",
            callAction = enumOr(this[Keys.callAction], CallAction.PAUSE_RESUME),
            duckAction = enumOr(this[Keys.duckAction], DuckAction.DUCK),
            mixWithOthers = this[Keys.mixWithOthers] ?: false,
            searchHistory = this[Keys.searchHistory]?.split('\u0001')?.filter { it.isNotBlank() } ?: emptyList(),
            language = this[Keys.language] ?: "ru",
            carMode = this[Keys.carMode] ?: false,
            nightScene = this[Keys.nightScene] ?: false,
            liveNight = this[Keys.liveNight] ?: true,
            liveNightAll = this[Keys.liveNightAll] ?: false,
            customBg = this[Keys.customBg] ?: "",
            bgDim = this[Keys.bgDim] ?: 0.45f,
            bgBlur = this[Keys.bgBlur] ?: 0f,
            look = Look.decode(this[Keys.look]),
            onlineFeatures = this[Keys.onlineFeatures] ?: true,
            headsetDouble = enumOr(this[Keys.headsetDouble], HeadsetAction.NEXT),
            headsetTriple = enumOr(this[Keys.headsetTriple], HeadsetAction.PREVIOUS),
            resumeOnConnect = this[Keys.resumeOnConnect] ?: true,
            crossfadeSec = this[Keys.crossfade] ?: 0,
            crossfadeInAlbum = this[Keys.crossfadeInAlbum] ?: false,
            fadeIn = this[Keys.fadeIn] ?: true,
            smartShuffle = this[Keys.smartShuffle] ?: true,
            noRepeatHours = this[Keys.noRepeat] ?: 0,
            continueAlbum = this[Keys.continueAlbum] ?: true,
            lyricsFolder = this[Keys.lyricsFolder] ?: "",
            cueFolder = this[Keys.cueFolder] ?: "",
            trackSort = enumOr(this[Keys.trackSort], TrackSort.ADDED),
            particleShape = enumOr(this[Keys.particleShape], ParticleShape.AUTO),
            albumLayout = enumOr(this[Keys.albumLayout], AlbumLayout.GRID2),
            trackDensity = enumOr(this[Keys.trackDensity], TrackDensity.NORMAL),
            artistCircles = this[Keys.artistCircles] ?: true,
            backgroundAnalysis = this[Keys.bgAnalysis] ?: true,
            autoContinue = this[Keys.autoContinue] ?: true,
            favorites = this[Keys.favorites] ?: emptySet(),
            excludedFolders = this[Keys.excluded] ?: emptySet(),
            deviceEq = this[Keys.deviceEq] ?: false,
            deviceProfiles = (this[Keys.deviceProfiles] ?: emptySet()).mapNotNull { e -> e.split('\u0001', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap(),
            autoLoudness = this[Keys.autoLoudness] ?: true,
            monoAudio = this[Keys.monoAudio] ?: false,
            crossfeed = (this[Keys.crossfeed] ?: 0).coerceIn(0, 3),
            nightMode = this[Keys.nightMode] ?: false,
            trimSilence = this[Keys.trimSilence] ?: false,
            speed = this[Keys.speed] ?: 1f,
            pitch = this[Keys.pitch] ?: 1f,
            resumeLong = this[Keys.resumeLong] ?: true,
            notifButtons = this[Keys.notifButtons] ?: true,
            coverGestures = this[Keys.coverGestures] ?: true,
            oneHand = this[Keys.oneHand] ?: false,
            navTabs = this[Keys.navTabs]?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: DEFAULT_NAV,
            batterySaver = this[Keys.batterySaver] ?: true,
            alarmEnabled = this[Keys.alarmEnabled] ?: false,
            alarmHour = this[Keys.alarmHour] ?: 8,
            alarmMinute = this[Keys.alarmMinute] ?: 0,
            alarmDays = this[Keys.alarmDays]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: setOf(1, 2, 3, 4, 5),
            alarmSource = this[Keys.alarmSource] ?: "",
            alarmRampSec = this[Keys.alarmRampSec] ?: 60,
            backupFolder = this[Keys.backupFolder] ?: "",
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(p.toSettings())
            p[Keys.style] = n.style.name
            p[Keys.accentMode] = n.accentMode.name
            p[Keys.customAccent] = n.customAccent
            p[Keys.glow] = n.glow
            p[Keys.animations] = n.animations
            p[Keys.particles] = n.particles
            p[Keys.particleIntensity] = n.particleIntensity
            p[Keys.particleSync] = n.particleSyncMs
            p[Keys.eqEnabled] = n.eqEnabled
            p[Keys.eqBands] = n.eqBands.joinToString(",")
            p[Keys.eqPreset] = n.eqPreset
            p[Keys.customPresets] = n.customPresets.map { (k, v) -> "${k.replace("=", "-")}=${v.joinToString(",")}" }.toSet()
            p[Keys.preamp] = n.preampDb
            p[Keys.balance] = n.balance
            p[Keys.replayGain] = n.replayGain
            p[Keys.coverStyle] = n.coverStyle.name
            p[Keys.coverScale] = n.coverScale
            p[Keys.progressStyle] = n.progressStyle.name
            p[Keys.coverMotion] = n.coverMotion.name
            p[Keys.backdrop] = n.backdrop.name
            p[Keys.minimal] = n.minimalMode
            p[Keys.bottomNav] = n.bottomNav
            p[Keys.showAlbum] = n.showAlbum
            p[Keys.showFavorite] = n.showFavorite
            p[Keys.showShuffleRepeat] = n.showShuffleRepeat
            p[Keys.showQueue] = n.showQueueButton
            p[Keys.font] = n.font.name
            p[Keys.glassBlur] = n.glassBlur
            p[Keys.glassLevel] = n.glassLevel.name
            p[Keys.themeMode] = n.themeMode.name
            p[Keys.twoPane] = n.twoPane
            p[Keys.parametric] = n.parametric
            p[Keys.peqFilters] = PeqFilter.encodeList(n.peqFilters)
            p[Keys.peqName] = n.peqName
            p[Keys.callAction] = n.callAction.name
            p[Keys.duckAction] = n.duckAction.name
            p[Keys.mixWithOthers] = n.mixWithOthers
            p[Keys.searchHistory] = n.searchHistory.joinToString("\u0001")
            p[Keys.language] = n.language
            p[Keys.carMode] = n.carMode
            p[Keys.nightScene] = n.nightScene
            p[Keys.liveNight] = n.liveNight
            p[Keys.liveNightAll] = n.liveNightAll
            p[Keys.customBg] = n.customBg
            p[Keys.bgDim] = n.bgDim
            p[Keys.bgBlur] = n.bgBlur
            p[Keys.look] = n.look.encode()
            p[Keys.onlineFeatures] = n.onlineFeatures
            p[Keys.headsetDouble] = n.headsetDouble.name
            p[Keys.headsetTriple] = n.headsetTriple.name
            p[Keys.resumeOnConnect] = n.resumeOnConnect
            p[Keys.crossfade] = n.crossfadeSec
            p[Keys.crossfadeInAlbum] = n.crossfadeInAlbum
            p[Keys.fadeIn] = n.fadeIn
            p[Keys.smartShuffle] = n.smartShuffle
            p[Keys.noRepeat] = n.noRepeatHours
            p[Keys.continueAlbum] = n.continueAlbum
            p[Keys.lyricsFolder] = n.lyricsFolder
            p[Keys.cueFolder] = n.cueFolder
            p[Keys.trackSort] = n.trackSort.name
            p[Keys.particleShape] = n.particleShape.name
            p[Keys.albumLayout] = n.albumLayout.name
            p[Keys.trackDensity] = n.trackDensity.name
            p[Keys.artistCircles] = n.artistCircles
            p[Keys.bgAnalysis] = n.backgroundAnalysis
            p[Keys.autoContinue] = n.autoContinue
            p[Keys.favorites] = n.favorites
            p[Keys.excluded] = n.excludedFolders
            p[Keys.deviceEq] = n.deviceEq
            p[Keys.deviceProfiles] = n.deviceProfiles.map { (k, v) -> k + '\u0001' + v }.toSet()
            p[Keys.autoLoudness] = n.autoLoudness
            p[Keys.monoAudio] = n.monoAudio
            p[Keys.crossfeed] = n.crossfeed
            p[Keys.nightMode] = n.nightMode
            p[Keys.trimSilence] = n.trimSilence
            p[Keys.speed] = n.speed
            p[Keys.pitch] = n.pitch
            p[Keys.resumeLong] = n.resumeLong
            p[Keys.notifButtons] = n.notifButtons
            p[Keys.coverGestures] = n.coverGestures
            p[Keys.oneHand] = n.oneHand
            p[Keys.navTabs] = n.navTabs.joinToString(",")
            p[Keys.batterySaver] = n.batterySaver
            p[Keys.alarmEnabled] = n.alarmEnabled
            p[Keys.alarmHour] = n.alarmHour
            p[Keys.alarmMinute] = n.alarmMinute
            p[Keys.alarmDays] = n.alarmDays.map { it.toString() }.toSet()
            p[Keys.alarmSource] = n.alarmSource
            p[Keys.alarmRampSec] = n.alarmRampSec
            p[Keys.backupFolder] = n.backupFolder
        }
    }

    suspend fun toggleFavorite(trackId: Long) = update { s ->
        val key = trackId.toString()
        s.copy(favorites = if (key in s.favorites) s.favorites - key else s.favorites + key)
    }
}

/** Встроенные пресеты эквалайзера (31 Гц … 16 кГц, в дБ). */
val EQ_PRESETS: Map<String, List<Float>> = linkedMapOf(
    "Ровный" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Бас" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Мощный бас" to listOf(9f, 7f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f),
    "Вокал" to listOf(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f, -1f),
    "Рок" to listOf(5f, 4f, 2f, -1f, -2f, -1f, 2f, 3f, 4f, 4f),
    "Электроника" to listOf(6f, 5f, 2f, 0f, -2f, 1f, 0f, 2f, 4f, 5f),
    "Хип-хоп" to listOf(7f, 6f, 3f, 1f, -1f, -1f, 1f, 0f, 2f, 3f),
    "Классика" to listOf(3f, 2f, 1f, 0f, -1f, -1f, 0f, 2f, 3f, 4f),
    "Акустика" to listOf(3f, 2f, 1f, 1f, 2f, 2f, 3f, 3f, 2f, 1f),
    "Яркий" to listOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f),
)
