package com.glow.player.playback

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.glow.player.data.AppSettings
import com.glow.player.data.EQ_BANDS
import com.glow.player.data.HeadsetAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Параметры звука, которые читает обработчик в аудиопотоке.
 * Сервис и интерфейс живут в одном процессе, поэтому достаточно общего объекта.
 */
object AudioFx {
    val FREQUENCIES = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val LABELS = listOf("31", "62", "125", "250", "500", "1к", "2к", "4к", "8к", "16к")

    @Volatile var eqEnabled = false
    /** Bit-perfect на USB-ЦАП: звук идёт без обработки (эквалайзер, громкость, баланс выключены). */
    @Volatile var bitPerfect = false
    /** Что сейчас реально выставлено на ЦАП (для показа в настройках). */
    val bitPerfectInfo = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Параметрический режим: свои фильтры вместо 10 полос (в том числе из AutoEQ). */
    @Volatile var parametric = false
    @Volatile var peq: List<com.glow.player.data.PeqFilter> = emptyList()
    @Volatile var bands: FloatArray = FloatArray(EQ_BANDS)
    @Volatile var preampDb = 0f
    @Volatile var balance = 0f
    @Volatile var replayGainEnabled = true
    @Volatile var replayGainDb = 0f
    /** Нормализация без тегов: усиление из анализа громкости трека. */
    @Volatile var autoLoudness = true
    @Volatile var autoGainDb = 0f
    /** У текущего трека есть свой тег ReplayGain — авто-нормализация не нужна. */
    @Volatile var hasReplayGain = false
    @Volatile var analysisEnabled = true

    // 2.1: эффекты (как в Rust-ядре ПК): моно, кроссфид, ночной режим.
    @Volatile var mono = false
    @Volatile var crossfeed = 0
    @Volatile var night = false
    /** 2.4: «Чёткие диалоги» — только для звука видео. */
    @Volatile var videoDialog = false
    /** Громкость трека по EBU R128 известна — [autoGainDb] посчитан по ней (цель −18 LUFS). */
    @Volatile var r128Known = false

    // Не про звук, но тоже нужно сервису без интерфейса.
    @Volatile var headsetDouble = HeadsetAction.NEXT
    @Volatile var headsetTriple = HeadsetAction.PREVIOUS
    @Volatile var resumeOnConnect = true

    // Переходы между треками.
    @Volatile var crossfadeSec = 0
    @Volatile var crossfadeInAlbum = false
    @Volatile var fadeIn = true

    /** Растёт при каждом изменении полос — обработчик пересчитывает фильтры. */
    @Volatile var version = 0
        private set

    fun apply(s: AppSettings) {
        eqEnabled = s.eqEnabled
        bands = s.eqBands.toFloatArray()
        parametric = s.parametric
        peq = s.peqFilters
        preampDb = s.preampDb
        balance = s.balance
        replayGainEnabled = s.replayGain
        autoLoudness = s.autoLoudness
        mono = s.monoAudio
        crossfeed = s.crossfeed
        night = s.nightMode
        analysisEnabled = true
        headsetDouble = s.headsetDouble
        headsetTriple = s.headsetTriple
        resumeOnConnect = s.resumeOnConnect
        crossfadeSec = s.crossfadeSec
        crossfadeInAlbum = s.crossfadeInAlbum
        fadeIn = s.fadeIn
        version++
    }

    /** Мгновенный предпросмотр, пока тянешь ползунок (до сохранения в настройки). */
    fun preview(
        bands: FloatArray? = null,
        preamp: Float? = null,
        balance: Float? = null,
        enabled: Boolean? = null,
        peq: List<com.glow.player.data.PeqFilter>? = null,
        parametric: Boolean? = null,
    ) {
        peq?.let { this.peq = it }
        parametric?.let { this.parametric = it }
        bands?.let { this.bands = it }
        preamp?.let { preampDb = it }
        balance?.let { this.balance = it }
        enabled?.let { eqEnabled = it }
        version++
    }

