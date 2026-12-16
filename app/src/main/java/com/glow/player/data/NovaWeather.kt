package com.glow.player.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Погода «сейчас» из NovaPrism. [condition] — имя типа погоды NovaPrism (CLEAR, RAIN, SNOW…). */
data class NovaNow(
    val city: String,
    val fetchedAt: Long,
    val temperature: Double?,
    val apparent: Double?,
    val condition: String,
    val isDay: Boolean,
    val wind: Double?,
    val precipProb: Double?,
)

/** Погода одного дня (архив ERA5 или прогноз NovaPrism). */
data class NovaDay(val date: LocalDate, val condition: String, val tmax: Double?, val tmin: Double?, val precip: Double?)

/** Музыка в погоду за год: сколько дней такой погоды, сколько прослушиваний, любимый трек. */
data class WeatherMusic(val group: WeatherGroup, val days: Int, val plays: Int, val top: Track?, val topCount: Int)

enum class WeatherGroup(val title: String) {
    CLEAR("Ясно"),
    CLOUDY("Облачно"),
    RAIN("Дождь"),
    SNOW("Снег"),
    STORM("Гроза"),
    FOG("Туман"),
}

/**
 * Связь с погодным приложением NovaPrism (2.3). NovaPrism отдаёт погоду только Glow с той же подписью
 * и только если в нём включено «Делиться погодой с Glow». Договор — GlowLink.kt в NovaPrism: менять вместе.
 */
object NovaWeather {
    const val PACKAGE = "com.novaprism.app"
    private const val AUTHORITY = "com.novaprism.app.weather"
    private val CURRENT: Uri = Uri.parse("content://$AUTHORITY/current")
    private val DAYS: Uri = Uri.parse("content://$AUTHORITY/days")

    /** Запуск из NovaPrism: «музыка под погоду». */
    const val EXTRA_WEATHER_MIX = "glow_weather_mix"

    fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun open(context: Context) {
        val i = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
        }
    }

    /** Погода сейчас; null — NovaPrism нет, доступ выключен или прогноза ещё нет. */
    suspend fun current(context: Context): NovaNow? = withContext(Dispatchers.IO) {
        query(context, CURRENT) { c ->
            if (!c.moveToFirst()) return@query null
            NovaNow(
                city = c.str("city").orEmpty(),
                fetchedAt = c.long("fetched_at") ?: 0L,
                temperature = c.dbl("temperature"),
                apparent = c.dbl("apparent"),
                condition = c.str("condition") ?: "UNKNOWN",
                isDay = (c.long("is_day") ?: 1L) != 0L,
                wind = c.dbl("wind"),
                precipProb = c.dbl("precip_prob"),
            )
        }
    }

    /** Погода по дням за последний год. Пусто — нет NovaPrism, доступ выключен или архив ещё не загружен. */
    suspend fun days(context: Context): List<NovaDay> = withContext(Dispatchers.IO) {
        query(context, DAYS) { c ->
            val out = ArrayList<NovaDay>(c.count)
            while (c.moveToNext()) {
                val date = c.str("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
                out += NovaDay(date, c.str("condition") ?: "UNKNOWN", c.dbl("tmax"), c.dbl("tmin"), c.dbl("precip"))
            }
            out
        } ?: emptyList()
    }

    fun group(condition: String): WeatherGroup? = when (condition) {
        "CLEAR", "MAINLY_CLEAR" -> WeatherGroup.CLEAR
        "PARTLY_CLOUDY", "OVERCAST" -> WeatherGroup.CLOUDY
        "FOG" -> WeatherGroup.FOG
        "DRIZZLE", "FREEZING_DRIZZLE", "RAIN", "FREEZING_RAIN", "SHOWERS", "SLEET" -> WeatherGroup.RAIN
        "SNOW", "SNOW_GRAINS", "SNOW_SHOWERS" -> WeatherGroup.SNOW
        "THUNDERSTORM", "THUNDERSTORM_HAIL" -> WeatherGroup.STORM
        else -> null
    }

    /** Подпись погоды по-русски (перевод — через I18n). */
    fun label(condition: String): String = when (condition) {
        "CLEAR" -> "Ясно"
        "MAINLY_CLEAR" -> "Почти ясно"
        "PARTLY_CLOUDY" -> "Переменная облачность"
        "OVERCAST" -> "Пасмурно"
        "FOG" -> "Туман"
        "DRIZZLE", "FREEZING_DRIZZLE" -> "Морось"
        "RAIN", "FREEZING_RAIN" -> "Дождь"
        "SHOWERS" -> "Ливень"
        "SLEET" -> "Мокрый снег"
        "SNOW", "SNOW_GRAINS", "SNOW_SHOWERS" -> "Снег"
        "THUNDERSTORM", "THUNDERSTORM_HAIL" -> "Гроза"
        else -> "Погода"
    }

    /**
     * Настроение музыки под погоду: гроза — плотное, дождь — расслабленное (ночью — мрачное),
     * снег и туман — спокойное, ясный день — светлое, жара — энергичное.
     */
    fun mood(now: NovaNow): Mood {
        val t = now.temperature ?: 15.0
        return when (group(now.condition)) {
            WeatherGroup.STORM -> Mood.AGGRESSIVE
            WeatherGroup.RAIN -> if (now.isDay) Mood.RELAXED else Mood.DARK
            WeatherGroup.SNOW, WeatherGroup.FOG -> Mood.CALM
            WeatherGroup.CLOUDY -> if (now.isDay) Mood.RELAXED else Mood.DARK
            WeatherGroup.CLEAR -> when {
                !now.isDay -> Mood.CALM
                t >= 25.0 -> Mood.ENERGETIC
                else -> Mood.BRIGHT
            }
            null -> Mood.CALM
        }
    }

    /**
     * Музыка под погоду: треки нужного настроения (после анализа библиотеки); если их мало —
     * то, что ты слушаешь в это время суток; если и истории нет — вся библиотека вперемешку.
     */
    fun mix(mood: Mood, moodTracks: List<Track>, history: List<PlayEvent>, tracks: List<Track>): List<Track> {
        if (moodTracks.size >= MIN_MIX) return moodTracks.take(MIX_SIZE)
        val byId = tracks.associateBy { it.id }
        val time = Insights.timeMix(history, byId, TimeSlot.now(), MIX_SIZE)
        if (time.size >= MIN_MIX) return (moodTracks + time).distinctBy { it.id }.take(MIX_SIZE)
        return (moodTracks + tracks.shuffled()).distinctBy { it.id }.take(MIX_SIZE)
    }

    /** Музыка года по погоде: прослушивания каждого дня относим к погоде этого дня. */
    fun yearMusic(history: List<PlayEvent>, days: List<NovaDay>, byId: Map<Long, Track>, zone: ZoneId = ZoneId.systemDefault()): List<WeatherMusic> {
        if (days.isEmpty()) return emptyList()
        val weather = HashMap<LocalDate, WeatherGroup>()
        days.forEach { d -> group(d.condition)?.let { weather[d.date] = it } }
        val dayCount = weather.values.groupingBy { it }.eachCount()
        val plays = HashMap<WeatherGroup, Int>()
        val perTrack = HashMap<WeatherGroup, HashMap<Long, Int>>()
        for (e in history) {
            val date = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
            val g = weather[date] ?: continue
            plays[g] = (plays[g] ?: 0) + 1
            val m = perTrack.getOrPut(g) { HashMap() }
            m[e.trackId] = (m[e.trackId] ?: 0) + 1
        }
        return WeatherGroup.entries.mapNotNull { g ->
            val n = dayCount[g] ?: return@mapNotNull null
            val best = perTrack[g]?.entries?.filter { byId.containsKey(it.key) }?.maxByOrNull { it.value }
            WeatherMusic(g, n, plays[g] ?: 0, best?.let { byId[it.key] }, best?.value ?: 0)
        }.sortedByDescending { it.plays }
    }

    private fun <T> query(context: Context, uri: Uri, read: (Cursor) -> T?): T? = try {
        context.contentResolver.query(uri, null, null, null, null)?.use(read)
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    private fun Cursor.idx(name: String) = getColumnIndex(name).takeIf { it >= 0 }
    private fun Cursor.str(name: String): String? = idx(name)?.takeIf { !isNull(it) }?.let { getString(it) }
    private fun Cursor.dbl(name: String): Double? = idx(name)?.takeIf { !isNull(it) }?.let { getDouble(it) }
    private fun Cursor.long(name: String): Long? = idx(name)?.takeIf { !isNull(it) }?.let { getLong(it) }

    private const val MIN_MIX = 8
    private const val MIX_SIZE = 50
}
