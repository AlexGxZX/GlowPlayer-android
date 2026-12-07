package com.glow.player.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import com.glow.player.MainViewModel
import com.glow.player.data.AppSettings
import com.glow.player.data.AppStyle
import com.glow.player.data.CoverShape
import com.glow.player.data.CustomTheme
import com.glow.player.data.Haptics
import com.glow.player.data.MarkKind
import com.glow.player.data.Motion
import com.glow.player.data.PlayerBg
import com.glow.player.data.PlayerBlock
import com.glow.player.data.ProgressKind
import com.glow.player.data.RowKind
import com.glow.player.data.SideButton
import com.glow.player.data.SkyKind
import com.glow.player.data.ThemeMode
import com.glow.player.data.WidgetTint
import kotlinx.coroutines.launch

/* ======================================================================
 * Раздел настроек «Кастомизация»
 * ====================================================================== */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CustomizeSettings(
    vm: MainViewModel,
    settings: AppSettings,
    onEditTheme: (String?) -> Unit,
    onOpenPlayerBuilder: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val look = settings.look
    val themes by vm.customThemes.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val themeFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importThemeFile(uri) }

    if (showSection("Мои темы")) {
        SectionLabel("Мои темы")
        Card {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                themes.forEach { th ->
                    val active = look.themeId == th.id
                    Column(
                        Modifier.width(96.dp).clip(RoundedCornerShape(14.dp))
                            .border(2.dp, if (active) ui.accent else t.line, RoundedCornerShape(14.dp))
                            .combinedClickable(onLongClick = { onEditTheme(th.id) }, onClick = { vm.applyTheme(th.id) })
                            .padding(8.dp),
                    ) {
                        ThemeSwatch(th, Modifier.fillMaxWidth().height(56.dp))
                        Text(th.name, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Column(
                    Modifier.width(96.dp).height(92.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, t.line, RoundedCornerShape(14.dp)).clickable { onEditTheme(null) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = ui.accentText)
                    Text("Новая тема", color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                if (themes.isEmpty()) "Своя тема: стиль-основа и свои цвета, скругления и рамки."
                else "Нажми — применить, удерживай — редактировать.",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            Divider()
            LinkRow("Вставить код темы", "Скопируй код «GLOW1:…» от друга и нажми сюда") {
                val text = clipboard.getText()?.text.orEmpty()
                vm.importThemeCode(text)
            }
            Divider()
            LinkRow("Открыть файл темы", ".glowtheme или .json") { themeFile.launch(arrayOf("*/*")) }
            if (look.themeId.isNotBlank()) {
                Divider()
                LinkRow("Вернуться к обычному стилю", null) { vm.updateLook { it.copy(themeId = "") } }
            }
        }

    }
    if (showSection("Тема по расписанию")) {
        SectionLabel("Тема по расписанию")
        Card {
            SwitchRow("Менять стиль по времени суток", "Утро, день, вечер и ночь — у каждого свой стиль и светлая/тёмная тема", look.scheduleOn) { on ->
                vm.updateLook { it.copy(scheduleOn = on) }
            }
            if (look.scheduleOn) {
                val options = remember(themes) { AppStyle.entries.map { it.name to it.title } + themes.map { "theme:${it.id}" to it.name } }
                look.slots.forEachIndexed { i, slot ->
                    Divider()
                    Column(Modifier.padding(16.dp)) {
                        Text("${slot.title} — с ${slot.hour}:00", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        AccentSlider(slot.hour.toFloat(), 0f..23f) { v ->
                            vm.updateLook { l -> l.copy(slots = l.slots.toMutableList().also { it[i] = it[i].copy(hour = v.toInt()) }) }
                        }
                        ChoiceChips(options.map { it.first }, slot.style, { key -> options.firstOrNull { it.first == key }?.second ?: key }) { v ->
                            vm.updateLook { l -> l.copy(slots = l.slots.toMutableList().also { it[i] = it[i].copy(style = v) }) }
                        }
                        Spacer(Modifier.height(6.dp))
                        ChoiceChips(ThemeMode.entries, slot.mode, { it.title }) { v ->
                            vm.updateLook { l -> l.copy(slots = l.slots.toMutableList().also { it[i] = it[i].copy(mode = v) }) }
                        }
                    }
                }
                Text(
                    "Пока расписание включено, стиль выбирает оно. Выключи, чтобы выбирать вручную.",
                    color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
                )
            }
        }

    }
    if (showSection("Экран плеера")) {
        SectionLabel("Экран плеера")
        Card {
            SwitchRow("Свой экран плеера", "Блоки, форма обложки, вид прогресса, кнопки и фон — для любого стиля", look.customPlayer) { on ->
                vm.updateLook { it.copy(customPlayer = on) }
            }
            if (look.customPlayer) {
                Text(
                    "Сейчас используется пользовательский экран. Дизайн стиля не влияет на экран воспроизведения, а настройки минимализма, обложки и партиклов тоже не действуют.",
                    color = LocalUi.current.accentText,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Divider()
            LinkRow("Конструктор плеера", "Порядок блоков и всё остальное", onOpenPlayerBuilder)
        }

    }
    if (showSection("Список треков")) {
        SectionLabel("Список треков")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Вид строки", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(RowKind.entries, look.rowKind, { it.title }) { v -> vm.updateLook { it.copy(rowKind = v) } }
                Spacer(Modifier.height(10.dp))
                Text("Значок играющего трека", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(MarkKind.entries, look.mark, { it.title }) { v -> vm.updateLook { it.copy(mark = v) } }
                Text("Плотность списка — в разделе «Вид медиатеки» выше.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

    }
    if (showSection("Глубина и цвет")) {
        SectionLabel("Глубина и цвет")
        Card {
            SwitchRow(
                "Цветовая схема из обложки",
                "Фон, прогресс, частицы и визуализатор берут цвета текущего альбома — в любом стиле. Нужен акцент «Из обложки» или «Смешать»",
                look.coverScheme,
            ) { on -> vm.updateLook { it.copy(coverScheme = on) } }
            SwitchRow(
                "Режим «Глубина»",
                "Карточки и обложки приподняты над экраном и смещаются при наклоне телефона. Вид под стиль: свечение в тёмных и стеклянных, жёсткая тень в Brutalist и минимализме, мягкая тень в светлых",
                look.depth,
            ) { on -> vm.updateLook { it.copy(depth = on) } }
            Column(Modifier.padding(16.dp)) {
                Text("Смена альбома", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Как экран плеера переходит к следующему альбому", color = t.muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                ChoiceChips(com.glow.player.data.AlbumAnim.entries, look.albumAnim, { it.title }) { v -> vm.updateLook { it.copy(albumAnim = v) } }
            }
        }
    }
    if (showSection("Эффекты")) {
        SectionLabel("Эффекты")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Живая ночь", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                ChoiceChips(SkyKind.entries, look.sky, { it.title }) { v -> vm.updateLook { it.copy(sky = v) } }
                Text("Звёзд: ${look.stars}", color = t.text, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                AccentSlider(look.stars.toFloat(), 0f..160f) { v -> vm.updateLook { it.copy(stars = v.toInt()) } }
                Text("Скорость облаков: ×${"%.1f".format(look.cloudSpeed)}", color = t.text, fontSize = 13.sp)
                AccentSlider(look.cloudSpeed, 0.2f..3f) { v -> vm.updateLook { it.copy(cloudSpeed = v) } }
                Text("Падающие звёзды", color = t.text, fontSize = 13.sp)
                ChoiceChips(listOf(0, 1, 2, 3), look.shooting, { listOf("Нет", "Редко", "Обычно", "Часто")[it] }) { v -> vm.updateLook { it.copy(shooting = v) } }
                Spacer(Modifier.height(12.dp))
                Text("Реакция на музыку: ${(look.beat * 100).toInt()}%", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Насколько сильно частицы, созвездие, волна и свечение качаются в такт", color = t.muted, fontSize = 12.sp)
                AccentSlider(look.beat, 0f..2f) { v -> vm.updateLook { it.copy(beat = v) } }
                Text("Переходы между экранами", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                ChoiceChips(Motion.entries, look.motion, { it.title }) { v -> vm.updateLook { it.copy(motion = v) } }
            }
        }

    }
    if (showSection("Уведомление")) {
        SectionLabel("Уведомление")
        Card {
            SwitchRow("Кнопка «Избранное»", "В шторке рядом с плеером", look.notifLike) { on -> vm.updateLook { it.copy(notifLike = on) } }
            Divider()
            SwitchRow("Кнопка «Перемешать»", "В шторке рядом с плеером", look.notifShuffle) { on -> vm.updateLook { it.copy(notifShuffle = on) } }
            Divider()
            SwitchRow("Кнопка «Повтор»", "В шторке рядом с плеером", look.notifRepeat) { on -> vm.updateLook { it.copy(notifRepeat = on) } }
            Text(
                "Цвет уведомления на Android 12+ задаёт система — по обложке трека.",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
        }

    }
    if (showSection("Виджет")) {
        SectionLabel("Виджет")
        Card {
            Column(Modifier.padding(16.dp)) {
                ChoiceChips(WidgetTint.entries, look.widgetTint, { it.title }) { v -> vm.updateLook { it.copy(widgetTint = v) } }
                Text("Непрозрачность: ${(look.widgetAlpha * 100).toInt()}%", color = t.text, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                AccentSlider(look.widgetAlpha, 0.2f..1f) { v -> vm.updateLook { it.copy(widgetAlpha = v) } }
                Text("Скругление: ${look.widgetRadius}", color = t.text, fontSize = 13.sp)
                AccentSlider(look.widgetRadius.toFloat(), 0f..40f) { v -> vm.updateLook { it.copy(widgetRadius = v.toInt()) } }
            }
        }

    }
    if (showSection("Вибрация и звук")) {
        SectionLabel("Вибрация и звук")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Вибрация на кнопках", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(Haptics.entries, look.haptics, { it.title }) { v -> vm.updateLook { it.copy(haptics = v) } }
            }
            Divider()
            SwitchRow("Звук нажатий", "Системный щелчок (если включён в настройках Android)", look.clickSound) { on -> vm.updateLook { it.copy(clickSound = on) } }
        }
    }
}

/** Мини-превью цветов темы. */
@Composable
private fun ThemeSwatch(th: CustomTheme, modifier: Modifier) {
    val ui = LocalUi.current
    val base = remember(th) { tokensFor(th.base, Color(if (th.accent != 0) th.accent else 0xFF7C5CFF.toInt())).withTheme(th) }
    Canvas(modifier.clip(RoundedCornerShape(10.dp))) {
        drawRect(base.bg)
        drawRoundRect(base.surface, Offset(size.width * 0.08f, size.height * 0.5f), androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.36f), androidx.compose.ui.geometry.CornerRadius(8f))
        drawCircle(base.primaryButton, size.height * 0.14f, Offset(size.width * 0.78f, size.height * 0.27f))
        drawRoundRect(base.text, Offset(size.width * 0.14f, size.height * 0.22f), androidx.compose.ui.geometry.Size(size.width * 0.4f, 6f), androidx.compose.ui.geometry.CornerRadius(3f))
        drawRoundRect(base.muted, Offset(size.width * 0.14f, size.height * 0.34f), androidx.compose.ui.geometry.Size(size.width * 0.28f, 5f), androidx.compose.ui.geometry.CornerRadius(3f))
    }
}

/* ======================================================================
 * Редактор темы
 * ====================================================================== */

private enum class ColorSlot(val title: String) { BG("Фон"), SURFACE("Карточки"), TEXT("Текст"), MUTED("Второстепенный текст"), ACCENT("Акцент"), LINE("Линии") }

@Composable
fun ThemeEditorScreen(vm: MainViewModel, id: String?, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val themes by vm.customThemes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // Новая тема начинается с текущих цветов — так проще менять, чем собирать с нуля.
    var th by remember(id) {
        mutableStateOf(
            themes.firstOrNull { it.id == id } ?: CustomTheme(
                base = ui.style, bg = t.bg.toArgb(), surface = t.surface.toArgb(), text = t.text.toArgb(),
                muted = t.muted.toArgb(), accent = ui.accent.toArgb(), line = t.line.toArgb(),
                radius = t.radius.value.toInt(), coverRadius = t.coverRadius.value.toInt(),
            ),
        )
    }
    var open by remember { mutableStateOf<ColorSlot?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.themeFromImage(uri, th)?.let { th = it } }
    }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTheme(th, uri)
    }
    val preview = tokensFor(th.base, Color(if (th.accent != 0) th.accent else ui.accent.toArgb())).withTheme(th)
    val accent = if (th.accent != 0) Color(th.accent) else ui.accent

    Box(Modifier.fillMaxSize().background(t.bg)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text(if (id == null) "Новая тема" else "Тема", color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                // Живое превью.
                ThemePreview(preview, accent)
                Spacer(Modifier.height(14.dp))
                FieldBox(th.name, "Название") { th = th.copy(name = it.take(40)) }
                Spacer(Modifier.height(12.dp))
                Text("Основа", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                ChoiceChips(AppStyle.entries, th.base, { it.title }) { v -> th = th.copy(base = v) }
                Spacer(Modifier.height(12.dp))
                BigButton("Палитра из картинки", Icons.Rounded.Add, primary = false, modifier = Modifier.fillMaxWidth()) {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                Spacer(Modifier.height(12.dp))
            }
            ColorSlot.entries.forEach { slot ->
                item(key = slot.name) {
                    val value = when (slot) {
                        ColorSlot.BG -> th.bg; ColorSlot.SURFACE -> th.surface; ColorSlot.TEXT -> th.text
                        ColorSlot.MUTED -> th.muted; ColorSlot.ACCENT -> th.accent; ColorSlot.LINE -> th.line
                    }
                    fun set(v: Int) {
                        th = when (slot) {
                            ColorSlot.BG -> th.copy(bg = v); ColorSlot.SURFACE -> th.copy(surface = v); ColorSlot.TEXT -> th.copy(text = v)
                            ColorSlot.MUTED -> th.copy(muted = v); ColorSlot.ACCENT -> th.copy(accent = v); ColorSlot.LINE -> th.copy(line = v)
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(t.radius)).background(t.surface)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { open = if (open == slot) null else slot }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(value)).border(1.dp, t.line, CircleShape))
                            Text(slot.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                            Text("#" + Integer.toHexString(value).uppercase().padStart(8, '0'), color = t.muted, fontSize = 12.sp)
                        }
                        if (open == slot) ColorEditor(value) { set(it) }
                    }
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                Text("Скругление карточек: ${th.radius.coerceAtLeast(0)}", color = t.text, fontSize = 13.sp)
                AccentSlider(th.radius.coerceAtLeast(0).toFloat(), 0f..32f) { th = th.copy(radius = it.toInt()) }
                Text("Скругление обложек: ${th.coverRadius.coerceAtLeast(0)}", color = t.text, fontSize = 13.sp)
                AccentSlider(th.coverRadius.coerceAtLeast(0).toFloat(), 0f..60f) { th = th.copy(coverRadius = it.toInt()) }
                Spacer(Modifier.height(16.dp))
                BigButton("Сохранить и применить", Icons.Rounded.Check, primary = true, modifier = Modifier.fillMaxWidth()) {
                    vm.saveTheme(th.copy(name = th.name.ifBlank { "Моя тема" }))
                    onBack()
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("Код", Icons.Rounded.Add, primary = false, modifier = Modifier.weight(1f)) {
                        clipboard.setText(AnnotatedString(th.toCode()))
                        vm.notify("Код темы скопирован")
                    }
                    BigButton("Файл", Icons.Rounded.Add, primary = false, modifier = Modifier.weight(1f)) {
                        exportFile.launch(th.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_") + ".glowtheme")
                    }
                }
                if (id != null) {
                    Text(
                        "Удалить тему", color = Color(0xFFE5484D), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 18.dp).clip(RoundedCornerShape(10.dp)).clickable { vm.deleteTheme(id); onBack() }.padding(8.dp),
                    )
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/** Превью темы: строка трека, мини-плеер и кнопка. */
@Composable
private fun ThemePreview(tk: Tokens, accent: Color) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tk.bg).border(1.dp, tk.line, RoundedCornerShape(20.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Медиатека", color = tk.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        listOf("Moonlight Dream" to "Starfall", "Lost in the Night" to "Velvet Skies").forEachIndexed { i, (a, b) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(tk.coverRadius.coerceAtMost(14.dp))).background(Brush.linearGradient(listOf(accent, tk.surface))))
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(a, color = if (i == 0) accent else tk.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(b, color = tk.muted, fontSize = 12.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(tk.radius)).background(tk.surface).border(1.dp, tk.line, RoundedCornerShape(tk.radius)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.6f)))
            Text("Мини-плеер", color = tk.text, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
            Box(Modifier.size(34.dp).clip(CircleShape).background(tk.primaryButton))
        }
    }
}

/** Редактор цвета: оттенок, насыщенность, яркость, прозрачность, HEX и готовые цвета. */
@Composable
private fun ColorEditor(argb: Int, onChange: (Int) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val hsv = remember(argb) { FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) } }
    val alpha = (argb ushr 24) / 255f
    fun emit(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2], a: Float = alpha) =
        onChange(android.graphics.Color.HSVToColor((a * 255).toInt(), floatArrayOf(h, s, v)))
    Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp)) {
        GradientTrack(List(7) { Color.hsv(it * 60f % 360f, 1f, 1f) })
        AccentSlider(hsv[0], 0f..360f) { emit(h = it) }
        GradientTrack(listOf(Color.hsv(hsv[0], 0f, hsv[2]), Color.hsv(hsv[0], 1f, hsv[2])))
        AccentSlider(hsv[1], 0f..1f) { emit(s = it) }
        GradientTrack(listOf(Color.Black, Color.hsv(hsv[0], hsv[1], 1f)))
        AccentSlider(hsv[2], 0f..1f) { emit(v = it) }
        Text("Прозрачность: ${(alpha * 100).toInt()}%", color = t.muted, fontSize = 12.sp)
        AccentSlider(alpha, 0f..1f) { emit(a = it) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0xFF0B0B0F, 0xFF1C1733, 0xFF101826, 0xFFF4F1EA, 0xFFFFFFFF, 0xFF7C5CFF, 0xFFA891E6, 0xFFE5484D, 0xFFFF8A3D, 0xFFF5C542, 0xFF3DD68C, 0xFF3DA9FC, 0xFFEC6CB9)
                .forEach { c ->
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c)).border(1.dp, t.line, CircleShape).clickable { onChange(c.toInt()) })
                }
        }
        Spacer(Modifier.height(8.dp))
        var hex by remember(argb) { mutableStateOf(Integer.toHexString(argb).uppercase().padStart(8, '0')) }
        FieldBox(hex, "HEX, например FF7C5CFF") { v ->
            hex = v.uppercase().filter { it in "0123456789ABCDEF" }.take(8)
            val parsed = when (hex.length) { 6 -> ("FF$hex").toLongOrNull(16); 8 -> hex.toLongOrNull(16); else -> null }
            if (parsed != null) onChange(parsed.toInt())
        }
    }
}

@Composable
private fun GradientTrack(colors: List<Color>) {
    Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(colors)))
}