    private val _fileInfo = MutableStateFlow<StreamInfo?>(null)
    val fileInfo: StateFlow<StreamInfo?> = _fileInfo
    fun setStreamInfo(info: StreamInfo?) {
        _fileInfo.value = info
    }
}

/** Что известно о текущем потоке из декодера. */
@Immutable
data class StreamInfo(
    val mediaId: String,
    val mime: String?,
    val sampleRate: Int,
    val channels: Int,
    val bitrate: Int,
    val replayGainDb: Float?,
)

/** Текущий трек для виджета и плитки (когда интерфейса нет). */
@Immutable
data class NowPlayingInfo(
    val trackId: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
)

/** Текст песни, встроенный в файл (USLT / LYRICS), для текущего трека. */
@Immutable
data class EmbeddedLyrics(val mediaId: String, val text: String)

object LyricsBus {
    val embedded = MutableStateFlow<EmbeddedLyrics?>(null)
}

object NowPlaying {
    val state = MutableStateFlow<NowPlayingInfo?>(null)
}

/**
 * Мост «звук → картинка». Обработчик пишет кадры анализа (уровень, бас, удар)
 * с отметкой времени, интерфейс читает их с задержкой, равной задержке вывода звука.
 * Кольцевой буфер без блокировок: потеря кадра не страшна, это просто визуал.
 */
object BeatBus {
    private const val N = 512
    /** Число полос спектра (логарифмически от ~40 Гц до ~16 кГц). */
    const val BANDS = 32
    private val at = LongArray(N)
    private val level = FloatArray(N)
    private val bass = FloatArray(N)
    private val beat = FloatArray(N)
    private val spectrum = Array(N) { FloatArray(BANDS) }
    @Volatile private var head = 0L

    fun push(timeNanos: Long, lvl: Float, bs: Float, bt: Float, spec: FloatArray? = null) {
        val i = (head % N).toInt()
        at[i] = timeNanos
        level[i] = lvl
        bass[i] = bs
        beat[i] = bt
        if (spec != null) System.arraycopy(spec, 0, spectrum[i], 0, BANDS)
        head++
    }

    class Sample {
        var level = 0f
        var bass = 0f
        var beat = 0f
        var fresh = false
        val spectrum = FloatArray(BANDS)
    }

    /** Собирает кадры со временем в (from, to]: самый сильный удар и последний уровень. */
    fun read(fromNanos: Long, toNanos: Long, out: Sample) {
        out.beat = 0f
        out.fresh = false
        val h = head
        var k = h - 1
        var steps = 0
        while (k >= 0 && steps < N - 1) {
            val i = (k % N).toInt()
            val t = at[i]
            if (t <= fromNanos) break
            if (t <= toNanos) {
                if (beat[i] > out.beat) out.beat = beat[i]
                if (!out.fresh) {
                    out.level = level[i]
                    out.bass = bass[i]
                    System.arraycopy(spectrum[i], 0, out.spectrum, 0, BANDS)
                    out.fresh = true
                }
            }
            k--
            steps++
        }
    }
}


/** Устройство вывода звука: динамик, проводные или Bluetooth-наушники. */
@Immutable
data class OutputDevice(val key: String, val name: String, val kind: String, val id: Int)

/** Текущий маршрут звука и список доступных выходов. Пишет сервис, читает интерфейс. */
object AudioRoute {
    val current = MutableStateFlow<OutputDevice?>(null)
    val available = MutableStateFlow<List<OutputDevice>>(emptyList())
    /** Выход, выбранный вручную (null — как решит система). */
    val preferredId = MutableStateFlow<Int?>(null)
}

/** Профиль эквалайзера для устройства: «вкл;пресет;предусиление;полосы». */
object EqProfile {
    fun encode(s: AppSettings): String =
        listOf(
            s.eqEnabled.toString(), s.eqPreset.replace(";", ","), s.preampDb.toString(), s.eqBands.joinToString(","),
            s.parametric.toString(), com.glow.player.data.PeqFilter.encodeList(s.peqFilters).replace(";", "|"), s.peqName.replace(";", ","),
            // 2.5: кроссфид нужен только наушникам, баланс у каждых свой.
            s.balance.toString(), s.crossfeed.toString(),
        ).joinToString(";")

