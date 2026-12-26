package com.glow.player.ui

import android.net.Uri

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppSettings
import com.glow.player.data.Playlist
import com.glow.player.playback.OutputDevice

/** Всё, что нужно разделам настроек 1.0, одной пачкой. */
class ExtraActions(
    val currentOutput: OutputDevice?,
    val onOpenOutput: () -> Unit,
    val playlists: List<Playlist>,
    val profiles: List<String>,
    val onSaveProfile: () -> Unit,
    val onApplyProfile: (String) -> Unit,
    val onDeleteProfile: (String) -> Unit,
    val onExport: () -> Unit,
    val onImport: () -> Unit,
    val onPickBackupFolder: () -> Unit,
    val onClearBackupFolder: () -> Unit,
    val onBackupNow: () -> Unit,
    val exactAlarms: Boolean,
    val onAllowExactAlarms: () -> Unit,
    val lyricsFolder: String = "",
    val missingCount: Int = 0,
    val onOpenMissing: () -> Unit = {},
    val onPickLyricsFolder: () -> Unit = {},
    val onClearLyricsFolder: () -> Unit = {},
    val onSyncExport: () -> Unit = {},
    val onSyncImport: () -> Unit = {},
    val onM3uImport: () -> Unit = {},
    val onOpenSmartBuilder: () -> Unit = {},
    val cueFolder: String = "",
    val onPickCueFolder: () -> Unit = {},
    val onClearCueFolder: () -> Unit = {},
    val hasBackground: Boolean = false,
    val onPickBackground: () -> Unit = {},
    val onClearBackground: () -> Unit = {},
    val onOpenEq: () -> Unit = {},
    val onTour: () -> Unit = {},
    val onHandLab: () -> Unit = {},
)