@Composable
private fun FieldBox(value: String, hint: String, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().height(46.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, color = t.muted, fontSize = 14.sp)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(ui.accent), modifier = Modifier.fillMaxWidth(),
        )
    }
}

/* ======================================================================
 * Конструктор плеера
 * ====================================================================== */

@Composable
fun PlayerBuilderScreen(vm: MainViewModel, onBack: () -> Unit, onPreview: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val settings by vm.settings.collectAsStateWithLifecycle()
    val look = settings.look
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.setPlayerBackground(uri) }
    Box(Modifier.fillMaxSize().background(t.bg)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Конструктор плеера", color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(12.dp))
                Card {
                    SwitchRow("Свой экран плеера", "Заменяет плеер стиля на собранный здесь", look.customPlayer) { on -> vm.updateLook { it.copy(customPlayer = on) } }
                    Divider()
                    LinkRow("Посмотреть", "Открыть плеер", onPreview)
                }
                SectionLabel("Пресеты")
                PresetsCard(vm, look)
                SectionLabel("Блоки — порядок и видимость")
            }
            item {
                Card {
                    look.blocks.forEachIndexed { i, raw ->
                        val hidden = raw.startsWith("-")
                        val block = runCatching { PlayerBlock.valueOf(raw.removePrefix("-")) }.getOrNull() ?: return@forEachIndexed
                        if (i > 0) Divider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(block.title, color = if (hidden) t.muted else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            SmallIcon(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (hidden) "Показать" else "Скрыть") {
                                vm.updateLook { l -> l.copy(blocks = l.blocks.toMutableList().also { it[i] = if (hidden) block.name else "-" + block.name }) }
                            }
                            SmallIcon(Icons.Rounded.KeyboardArrowUp, "Выше") {
                                if (i > 0) vm.updateLook { l -> l.copy(blocks = l.blocks.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) }
                            }
                            SmallIcon(Icons.Rounded.KeyboardArrowDown, "Ниже") {
                                vm.updateLook { l -> if (i < l.blocks.lastIndex) l.copy(blocks = l.blocks.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) else l }
                            }
                        }
                    }
                }
            }
            item {
                SectionLabel("Обложка")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        ChoiceChips(CoverShape.entries, look.coverShape, { it.title }) { v -> vm.updateLook { it.copy(coverShape = v) } }
                        Spacer(Modifier.height(12.dp))
                        Text("Размер обложки: ${look.coverSize}%", color = t.text, fontSize = 13.sp)
                        AccentSlider(look.coverSize / 100f, 0.5f..1f) { v -> vm.updateLook { it.copy(coverSize = (v * 100).roundToInt().coerceIn(50, 100)) } }
                    }
                    Divider()
                    SwitchRow("Название по центру", "Название и исполнитель посередине экрана", look.titleCenter) { on -> vm.updateLook { it.copy(titleCenter = on) } }
                }
                SectionLabel("Прогресс")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        ChoiceChips(ProgressKind.entries, look.progress, { it.title }) { v -> vm.updateLook { it.copy(progress = v) } }
                        if (look.progress == ProgressKind.SYMBOL) {
                            Spacer(Modifier.height(8.dp))
                            FieldBox(look.symbol, "Символ или эмодзи") { v -> vm.updateLook { it.copy(symbol = v.take(2)) } }
                        }
                        Spacer(Modifier.height(10.dp))
                        ConstructorSeek(look.progress, look.symbol, 0.4f, {}, ui.accentText, t.text.copy(alpha = 0.18f))
                    }
                }
                SectionLabel("Кнопки по краям")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        Text("Слева", color = t.text, fontSize = 13.sp)
                        ChoiceChips(SideButton.entries, look.leftBtn, { it.title }) { v -> vm.updateLook { it.copy(leftBtn = v) } }
                        Spacer(Modifier.height(8.dp))
                        Text("Справа", color = t.text, fontSize = 13.sp)
                        ChoiceChips(SideButton.entries, look.rightBtn, { it.title }) { v -> vm.updateLook { it.copy(rightBtn = v) } }
                    }
                }
                SectionLabel("Фон плеера")
                Card {
                    Column(Modifier.padding(16.dp)) {
                        ChoiceChips(PlayerBg.entries, look.playerBg, { it.title }) { v ->
                            if (v == PlayerBg.IMAGE) bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            else vm.updateLook { it.copy(playerBg = v) }
                        }
                        Text(
                            "«Своя картинка» — отдельно от фона медиатеки; затемнение и размытие берутся из «Своего фона».",
                            color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/** 1.10: готовые и свои пресеты плеера, экспорт и импорт файлом .glowplayer. */
@Composable
private fun PresetsCard(vm: MainViewModel, look: com.glow.player.data.Look) {
    val ui = LocalUi.current
    val t = ui.t
    var name by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf<com.glow.player.data.PlayerPreset?>(null) }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val p = exporting
        if (uri != null && p != null) vm.exportPlayerPreset(p, uri)
        exporting = null
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importPlayerPreset(uri) }
    val builtIn = com.glow.player.data.PlayerPreset.BUILT_IN
    Card {
        Column(Modifier.padding(16.dp)) {
            Text("Готовые", color = t.text, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            ChoiceChips<com.glow.player.data.PlayerPreset?>(builtIn, builtIn.firstOrNull { it.same(look) }, { it?.name.orEmpty() }) { p -> p?.let(vm::applyPlayerPreset) }
            Text("Пресет включает «Свой экран плеера» и меняет блоки, обложку, прогресс, кнопки и фон.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
        if (look.presets.isNotEmpty()) {
            Divider()
            look.presets.forEach { p ->
                val on = p.same(look)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.applyPlayerPreset(p) }.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.name, color = if (on) ui.accentText else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (on) Icon(Icons.Rounded.Check, null, tint = ui.accentText, modifier = Modifier.size(20.dp))
                    SmallIcon(Icons.Rounded.Share, "Сохранить в файл") {
                        exporting = p
                        exportFile.launch("${p.name}.glowplayer")
                    }
                    SmallIcon(Icons.Rounded.Delete, "Удалить пресет") { vm.deletePlayerPreset(p.name) }
                }
            }
        }
        Divider()
        Column(Modifier.padding(16.dp)) {
            FieldBox(name, "Название своего пресета") { name = it.take(40) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Сохранить", Icons.Rounded.Save, primary = true, modifier = Modifier.weight(1f)) {
                    vm.savePlayerPreset(name)
                    name = ""
                }
                BigButton("Из файла", Icons.Rounded.Add, primary = false, modifier = Modifier.weight(1f)) { importFile.launch(arrayOf("*/*")) }
            }
        }
    }
}

@Composable
private fun SmallIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = t.muted, modifier = Modifier.size(22.dp))
    }
}

