package com.glow.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// =====================================================================
// 2.5 — подсказки: значок «?» у сложных настроек, точки «новое», короткий тур
// =====================================================================

/**
 * Что значит настройка простыми словами. Ключ — заголовок строки: значок «?» появляется сам.
 * Правило на будущее: новая непонятная настройка — строка сюда (и перевод в EnStrings).
 */
private val HELP: Map<String, String> = mapOf(
    "Диск" to "Веди палец по кругу у самого края обложки, как по пластинке. Медленно — слышно каждый звук, и место находится точно. Крутанёшь резко и отпустишь — песня прыгнет к следующему припеву, а против часовой стрелки — к прошлому.\n\nУ песен из Яндекс Музыки диск крутится без звука и без припевов.",
    "Сохранять голос" to "Когда песню просто замедляют, голос становится ниже, а когда ускоряют — выше. Так звучат настоящие slowed и nightcore.\n\nС этой настройкой меняется только темп, а голос остаётся собой. На ударных при сильном замедлении может быть слышен лёгкий отзвук.",
    "Петля" to "Удержи палец на обложке: такт песни начнёт повторяться. Веди вправо — петля вдвое длиннее, влево — вдвое короче. Отпустишь — песня пойдёт дальше, а понравившийся кусок можно сохранить кнопкой «В Моменты».\n\nСохранённое лежит в медиатеке: «Плейлисты» → «Моменты».",
    "Живые кнопки" to "Кнопки громкости щёлкают на каждом делении, пока открыт Glow. Ручка перемотки сама встаёт на начало припева. Лайк отдаётся двумя ударами, как сердце.\n\nСила вибрации — «Вибрация и звук».",
    "Умный микс" to "Перемешивание, которое слушает музыку: следующий трек близок по темпу и напору к тому, что играет, поэтому нет скачков с баллады на драм-н-бейс. Один исполнитель подряд не идёт, недавно звучавшее уходит в конец.\n\nРаботает и тогда, когда Glow сам продолжает очередь. Темп берётся из анализа музыки: чем больше треков разобрано, тем точнее микс.",
    "Умное перемешивание" to "Обычное случайное перемешивание иногда ставит один и тот же голос три раза подряд. Здесь исполнители чередуются, а то, что звучало недавно, уходит в конец.",
    "Эквалайзер для каждых наушников" to "Настроил звук под одни наушники — в других и в колонке он не изменится. Glow узнаёт подключённое устройство и сам включает его звук: эквалайзер, усиление, баланс и кроссфид.\n\nУстройства без своего звука играют с общим.",
    "Свой звук для этого устройства" to "Glow запомнит эквалайзер, усиление, баланс и кроссфид отдельно для этого устройства и включит их сам, когда оно подключится.\n\nВыключишь — устройство вернётся к общему звуку.",
    "Кроссфейд" to "Конец одного трека плавно накладывается на начало следующего, тишины между ними нет. 0 — треки просто идут друг за другом.",
    "Кроссфейд внутри альбома" to "Альбомы часто сведены так, что треки переходят один в другой. Поэтому обычно кроссфейд внутри альбома лучше не включать.",
    "Выравнивать громкость" to "Одни песни записаны громче, другие тише. Glow измеряет громкость и подравнивает её, чтобы не хвататься за кнопки на каждом треке.",
    "Громкость по EBU R128" to "R128 — стандарт, по которому телеканалы и стриминги выравнивают громкость. Glow измеряет трек один раз и дальше включает его на одной громкости с остальными.",
    "ReplayGain" to "Некоторые программы записывают в файл, насколько его надо сделать громче или тише. Включи, если у твоих файлов есть такие теги.",
    "Кроссфид для наушников" to "В наушниках левый канал слышит только левое ухо, и звук будто внутри головы. Кроссфид чуть подмешивает каналы друг к другу, как это бывает от колонок в комнате.",
    "Ночной режим" to "Сжимает разницу между тихим и громким: шёпот слышно, а припев не разбудит соседей.",
    "Bit-perfect" to "Звук уходит на внешний ЦАП без единого изменения, как записан в файле. Эквалайзер, кроссфейд и громкость Glow в этом режиме не действуют.",
    "Выход звука" to "Куда играть, если подключено несколько устройств: динамик, провод, Bluetooth или USB-ЦАП.",
    "Играть вместе с другими" to "Обычно, когда видео или игра включает звук, музыка встаёт на паузу. С этой настройкой они звучат вместе.",
    "Продолжить альбом" to "Дослушал альбом — Glow включит похожий альбом целиком, а не отдельные треки.",
    "Продолжать похожими" to "Очередь закончилась, а музыка нет: Glow подберёт похожее по жанру, исполнителю, звуку и твоим привычкам. Плейлисты это не трогает: они заканчиваются на своём последнем треке.",
    "В фоне при зарядке" to "Анализ нужен для настроений, похожих треков и умного микса. Он занимает процессор, поэтому сам запускается только на зарядке.",
    "Энергосбережение" to "Когда заряда мало или включён режим экономии телефона, Glow сам убирает частицы, размытие и живые фоны.",
    "Умные плейлисты" to "Плейлист, который собирает себя сам: задаёшь правила, например «рок, 4★ и выше, не играл месяц», и список обновляется без тебя.",
    "Режим автомобиля" to "Огромные кнопки и ничего лишнего, чтобы не отвлекаться от дороги.",
    "Режим одной руки" to "Заголовок и поиск опускаются ниже, туда, куда достаёт большой палец.",
    "Цветовая схема из обложки" to "Фон, кнопки и полоса прогресса берут цвета из обложки играющего трека.",
    "Искать текст сам" to "Если у трека нет текста, Glow поищет его в интернете, когда откроешь экран текста.",
    "Папка с CUE" to "Файл .cue делит один длинный файл с альбомом на отдельные треки. Укажи папку, где они лежат.",
)