@Composable
fun ExtraSettings(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, a: ExtraActions) {
    val ui = LocalUi.current
    val t = ui.t

    TipsSettings(settings, onChange, a.onTour)
    if (showSection("Медиатека")) {
        SectionLabel("Медиатека")
        Card {
            LinkRow(
                if (a.missingCount > 0) "Пропавшие треки: ${a.missingCount}" else "Пропавшие треки",
                if (a.missingCount > 0) "Файлы переместили или удалили — можно перенести плейлисты, историю и оценки"
                else "Всё на месте. Если переместишь файлы, Glow покажет здесь, что пропало",
                a.onOpenMissing,
            )
            Divider()
            LinkRow("Умные плейлисты", "Свои правила: жанр, год, оценка, прослушивания, длительность…", a.onOpenSmartBuilder)
            Divider()
            LinkRow(
                if (a.cueFolder.isBlank()) "Папка с CUE" else "Папка с CUE: " + Uri.decode(a.cueFolder).substringAfterLast(':').substringAfterLast('/'),
                if (a.cueFolder.isBlank()) "Альбом одним файлом + .cue — разделится на треки"
                else "Нажми, чтобы выбрать другую папку",
                a.onPickCueFolder,
            )
            if (a.cueFolder.isNotBlank()) {
                Divider()
                LinkRow("Не использовать CUE", null, a.onClearCueFolder)
            }
            Divider()
            LinkRow("Импорт плейлиста M3U", "Треки найдутся в медиатеке по имени файла или названию", a.onM3uImport)
        }

    }
    if (showSection("Синхронизация с ПК")) {
        SectionLabel("Синхронизация с ПК")
        Card {
            LinkRow(
                "Сохранить файл синхронизации",
                "Плейлисты, избранное, оценки и история в glow-sync.json — открой его в Glow на ПК",
                a.onSyncExport,
            )
            Divider()
            LinkRow(
                "Загрузить файл синхронизации",
                "Данные с ПК сольются с телефоном: ничего не удаляется, оценки не перезаписываются",
                a.onSyncImport,
            )
        }

    }
    if (showSection("Устройства и громкость")) {
        SectionLabel("Устройства и громкость")
        Card {
            val own = com.glow.player.playback.DeviceEq.own(settings)
            LinkRow(
                "Эквалайзер для каждых наушников",
                if (own.isEmpty()) "Сейчас звук один на все устройства. Свой включается на экране эквалайзера"
                else "Свой звук: «" + own.joinToString(", ") { com.glow.player.playback.DeviceEq.nameOf(it) } + "»",
                a.onOpenEq,
            )
            Divider()
            SwitchRow(
                "Выравнивать громкость",
                "Даже без тегов ReplayGain: Glow сам измеряет громкость при анализе",
                settings.autoLoudness,
            ) { on -> onChange { it.copy(autoLoudness = on) } }
            Divider()
            LinkRow("Выход звука", a.currentOutput?.name ?: "Автоматически", a.onOpenOutput)
        }

    }
    if (showSection("Длинные треки и уведомление")) {
        SectionLabel("Длинные треки и уведомление")
        Card {
            SwitchRow("Запоминать позицию", "Треки длиннее 20 минут продолжаются с того же места", settings.resumeLong) { on ->
                onChange { it.copy(resumeLong = on) }
            }
            Divider()
            SwitchRow("Кнопки в уведомлении", "Лайк, перемешивание и повтор рядом с плеером в шторке", settings.notifButtons) { on ->
                onChange { it.copy(notifButtons = on) }
            }
        }

    }
    if (showSection("Звонки и другие приложения")) {
        SectionLabel("Звонки и другие приложения")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Во время звонка", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                ChoiceChips(com.glow.player.data.CallAction.entries, settings.callAction, { it.title }) { v -> onChange { it.copy(callAction = v) } }
                Spacer(Modifier.height(14.dp))
                Text("Уведомления и навигатор", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                ChoiceChips(com.glow.player.data.DuckAction.entries, settings.duckAction, { it.title }) { v -> onChange { it.copy(duckAction = v) } }
            }
            Divider()
            SwitchRow(
                "Играть вместе с другими",
                "Glow не останавливается, когда звук включает другое приложение (видео, игра)",
                settings.mixWithOthers,
            ) { on -> onChange { it.copy(mixWithOthers = on) } }
        }

    }
    if (showSection("Тексты песен")) {
        SectionLabel("Тексты песен")
        Card {
            Text(
                "Тексты можно вставить вручную, выбрать файл .lrc для трека или разрешить папку — тогда Glow сам найдёт .lrc рядом с треками (по имени файла или «Исполнитель - Название»).",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
            LinkRow(
                if (a.lyricsFolder.isBlank()) "Включить автопоиск .lrc" else "Папка с .lrc",
                if (a.lyricsFolder.isBlank()) "Выбери папку с музыкой или текстами"
                else android.net.Uri.decode(a.lyricsFolder.substringAfterLast("%3A").substringAfterLast(':')).ifBlank { "Выбрана" },
                a.onPickLyricsFolder,
            )
            if (a.lyricsFolder.isNotBlank()) {
                Divider()
                LinkRow("Выключить автопоиск", null, a.onClearLyricsFolder)
            }
            Divider()
            SwitchRow(
                "Искать текст сам",
                "У играющего трека нет текста — Glow спросит базы ниже и сохранит найденное. Базам уходят только название, исполнитель и длина трека",
                settings.look.lyricsAuto,
            ) { on -> onChange { it.copy(look = it.look.copy(lyricsAuto = on)) } }
            Text("Где искать", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            val yandexReady = settings.look.ymOn && com.glow.player.data.Yandex.hasLyrics
            com.glow.player.data.LyricsBase.entries.forEach { b ->
                val locked = b == com.glow.player.data.LyricsBase.YANDEX && !yandexReady
                SwitchRow(b.title, if (locked) "Не спрашивается: нужны вход и подписка Плюс" else b.about, !locked && b.id !in settings.look.lyricsOff) { on ->
                    if (!locked) onChange { it.copy(look = it.look.copy(lyricsOff = if (on) it.look.lyricsOff - b.id else it.look.lyricsOff + b.id)) }
                }
            }
            Divider()
            SwitchRow(
                "Доп. источники обложек",
                "Если Cover Art Archive не нашёл: iTunes и Deezer. Только по нажатию «Найти»",
                settings.look.moreSources,
            ) { on -> onChange { it.copy(look = it.look.copy(moreSources = on)) } }
        }

    }
    if (showSection("Будильник с музыкой")) {
        SectionLabel("Будильник с музыкой")
        Card {
            SwitchRow("Будильник", "Будит музыкой с плавным нарастанием громкости", settings.alarmEnabled) { on ->
                onChange { it.copy(alarmEnabled = on) }
            }
            if (settings.alarmEnabled) {
                Divider()
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "%02d:%02d".format(settings.alarmHour, settings.alarmMinute),
                        color = t.text, fontSize = 44.sp, fontWeight = FontWeight.Black,
                    )
                    Text("Часы", color = t.muted, fontSize = 12.sp)
                    AccentSlider(settings.alarmHour.toFloat(), 0f..23f) { v -> onChange { it.copy(alarmHour = v.toInt()) } }
                    Text("Минуты", color = t.muted, fontSize = 12.sp)
                    AccentSlider(settings.alarmMinute.toFloat(), 0f..55f) { v -> onChange { it.copy(alarmMinute = (v / 5).toInt() * 5) } }
                    Spacer(Modifier.height(8.dp))
                    Text("Дни", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    DayChips(settings.alarmDays) { d ->
                        onChange { s -> s.copy(alarmDays = if (d in s.alarmDays) s.alarmDays - d else s.alarmDays + d) }
                    }
                    Text(
                        if (settings.alarmDays.isEmpty()) "Ни один день не выбран — сработает один раз" else "Повторяется в выбранные дни",
                        color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Что играть", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    val sources = listOf("" to "Утренний микс", "fav" to "Избранное") + a.playlists.map { it.id to it.name }
                    ChoiceChips(sources.map { it.first }, settings.alarmSource, { id -> sources.first { it.first == id }.second }) { v ->
                        onChange { it.copy(alarmSource = v) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Нарастание громкости", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("${settings.alarmRampSec} с", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    AccentSlider(settings.alarmRampSec.toFloat(), 10f..180f) { v -> onChange { it.copy(alarmRampSec = v.toInt()) } }
                }
                if (!a.exactAlarms) {
                    Divider()
                    LinkRow("Разрешить точный будильник", "Без этого Android может будить с опозданием", a.onAllowExactAlarms)
                }
            }
        }

    }
    if (showSection("Свой фон")) {
        SectionLabel("Свой фон")
        Card {
            LinkRow(
                if (a.hasBackground) "Сменить картинку" else "Выбрать картинку",
                "Фон медиатеки, настроек и ночных плееров. Картинка копируется в Glow — галерею можно чистить",
                a.onPickBackground,
            )
            if (a.hasBackground) {
                val bg = ui.background
                if (bg != null) {
                    Box(
                        Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(120.dp).clip(RoundedCornerShape(14.dp)),
                    ) {
                        androidx.compose.foundation.Image(bg, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = settings.bgDim)))
                        Text("Так будет выглядеть", color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                    }
                }
                Column(Modifier.padding(16.dp)) {
                    Text("Затемнение: ${(settings.bgDim * 100).toInt()}%", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    AccentSlider(settings.bgDim, 0f..0.9f) { v -> onChange { it.copy(bgDim = v) } }
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        Text("Размытие: ${settings.bgBlur.toInt()}", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        AccentSlider(settings.bgBlur, 0f..30f) { v -> onChange { it.copy(bgBlur = v) } }
                    }
                }
                Divider()
                LinkRow("Убрать свой фон", null, a.onClearBackground)
            }
        }

    }
    if (showSection("Язык · Language")) {
        SectionLabel("Язык · Language")
        Card {
            Column(Modifier.padding(16.dp)) {
                ChoiceChips(listOf("ru", "en"), settings.language, { if (it == "ru") "Русский" else "English" }) { v -> onChange { it.copy(language = v) } }
            }
        }

    }
    if (showSection("Песня в руках")) {
        SectionLabel("Песня в руках")
        val look = settings.look
        fun set(f: (com.glow.player.data.Look) -> com.glow.player.data.Look) = onChange { it.copy(look = f(it.look)) }
        Card {
            SwitchRow("Жесты на обложке", "Общий выключатель. Двойное нажатие — в избранное, свайп вверх под обложкой — очередь", settings.coverGestures) { on ->
                onChange { it.copy(coverGestures = on) }
            }
            if (settings.coverGestures) {
                Divider()
                SwitchRow("Диск", "По кругу у края обложки — перемотка со звуком, резкий рывок — к припеву", look.handDisc) { on -> set { it.copy(handDisc = on) } }
                if (look.handDisc) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                    Text("Один круг", color = LocalUi.current.t.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                    ChoiceChips(listOf(4, 8, 16), look.discTurn, { "$it с" }) { v -> set { it.copy(discTurn = v) } }
                }
                Divider()
                SwitchRow("Бросок обложки", "Вверх — ещё раз следующей, вниз — в плейлист. Без него вверх — очередь", look.handThrow) { on -> set { it.copy(handThrow = on) } }
                Divider()
                SwitchRow("Два пальца: slowed и nightcore", "Развёл — медленнее, свёл — быстрее, отпустил — как было", look.handStretch) { on -> set { it.copy(handStretch = on) } }
                if (look.handStretch) {
                    Divider()
                    SwitchRow("Сохранять голос", "Меняется только темп. Выключи, чтобы голос становился ниже и выше, как в настоящих slowed и nightcore", look.keepVoice) { on ->
                        set { it.copy(keepVoice = on) }
                    }
                }
                Divider()
                SwitchRow("Петля", "Удержи обложку — кусок повторяется в такт, веди вбок — длиннее или короче", look.handLoop) { on -> set { it.copy(handLoop = on) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        Card {
            SwitchRow("Бросок в списках", "Удержи песню и брось: вверх — в очередь, вниз — в плейлист, вбок — следующей. Отпустил на месте — меню", look.listThrow) { on ->
                set { it.copy(listThrow = on) }
            }
            Divider()
            SwitchRow("Живые кнопки", "Громкость щёлкает, перемотка цепляется за припев, лайк бьётся как сердце", look.liveButtons) { on -> set { it.copy(liveButtons = on) } }
            Divider()
            LinkRow("Проба рук", "Пластинка для проверки жестов и замеры, успевает ли звук", a.onHandLab)
        }

    }
    if (showSection("Удобство")) {
        SectionLabel("Удобство")
        Card {
            SwitchRow("Режим автомобиля", "Огромные кнопки и крупный текст, экран не гаснет", settings.carMode) { on ->
                onChange { it.copy(carMode = on) }
            }
            Divider()
            SwitchRow(
                "Поиск текста и обложек в интернете",
                "Пункты в меню «Ещё» у трека. Glow выходит в сеть только по твоему нажатию",
                settings.onlineFeatures,
            ) { on -> onChange { it.copy(onlineFeatures = on) } }
            Divider()
            SwitchRow("Две панели на широком экране", "Планшет или телефон боком: медиатека слева, плеер справа", settings.twoPane) { on ->
                onChange { it.copy(twoPane = on) }
            }
            Divider()
            SwitchRow("Режим одной руки", "Заголовки и списки ниже — всё в зоне большого пальца", settings.oneHand) { on ->
                onChange { it.copy(oneHand = on) }
            }
            Divider()
            SwitchRow("Энергосбережение", "При заряде ниже 20% или режиме экономии частицы, размытие и шейдеры выключаются сами", settings.batterySaver) { on ->
                onChange { it.copy(batterySaver = on) }
            }
        }

        if (settings.bottomNav) {
            SectionLabel("Нижняя панель")
            Card {
                Text(
                    "Включи до 5 вкладок и расставь их стрелками. Остальные будут в «Ещё».",
                    color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
                )
                NavTabsEditor(settings.navTabs) { list -> onChange { it.copy(navTabs = list) } }
            }
        }

    }
    if (showSection("Иконка приложения")) {
        SectionLabel("Иконка приложения")
        IconPicker()

    }
    if (showSection("Профили оформления")) {
        SectionLabel("Профили оформления")
        Card {
            Text(
                "Сохрани текущий вид — стиль, цвета, плеер, партиклы, шрифт — и возвращай одним нажатием.",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
            LinkRow("Сохранить текущее оформление", "Как новый профиль", a.onSaveProfile)
            a.profiles.forEach { name ->
                Divider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { a.onApplyProfile(name) }.padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("Применить", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.Delete, contentDescription = "Удалить профиль", tint = t.muted,
                        modifier = Modifier.size(40.dp).clip(CircleShape).clickable { a.onDeleteProfile(name) }.padding(9.dp),
                    )
                }
            }
        }

    }
    if (showSection("Резервная копия")) {
        SectionLabel("Резервная копия")
        Card {
            Text(
                "Плейлисты, статистика, свои обложки, тексты, теги, оформление и все настройки — в одном файле. Музыка не копируется.",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
            LinkRow("Сохранить копию", "Выбери, куда положить файл", a.onExport)
            Divider()
            LinkRow("Восстановить из копии", "Текущие данные заменятся, приложение перезапустится", a.onImport)
            Divider()
            LinkRow(
                "Автокопия раз в сутки",
                if (settings.backupFolder.isBlank()) "Выбери папку — Glow будет обновлять там Glow-backup.zip"
                else "Папка: " + android.net.Uri.decode(settings.backupFolder.substringAfterLast("%3A").substringAfterLast(':')).ifBlank { "выбрана" },
                a.onPickBackupFolder,
            )
            if (settings.backupFolder.isNotBlank()) {
                Divider()
                LinkRow("Обновить копию сейчас", null, a.onBackupNow)
                Divider()
                LinkRow("Выключить автокопию", null, a.onClearBackupFolder)
            }
        }
    }
}

@Composable
internal fun LinkRow(title: String, subtitle: String?, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .settingsSpot(title)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        RowTitle(title)
        if (subtitle != null) Text(subtitle, color = t.muted, fontSize = 12.sp)
    }
}

@Composable
private fun DayChips(days: Set<Int>, onToggle: (Int) -> Unit) {
    val names = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    val ui = LocalUi.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, n ->
            val d = i + 1
            val on = d in days
            Text(
                n,
                color = if (on) ui.t.onPrimaryButton else ui.t.muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .then(if (on) Modifier.background(ui.accentText) else Modifier.background(ui.t.surface))
                    .clickable { onToggle(d) }
                    .padding(top = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/** Выбор вкладок нижней панели и их порядка. */
@Composable
private fun NavTabsEditor(selected: List<String>, onChange: (List<String>) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val all = LibTab.entries
    val ordered = selected.mapNotNull { n -> all.firstOrNull { it.name == n } } + all.filter { it.name !in selected }
    ordered.forEach { tab ->
        val on = tab.name in selected
        val idx = selected.indexOf(tab.name)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tab.label, color = if (on) t.text else t.muted, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (on) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp, contentDescription = "Выше", tint = if (idx > 0) t.text else t.line,
                    modifier = Modifier.size(40.dp).clip(CircleShape).clickable(enabled = idx > 0) {
                        val l = selected.toMutableList(); l.add(idx - 1, l.removeAt(idx)); onChange(l)
                    }.padding(8.dp),
                )
                Icon(
                    Icons.Rounded.KeyboardArrowDown, contentDescription = "Ниже", tint = if (idx < selected.lastIndex) t.text else t.line,
                    modifier = Modifier.size(40.dp).clip(CircleShape).clickable(enabled = idx < selected.lastIndex) {
                        val l = selected.toMutableList(); l.add(idx + 1, l.removeAt(idx)); onChange(l)
                    }.padding(8.dp),
                )
            }
            GlowSwitch(on, { want ->
                when {
                    want && selected.size < 5 -> onChange(selected + tab.name)
                    !want && selected.size > 2 -> onChange(selected - tab.name)
                }
            })
        }
    }
}


@Composable
private fun IconPicker() {
    val ui = LocalUi.current
    val t = ui.t
    val context = androidx.compose.ui.platform.LocalContext.current
    var current by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(AppIcons.current(context)) }
    Card {
        Text(
            "Иконка на рабочем столе сменится через пару секунд — лаунчеру нужно обновиться.",
            color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
        )
        AppIcons.all.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { icon ->
                    val on = icon.key == current
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                            .clickable {
                                if (!on) {
                                    AppIcons.apply(context, icon.key)
                                    current = icon.key
                                }
                            }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .size(58.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                                .then(
                                    if (on) Modifier.border(2.dp, ui.accentText, androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                                    else Modifier,
                                ),
                        ) {
                            // Адаптивная иконка: видна центральная часть 72 из 108 — масштабируем слои.
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(icon.background), null,
                                Modifier.matchParentSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
                            )
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(icon.foreground), null,
                                Modifier.matchParentSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
                            )
                        }
                        Text(
                            icon.title,
                            color = if (on) t.text else t.muted, fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}