    fun apply(s: AppSettings, profile: String): AppSettings {
        val p = profile.split(";")
        if (p.size < 4) return s
        val bands = p[3].split(",").mapNotNull { it.toFloatOrNull() }
        return s.copy(
            eqEnabled = p[0].toBooleanStrictOrNull() ?: s.eqEnabled,
            eqPreset = p[1],
            preampDb = p[2].toFloatOrNull() ?: s.preampDb,
            eqBands = if (bands.size == EQ_BANDS) bands else s.eqBands,
            parametric = p.getOrNull(4)?.toBooleanStrictOrNull() ?: s.parametric,
            peqFilters = p.getOrNull(5)?.let { com.glow.player.data.PeqFilter.decodeList(it.replace("|", ";")) } ?: s.peqFilters,
            peqName = p.getOrNull(6) ?: s.peqName,
            balance = p.getOrNull(7)?.toFloatOrNull() ?: s.balance,
            crossfeed = p.getOrNull(8)?.toIntOrNull() ?: s.crossfeed,
        )
    }

    fun sameEq(a: AppSettings, b: AppSettings) =
        a.eqEnabled == b.eqEnabled && a.eqBands == b.eqBands && a.eqPreset == b.eqPreset && a.preampDb == b.preampDb &&
            a.parametric == b.parametric && a.peqFilters == b.peqFilters && a.balance == b.balance && a.crossfeed == b.crossfeed
}

/**
 * 2.5: свой эквалайзер у каждых наушников. Профили лежат в [AppSettings.deviceProfiles] по ключу устройства,
 * под [COMMON] — общий звук: он играет на всех устройствах, у которых своего нет.
 * Поэтому колонка или чужие наушники не получают звук, настроенный под другие.
 */
object DeviceEq {
    const val COMMON = "*"

    /** Устройства со своим звуком. */
    fun own(s: AppSettings): List<String> = if (s.deviceEq) s.deviceProfiles.keys.filter { it != COMMON }.sorted() else emptyList()

    fun has(s: AppSettings, key: String?): Boolean = s.deviceEq && key != null && key in s.deviceProfiles

    fun nameOf(key: String): String = key.substringAfter(':')

    /** Включить свой звук для устройства: начинаем с того, что играет сейчас. */
    fun enable(s: AppSettings, key: String): AppSettings {
        val now = EqProfile.encode(s)
        // Старые профили от выключенного режима не теряем: включил снова — вернулись.
        val profiles = if (s.deviceEq) s.deviceProfiles else s.deviceProfiles - COMMON
        val mine = profiles[key]
        val next = s.copy(deviceEq = true, deviceProfiles = (if (COMMON in profiles) profiles else profiles + (COMMON to now)) + (key to (mine ?: now)))
        return if (mine != null) EqProfile.apply(next, mine) else next
    }

    /** Вернуть устройству общий звук. */
    fun disable(s: AppSettings, key: String, current: Boolean): AppSettings {
        val left = s.deviceProfiles - key
        val common = left[COMMON]
        val next = s.copy(deviceProfiles = left, deviceEq = left.keys.any { it != COMMON })
        return if (current && common != null) EqProfile.apply(next, common) else next
    }

    /** Человек поменял звук: запоминаем за тем, чьё это — за устройством или за общим. */
    fun edited(old: AppSettings, new: AppSettings, key: String?): AppSettings {
        if (!new.deviceEq || !old.deviceEq || key == null || EqProfile.sameEq(old, new)) return new
        val to = if (key in new.deviceProfiles) key else COMMON
        return new.copy(deviceProfiles = new.deviceProfiles + (to to EqProfile.encode(new)))
    }

    /** Подключилось устройство [key]: какой звук включить (null — оставить как есть). */
    fun onConnect(s: AppSettings, key: String): AppSettings? {
        if (!s.deviceEq) return null
        val next = EqProfile.apply(s, s.deviceProfiles[key] ?: s.deviceProfiles[COMMON] ?: return null)
        return next.takeIf { !EqProfile.sameEq(s, it) }
    }
}