/** Открытая подсказка «?» (заголовок настройки). */
object HelpBus {
    var open by mutableStateOf<String?>(null)
}

/** Текст подсказки. У части строк к заголовку приписано значение («Папка с CUE: Музыка»). */
private fun helpFor(title: String): String? = HELP[title] ?: HELP[title.substringBefore(':')]

/** Значок «?» рядом с заголовком. Нажимается область 36 dp, сам значок маленький. */
@Composable
fun HelpMark(title: String) {
    val ui = LocalUi.current
    if (!ui.look.helpMarks || helpFor(title) == null) return
    Box(
        Modifier.size(36.dp, 28.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = I18n.tr("Что это?")) { HelpBus.open = title },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.HelpOutline, contentDescription = I18n.tr("Что это?"), tint = ui.t.muted, modifier = Modifier.size(17.dp))
    }
}

/** Заголовок строки настроек: текст, точка «новое» и значок «?». */
@Composable
internal fun RowTitle(title: String, color: Color = LocalUi.current.t.text, fontSize: TextUnit = 15.sp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = color, fontSize = fontSize, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
        if (WhatsNew.items.any { it.row == title && isNew(it) }) NewDot(Modifier.padding(start = 6.dp))
        HelpMark(title)
    }
}

/** Окно с объяснением настройки. */
@Composable
fun HelpPanel() {
    val ui = LocalUi.current
    val t = ui.t
    val open = HelpBus.open
    val holder = remember { arrayOfNulls<String>(1) }
    if (open != null) holder[0] = open
    val title = open ?: holder[0]
    BottomPanel(visible = open != null, onDismiss = { HelpBus.open = null }) {
        if (title == null) return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            Text(helpFor(title).orEmpty(), color = t.text.copy(alpha = 0.85f), fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(16.dp))
            TipButton("Понятно", primary = true, Modifier.fillMaxWidth()) { HelpBus.open = null }
        }
    }
}

@Composable
internal fun TipButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalUi.current.t
    val shape = RoundedCornerShape(if (t.radius == 0.dp) 0.dp else 24.dp)
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).background(if (primary) t.primaryButton else t.surface)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        FitText(text, color = if (primary) t.onPrimaryButton else t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

// ---------------------------------------------------------------- «Новое»

/** Что появилось в обновлении: точка у шестерёнки, у раздела и у самой строки, пока раздел не открыли. */
object WhatsNew {
    class Item(val id: String, val row: String, val page: SettingsPage)

    /** Следующий выпуск: дописать новые строки, старые можно убрать. */
    val items = listOf(
        Item("handLab", "Проба рук", SettingsPage.CONVENIENCE),
        Item("coverHand", "Жесты на обложке", SettingsPage.CONVENIENCE),
        Item("keepVoice", "Сохранять голос", SettingsPage.CONVENIENCE),
        Item("listThrow", "Бросок в списках", SettingsPage.CONVENIENCE),
        Item("liveButtons", "Живые кнопки", SettingsPage.CONVENIENCE),
        Item("tempoMix", "Умный микс", SettingsPage.SOUND),
        Item("deviceEq", "Эквалайзер для каждых наушников", SettingsPage.SOUND),
        Item("tour", "Показать тур", SettingsPage.CONVENIENCE),
    )
}

@Composable
internal fun isNew(item: WhatsNew.Item): Boolean {
    val look = LocalUi.current.look
    val seen = look.newSeen ?: return false
    return look.newDots && item.id !in seen
}

@Composable
internal fun hasNew(page: SettingsPage? = null): Boolean {
    var any = false
    WhatsNew.items.forEach { if ((page == null || it.page == page) && isNew(it)) any = true }
    return any
}

@Composable
internal fun NewDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(LocalUi.current.accent))
}

