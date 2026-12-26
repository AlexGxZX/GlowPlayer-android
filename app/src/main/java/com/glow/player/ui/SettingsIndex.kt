package com.glow.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.dp
import com.glow.player.data.Fuzzy

/**
 * 2.5: поиск по настройкам. Список ведётся руками: добавил строку в настройки — добавь её и сюда.
 */
object SettingsIndex {
    /** [row] — у строки есть своё место на экране (SwitchRow, LinkRow), иначе прокручиваем к заголовку секции. */
    class Found(val title: String, val section: String, val row: Boolean, val words: String)

    val all = listOf(
        Found("Стиль", "Стиль", false, "тема, вид, дизайн, glass, стекло, оформление"),
        Found("Material 3", "Material 3", false, "тема, вид"),
        Found("Минимализм", "Минимализм", false, "стиль, простой"),
        Found("Ночь", "Ночь", false, "стиль, звёзды, луна"),
        Found("Нарисованная сцена вместо обложки", "Ночь", true, ""),
        Found("Живая ночь", "Ночь", true, "облака, звёзды"),
        Found("Живая ночь в других стилях", "Ночь", true, ""),
        Found("Тема", "Тема", false, "светлая, тёмная, ночная"),
        Found("Акцентный цвет", "Акцентный цвет", false, "цвет, палитра"),
        Found("Сила свечения", "Акцентный цвет", false, "glow"),
        Found("Шрифт", "Шрифт", false, "буквы, пиксельный, размер"),
        Found("Интенсивность стекла", "Шрифт", false, "прозрачность"),
        Found("Размытие под стеклом", "Шрифт", true, ""),
        Found("Мои темы", "Мои темы", false, "своя тема, код темы, файл"),
        Found("Тема по расписанию", "Тема по расписанию", false, "утро, вечер"),
        Found("Свой фон", "Свой фон", false, "картинка, фото, обои"),
        Found("Иконка приложения", "Иконка приложения", false, "ярлык"),
        Found("Профили оформления", "Профили оформления", false, "сохранить вид"),
        Found("Цветовая схема из обложки", "Глубина и цвет", true, "цвет, фон"),
        Found("Режим «Глубина»", "Глубина и цвет", true, "объём, наклон"),
        Found("Смена альбома", "Глубина и цвет", false, "анимация"),
        Found("Свой экран плеера", "Экран плеера", true, "конструктор"),
        Found("Конструктор плеера", "Экран плеера", true, "кнопки, свой"),
        Found("Обложка", "Экран плеера", false, "винил, форма, круг"),
        Found("Размер обложки", "Экран плеера", false, ""),
        Found("Живая обложка", "Экран плеера", false, "вращение"),
        Found("Фон плеера", "Экран плеера", false, ""),
        Found("Полоса прогресса", "Экран плеера", false, "волна, перемотка"),
        Found("Минималистичный режим", "Экран плеера", true, ""),
        Found("Альбом под названием", "Экран плеера", true, ""),
        Found("Кнопка «В избранное»", "Экран плеера", true, "сердечко, лайк"),
        Found("Перемешать и повтор", "Экран плеера", true, "кнопки"),
        Found("Кнопка «Очередь»", "Экран плеера", true, ""),
        Found("Партиклы", "Партиклы в бит", true, "частицы, искры, эффекты"),
        Found("Синхронизация вспышек с музыкой", "Партиклы в бит", false, "задержка, bluetooth"),
        Found("Проба рук", "Песня в руках", true, "жесты, пластинка, диск, петля, slowed, nightcore, задержка, шаги"),
        Found("Плавные анимации", "Движение", true, ""),
        Found("Эффекты", "Эффекты", false, "реакция на музыку, переходы"),
        Found("Эквалайзер и звук", "Звук", true, "басы, частоты, eq"),
        Found("Эквалайзер для каждых наушников", "Устройства и громкость", true, "профиль, bluetooth, eq"),
        Found("Выравнивать громкость", "Устройства и громкость", true, "тихо, громко, r128, replaygain"),
        Found("Выход звука", "Устройства и громкость", true, "bluetooth, динамик, колонка"),
        Found("Два нажатия", "Гарнитура и наушники", false, "кнопка наушников"),
        Found("Три нажатия", "Гарнитура и наушники", false, "кнопка наушников"),
        Found("Продолжать при подключении", "Гарнитура и наушники", true, "bluetooth"),
        Found("Кроссфейд", "Воспроизведение", false, "плавный переход"),
        Found("Плавный старт", "Воспроизведение", true, ""),
        Found("Умное перемешивание", "Воспроизведение", true, "случайно, shuffle"),
        Found("Умный микс", "Воспроизведение", true, "темп, bpm, shuffle, перемешать"),
        Found("Не повторять трек", "Воспроизведение", false, ""),
        Found("Продолжить альбом", "Воспроизведение", true, ""),
        Found("Во время звонка", "Звонки и другие приложения", false, "телефон, пауза"),
        Found("Уведомления и навигатор", "Звонки и другие приложения", false, "приглушать"),
        Found("Играть вместе с другими", "Звонки и другие приложения", true, "игра, видео"),
        Found("Bit-perfect", "Звук на USB-ЦАП", true, "dac, цап, usb"),
        Found("Нижняя панель в медиатеке", "Вид медиатеки", false, "вкладки, меню"),
        Found("Альбомы", "Вид медиатеки", false, "сетка, список"),
        Found("Исполнители кругами", "Вид медиатеки", true, ""),
        Found("Список треков", "Список треков", false, "плотность, строки, обложки, плитка"),
        Found("Анализ музыки", "Анализ музыки", false, "настроение, темп"),
        Found("В фоне при зарядке", "Анализ музыки", true, ""),
        Found("Продолжать похожими", "Медиатека", true, "очередь, автоплей, радио"),
        Found("Пересканировать устройство", "Медиатека", false, "обновить, найти музыку, новые треки"),
        Found("Пропавшие треки", "Медиатека", true, ""),
        Found("Умные плейлисты", "Медиатека", true, "правила"),
        Found("Папка с CUE", "Медиатека", true, "cue, образ"),
        Found("Импорт плейлиста M3U", "Медиатека", true, ""),
        Found("Папки в медиатеке", "Папки в медиатеке", false, "скрыть папку, исключить"),
        Found("Тексты песен", "Тексты песен", false, "lrc, слова, караоке, lyrics"),
        Found("Доп. источники обложек", "Тексты песен", true, ""),
        Found("Найти дубликаты", "Медиатека: инструменты", true, "копии, повторы"),
        Found("Запоминать позицию", "Длинные треки и уведомление", true, "подкаст, аудиокнига"),
        Found("Кнопки в уведомлении", "Длинные треки и уведомление", true, "шторка"),
        Found("Уведомление", "Уведомление", false, "шторка, кнопки"),
        Found("Виджет", "Виджет", false, "рабочий стол"),
        Found("Вибрация и звук", "Вибрация и звук", false, "отклик, нажатия"),
        Found("Будильник с музыкой", "Будильник с музыкой", false, "утро, разбудить"),
        Found("Язык · Language", "Язык · Language", false, "english, английский"),
        Found("Режим автомобиля", "Удобство", true, "машина"),
        Found("Поиск текста и обложек в интернете", "Удобство", true, "онлайн"),
        Found("Жесты на обложке", "Песня в руках", true, "свайп, песня в руках"),
        Found("Диск", "Песня в руках", true, "перемотка, пластинка, припев, круг, скретч"),
        Found("Бросок обложки", "Песня в руках", true, "свайп, ещё раз, плейлист"),
        Found("Два пальца: slowed и nightcore", "Песня в руках", true, "скорость, темп, замедлить, ускорить"),
        Found("Сохранять голос", "Песня в руках", true, "slowed, nightcore, тон, высота, темп"),
        Found("Петля", "Песня в руках", true, "повтор, такт, моменты"),
        Found("Бросок в списках", "Песня в руках", true, "свайп, очередь, плейлист, удержание"),
        Found("Живые кнопки", "Песня в руках", true, "вибрация, громкость, припев, лайк"),
        Found("Две панели на широком экране", "Удобство", true, "планшет"),
        Found("Режим одной руки", "Удобство", true, "большой экран"),
        Found("Энергосбережение", "Удобство", true, "батарея, заряд"),
        Found("Нижняя панель", "Нижняя панель", false, "вкладки, меню, порядок"),
        Found("Показать тур", "Подсказки", true, "обучение, помощь, справка"),
        Found("Значок «?» у настроек", "Подсказки", true, ""),
        Found("Точки «новое»", "Подсказки", true, ""),
        Found("Сохранить файл синхронизации", "Синхронизация с ПК", true, "компьютер"),
        Found("Загрузить файл синхронизации", "Синхронизация с ПК", true, "компьютер"),
        Found("Синхронизация по Wi-Fi", "Синхронизация по Wi-Fi", false, "компьютер, пк, qr"),
        Found("Сохранить копию", "Резервная копия", true, "бэкап, backup, перенос"),
        Found("Восстановить из копии", "Резервная копия", true, "бэкап"),
        Found("Автокопия раз в сутки", "Резервная копия", true, "бэкап"),
        Found("Яндекс Музыка", "Яндекс Музыка", false, "вход, аккаунт, качество"),
        Found("Прокси", "Прокси", false, "vpn, не работает"),
        Found("Журнал ошибок", "Журнал ошибок", false, "лог, вылет, отправить"),
        Found("Обновления", "Обновления", false, "версия, обновить"),
    )