/* ======================================================================
 * Обложка и цвет плейлиста
 * ====================================================================== */

/** Обложка плейлиста: своя картинка, свой цвет или обложка первого трека. */
@Composable
fun PlaylistCover(vm: MainViewModel?, playlistId: String?, first: com.glow.player.data.Track?, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, size: Int = 192) {
    if (vm == null || playlistId == null) {
        CoverArt(first, modifier, shape, size = size)
        return
    }
    val covers by vm.playlistCovers.collectAsStateWithLifecycle()
    val colors by vm.playlistColors.collectAsStateWithLifecycle()
    val version = covers[playlistId]
    val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, playlistId, version) {
        value = if (version == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                android.graphics.BitmapFactory.decodeFile(vm.playlistCoverFile(playlistId).absolutePath)
                    ?.asImageBitmap()
            }.getOrNull()
        }
    }
    val color = colors[playlistId]
    val bmp = bitmap
    when {
        bmp != null -> androidx.compose.foundation.Image(
            bmp, null, modifier.clip(shape), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
        color != null -> Box(
            modifier.clip(shape).background(Brush.linearGradient(listOf(Color(color), androidx.compose.ui.graphics.lerp(Color(color), Color.Black, 0.45f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(androidx.compose.material.icons.Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.fillMaxSize(0.4f))
        }
        else -> CoverArt(first, modifier, shape, size = size)
    }
}

/** Настройка вида плейлиста: своя обложка и цвет. */
@Composable
fun PlaylistLookRow(vm: MainViewModel, playlistId: String) {
    val ui = LocalUi.current
    val t = ui.t
    val covers by vm.playlistCovers.collectAsStateWithLifecycle()
    val colors by vm.playlistColors.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.setPlaylistCover(playlistId, uri) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (covers.containsKey(playlistId)) "Убрать обложку" else "Своя обложка",
            color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                if (covers.containsKey(playlistId)) vm.clearPlaylistCover(playlistId)
                else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }.padding(horizontal = 6.dp, vertical = 6.dp),
        )
        val current = colors[playlistId]
        Box(
            Modifier.size(26.dp).clip(CircleShape).border(1.dp, t.line, CircleShape).clickable { vm.setPlaylistColor(playlistId, null) },
            contentAlignment = Alignment.Center,
        ) { if (current == null) Icon(Icons.Rounded.Check, "Без цвета", tint = t.muted, modifier = Modifier.size(16.dp)) }
        listOf(0xFF7C5CFF, 0xFFA891E6, 0xFFEC6CB9, 0xFFE5484D, 0xFFFF8A3D, 0xFFF5C542, 0xFF3DD68C, 0xFF3DA9FC, 0xFF5B6B7F).forEach { c ->
            val on = current == c.toInt()
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color(c)).border(if (on) 2.dp else 0.dp, t.text, CircleShape)
                    .clickable { vm.setPlaylistColor(playlistId, c.toInt()) },
            )
        }
    }
}