// ---------------------------------------------------------------- Тур

/** Где на экране лежит то, о чём рассказывает тур. Пока тур закрыт — только ссылки, без вычислений. */
object TourSpots {
    private val spots = HashMap<String, LayoutCoordinates>()
    fun put(id: String, at: LayoutCoordinates) { spots[id] = at }
    fun remove(id: String, at: LayoutCoordinates?) { if (spots[id] === at) spots.remove(id) }
    fun rect(id: String): Rect? = spots[id]?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { it.width > 8f && it.height > 8f }
}

/** Отметить элемент для тура. */
fun Modifier.tourSpot(id: String?): Modifier = if (id == null) this else composed {
    val last = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(id) { onDispose { TourSpots.remove(id, last[0]) } }
    onGloballyPositioned { last[0] = it; TourSpots.put(id, it) }
}

/** Кнопки плееров подписаны одинаково во всех стилях, по подписи тур их и находит. */
internal fun spotOf(description: String): String? = when (description) { "Ещё" -> "more"; "Настройки" -> "settings"; else -> null }

/** На каком экране показывать шаг. */
enum class TourPlace { HOME, TRACKS, PLAYER }

private class TourStep(val spot: String, val place: TourPlace, val title: String, val text: String)

private val TOUR = listOf(
    TourStep("tabs", TourPlace.HOME, "Вся музыка — в этих вкладках", "Треки, альбомы, исполнители, плейлисты. Чего нет на панели, лежит в «Ещё»."),
    TourStep("search", TourPlace.HOME, "Поиск прощает ошибки", "Ищет по названию, исполнителю, альбому и даже по словам из песни. Можно латиницей и с опечатками."),
    TourStep("track", TourPlace.TRACKS, "Удерживай трек", "Песня поднимется: брось вверх — в очередь, вниз — в плейлист, вбок — следующей. Отпустишь на месте — откроется меню."),
    TourStep("mini", TourPlace.TRACKS, "Сейчас играет", "Нажми — откроется большой плеер."),
    TourStep("cover", TourPlace.PLAYER, "Обложка понимает жесты", "Вбок — другой трек, по кругу у края — перемотка, удержание — петля в такт, двойное нажатие — в избранное. Очередь — свайп вверх под обложкой."),
    TourStep("more", TourPlace.PLAYER, "Остальное — в «Ещё»", "Таймер сна, эквалайзер, скорость, текст и всё, что можно сделать с треком."),
    TourStep("settings", TourPlace.HOME, "Настройки", "Стили, звук, медиатека. Сверху есть поиск, а значок «?» объясняет непонятное. Тур можно повторить: «Удобство» → «Подсказки»."),
)

/** Идёт ли тур и какую вкладку медиатеки он просит. */
object Tour {
    var running by mutableStateOf(false)
    var tab by mutableStateOf<LibTab?>(null)
}