    /** Куда прокрутить открытый раздел. */
    var target by mutableStateOf<Found?>(null)

    /** Что ищем прямо сейчас и нашлось ли. */
    var looking by mutableStateOf<String?>(null)
    var reached by mutableStateOf(false)

    fun find(query: String): List<Found> {
        val q = Fuzzy.norm(query.trim())
        if (q.isBlank()) return emptyList()
        fun hay(vararg s: String) = Fuzzy.norm(s.joinToString(" ") { it + " " + I18n.tr(it) })
        // Сначала совпадения в самом названии, потом по словам и секции.
        val byTitle = all.filter { q in hay(it.title) }
        val byWords = all.filter { it !in byTitle && q in hay(it.section, it.words, pageOf(it.section).title) }
        if (byTitle.isNotEmpty() || byWords.isNotEmpty()) return (byTitle + byWords).take(20)
        return all.filter { Fuzzy.matchesNormalized(q, hay(it.title, it.words)) }.take(20)
    }
}

/** Место строки настроек: поиск прокручивает к нему и на миг подсвечивает. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.settingsSpot(key: String): Modifier = composed {
    val looking = SettingsIndex.looking
    // У части строк к заголовку приписано значение: «Пропавшие треки: 3».
    val hit = looking != null && (key == looking || key.startsWith("$looking:"))
    val bring = remember { BringIntoViewRequester() }
    val flash = remember { Animatable(0f) }
    val accent = LocalUi.current.accent
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.toPx() }
    LaunchedEffect(hit) {
        if (!hit) return@LaunchedEffect
        SettingsIndex.reached = true
        withFrameNanos { }
        // С запасом снизу и сверху: строка не должна прилипать к краю экрана.
        bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -room, 1f, room * 2))
        flash.snapTo(1f)
        flash.animateTo(0f, tween(2200))
    }
    bringIntoViewRequester(bring).drawBehind {
        if (flash.value > 0f) drawRoundRect(accent.copy(alpha = 0.32f * flash.value), cornerRadius = CornerRadius(12f))
    }
}

/** Ищет строку в ленивом списке раздела: пока она не на экране, её просто не существует. */
@Composable
internal fun SettingsJump(list: LazyListState) {
    val target = SettingsIndex.target
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        SettingsIndex.reached = false
        try {
            withFrameNanos { }
            for (key in listOfNotNull(target.title.takeIf { target.row }, "= " + target.section)) {
                SettingsIndex.looking = key
                for (i in 0 until list.layoutInfo.totalItemsCount) {
                    if (i > 0) list.scrollToItem(i)
                    repeat(3) { withFrameNanos { } }
                    if (SettingsIndex.reached) break
                }
                if (SettingsIndex.reached) break
                list.scrollToItem(0)
            }
            kotlinx.coroutines.delay(2600)
        } finally {
            // Уже ищут другое — его не сбрасываем.
            if (SettingsIndex.target === target) {
                SettingsIndex.looking = null
                SettingsIndex.target = null
            }
        }
    }
}