/** Тур: затемнение с «окошком» над нужным местом и карточка с объяснением. */
@Composable
fun TourOverlay(hasTrack: Boolean, onPlace: (TourPlace) -> Unit, onFinish: () -> Unit) {
    if (!Tour.running) return
    val ui = LocalUi.current
    val t = ui.t
    // Без играющего трека нет ни мини-плеера, ни плеера. Состав шагов не меняем на ходу.
    val steps = remember { TOUR.filter { hasTrack || (it.spot != "mini" && it.place != TourPlace.PLAYER) } }
    var at by remember { mutableIntStateOf(0) }
    val step = steps[at]
    var rect by remember { mutableStateOf<Rect?>(null) }
    fun close() {
        Tour.running = false
        Tour.tab = null
        onFinish()
    }
    LaunchedEffect(step) {
        Tour.tab = when (step.place) { TourPlace.HOME -> LibTab.HOME; TourPlace.TRACKS -> LibTab.TRACKS; TourPlace.PLAYER -> Tour.tab }
        onPlace(step.place)
        // Экран может ещё выезжать: следим за местом, пока шаг открыт.
        while (true) {
            withFrameNanos { }
            val now = TourSpots.rect(step.spot)
            if (now != rect) rect = now
            kotlinx.coroutines.delay(40)
        }
    }
    androidx.activity.compose.BackHandler { if (at > 0) at-- else close() }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        val h = constraints.maxHeight.toFloat()
        val w = constraints.maxWidth.toFloat()
        val pad = with(LocalDensity.current) { 6.dp.toPx() }
        val screen = Rect(0f, 0f, w, h)
        val hole = rect?.inflate(pad)?.intersect(screen)?.takeIf { it.width > 0f && it.height > 0f }
        val target = hole ?: Rect(Offset(w / 2f, h / 2f), 0f)
        val anim by animateRectAsState(target, tween(if (ui.animations) 260 else 0), label = "tour")
        val radius = with(LocalDensity.current) { (if (t.square) 0.dp else 18.dp).toPx() }
        Canvas(Modifier.fillMaxSize()) {
            val shade = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, 0f, size.width, size.height))
                if (hole != null) addRoundRect(RoundRect(anim, CornerRadius(radius)))
            }
            drawPath(shade, Color.Black.copy(alpha = 0.72f))
            if (hole != null) drawRoundRect(ui.accent, anim.topLeft, anim.size, CornerRadius(radius), style = Stroke(2.dp.toPx()))
        }
        // Карточка — с той стороны, где больше места.
        val low = hole != null && hole.center.y > h / 2f
        Column(
            Modifier.align(if (hole == null) Alignment.Center else if (low) Alignment.TopCenter else Alignment.BottomCenter)
                .statusBarsPadding().navigationBarsPadding().padding(16.dp)
                // Крупная цель (обложка) занимает середину экрана: карточка прижимается к краю.
                .fillMaxWidth().panelSurface(t.cardShape).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${at + 1} из ${steps.size}", color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (at < steps.lastIndex) Text(
                    "Пропустить", color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { close() }.padding(horizontal = 8.dp, vertical = 12.dp),
                )
            }
            Text(step.title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(step.text, color = t.text.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (at > 0) TipButton("Назад", primary = false, Modifier.weight(1f)) { at-- }
                TipButton(if (at < steps.lastIndex) "Далее" else "Готово", primary = true, Modifier.weight(1f)) {
                    if (at < steps.lastIndex) at++ else close()
                }
            }
        }
    }
}

/** Один раз, внизу экрана: предложить тур. Не перекрывает список и сам не открывается поверх других окон. */
@Composable
fun TourOffer(visible: Boolean, newcomer: Boolean, modifier: Modifier, onStart: () -> Unit, onLater: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    AnimatedVisibility(
        visible, modifier,
        enter = fadeIn(tween(200)) + slideInVertically(tween(if (ui.animations) 260 else 0)) { it / 2 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(if (ui.animations) 180 else 0)) { it / 2 },
    ) {
        Column(Modifier.fillMaxWidth().panelSurface(t.cardShape).pointerInput(Unit) { detectTapGestures { } }.padding(18.dp)) {
            Text(if (newcomer) "Добро пожаловать в Glow" else "В Glow появились подсказки", color = t.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text("Покажу за полминуты, где что лежит и какие есть жесты.", color = t.muted, fontSize = 14.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TipButton("Не нужно", primary = false, Modifier.weight(1f), onLater)
                TipButton("Показать", primary = true, Modifier.weight(1f), onStart)
            }
        }
    }
}

/** Раздел «Подсказки» в «Удобстве». */
@Composable
fun TipsSettings(settings: com.glow.player.data.AppSettings, onChange: ((com.glow.player.data.AppSettings) -> com.glow.player.data.AppSettings) -> Unit, onTour: () -> Unit) {
    if (!showSection("Подсказки")) return
    val look = settings.look
    SectionLabel("Подсказки")
    Card {
        LinkRow("Показать тур", "Полминуты: где что лежит и какие есть жесты", onTour)
        Divider()
        SwitchRow("Значок «?» у настроек", "Нажми на него, и Glow объяснит настройку простыми словами", look.helpMarks) { on ->
            onChange { it.copy(look = it.look.copy(helpMarks = on)) }
        }
        Divider()
        SwitchRow("Точки «новое»", "Отмечают то, что появилось в обновлении, пока не откроешь", look.newDots) { on ->
            onChange { it.copy(look = it.look.copy(newDots = on)) }
        }
    }
}
