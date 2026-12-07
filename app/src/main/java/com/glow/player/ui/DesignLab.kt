package com.glow.player.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AlbumAnim
import com.glow.player.data.AppStyle
import com.glow.player.data.CoverShape
import com.glow.player.data.CustomTheme
import com.glow.player.data.FontChoice
import com.glow.player.data.ListDensity
import com.glow.player.data.Motion
import com.glow.player.data.PlayerBg
import com.glow.player.data.PlayerPreset
import com.glow.player.data.RowKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ======================================================================
 * 1.12 — Glow Design Lab: студия своей темы из 7 шагов с живым предпросмотром.
 * ====================================================================== */

private val STEPS = listOf("Концепция", "Палитра", "Материалы", "Геометрия", "Анимации", "Экраны", "Сохранить")

/** Готовые концепции — быстрый старт. */
private data class Concept(val name: String, val make: (CustomTheme) -> CustomTheme)

private val CONCEPTS = listOf(
    Concept("Полночь") { it.copy(base = AppStyle.AURA, bg = 0xFF0B0B14.toInt(), surface = 0x14FFFFFF, text = 0xFFF2F2F7.toInt(), muted = 0xFF8E8EA0.toInt(), accent = 0xFF7C5CFF.toInt(), line = 0x14FFFFFF, light = false, glow = 1f) },
    Concept("Бумага") { it.copy(base = AppStyle.LIGHT, bg = 0xFFF4F1EA.toInt(), surface = 0xFFFFFFFF.toInt(), text = 0xFF1E1B16.toInt(), muted = 0xFF6E675C.toInt(), accent = 0xFFC2410C.toInt(), line = 0x1F000000, light = true, glow = 0.2f, font = FontChoice.SERIF) },
    Concept("Неон") { it.copy(base = AppStyle.AURA, bg = 0xFF05030A.toInt(), surface = 0x1A0FF0FC, text = 0xFFFFFFFF.toInt(), muted = 0xFF9AA0C8.toInt(), accent = 0xFFFF2BD6.toInt(), line = 0x3300F0FF, light = false, glow = 1.8f, outline = 1f) },
    Concept("Лес") { it.copy(base = AppStyle.ORGANIC, bg = 0xFF0E1A14.toInt(), surface = 0xFF1A2A21.toInt(), text = 0xFFE8F0EA.toInt(), muted = 0xFF8FA898.toInt(), accent = 0xFF3DD68C.toInt(), line = 0x1FFFFFFF, light = false, glow = 0.8f) },
    Concept("Закат") { it.copy(base = AppStyle.AURA, bg = 0xFF1A0F14.toInt(), surface = 0xFF2A1820.toInt(), text = 0xFFFFF1EC.toInt(), muted = 0xFFB89A9A.toInt(), accent = 0xFFFF8A3D.toInt(), line = 0x26FFB199, light = false, glow = 1.2f) },
    Concept("Мрамор") { it.copy(base = AppStyle.SWISS, bg = 0xFFFAFAFA.toInt(), surface = 0xFFFFFFFF.toInt(), text = 0xFF111111.toInt(), muted = 0xFF777777.toInt(), accent = 0xFF111111.toInt(), line = 0x1A000000, light = true, radius = 0, coverRadius = 0, outline = 1f, glow = 0f) },
)

/** Контраст по WCAG: 1..21. */
private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance(); val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private fun Int.c() = Color(this)

/** Тема, заполненная цветами стиля-основы (для новых тем и кнопки «Цвета стиля»). */
private fun filledFrom(th: CustomTheme, tk: Tokens, accent: Color) = th.copy(
    bg = tk.bg.toArgb(), surface = tk.surface.toArgb(), text = tk.text.toArgb(), muted = tk.muted.toArgb(),
    accent = accent.toArgb(), line = tk.line.toArgb(), radius = tk.radius.value.toInt(), coverRadius = tk.coverRadius.value.toInt(),
    light = tk.isLight,
)

/** Достроить поверхности, второстепенный текст и линии из фона, текста и акцента. */
private fun harmonize(th: CustomTheme): CustomTheme {
    val bg = th.bg.c(); val text = th.text.c(); val acc = th.accent.c()
    val light = bg.luminance() > 0.5f
    val surface = if (light) lerp(Color.White, acc, 0.04f) else lerp(bg, Color.White, 0.07f).let { lerp(it, acc, 0.05f) }
    return th.copy(
        surface = surface.toArgb(),
        muted = lerp(text, bg, 0.42f).toArgb(),
        line = text.copy(alpha = 0.12f).toArgb(),
        light = light,
    )
}

@Composable
fun DesignLabScreen(vm: MainViewModel, id: String?, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val themes by vm.customThemes.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // Новая тема начинается с текущих цветов — так проще менять, чем собирать с нуля.
    var th by remember(id) {
        mutableStateOf(themes.firstOrNull { it.id == id } ?: filledFrom(CustomTheme(base = ui.style), t, ui.accent))
    }
    var step by remember { mutableIntStateOf(0) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.themeFromImage(uri, th)?.let { th = it } }
    }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTheme(th, uri)
    }
    BackHandler(step > 0) { step-- }

    val accent = if (th.accent != 0) th.accent.c() else ui.accent
    val tk = tokensFor(th.base, accent).withTheme(th)

    Column(Modifier.fillMaxSize().background(t.bg).statusBarsPadding().navigationBarsPadding()) {
        // Шапка и шаги.
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("Design Lab", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text("Шаг ${step + 1} из ${STEPS.size} · ${STEPS[step]}", color = t.muted, fontSize = 12.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            STEPS.forEachIndexed { i, name ->
                val on = i == step
                val shape = if (t.square) RectangleShape else RoundedCornerShape(14.dp)
                Box(
                    Modifier.height(30.dp).clip(shape)
                        .background(if (on) ui.accent else Color.Transparent)
                        .border(1.dp, if (on) ui.accent else t.line, shape)
                        .clickable { step = i }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}. $name", color = if (on) (if (ui.accent.luminance() > 0.5f) Color.Black else Color.White) else t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        // Живой предпросмотр: три экрана рядом.
        LabPreview(th, tk, accent, Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            when (step) {
                0 -> StepConcept(th, { th = it }, onImage = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, currentAccent = ui.accent)
                1 -> StepPalette(th) { th = it }
                2 -> StepMaterials(th) { th = it }
                3 -> StepGeometry(th) { th = it }
                4 -> StepMotion(th, tk, accent) { th = it }
                5 -> StepScreens(th, settings.look) { th = it }
                else -> StepSave(
                    th, isNew = id == null, onChange = { th = it },
                    onSave = { apply -> vm.saveTheme(th.copy(name = th.name.ifBlank { "Моя тема" }), apply); onBack() },
                    onCode = { clipboard.setText(AnnotatedString(th.toCode())); vm.notify("Код темы скопирован") },
                    onFile = { exportFile.launch(th.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").ifBlank { "theme" } + ".glowtheme") },
                    onDelete = id?.let { { vm.deleteTheme(it); onBack() } },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        // Назад / далее.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) BigButton("Назад", Icons.Rounded.ArrowBack, primary = false, modifier = Modifier.weight(1f)) { step-- }
            if (step < STEPS.lastIndex) BigButton("Далее", Icons.Rounded.Check, primary = true, modifier = Modifier.weight(1f)) { step++ }
        }
    }
}

/* ---------------------------------------------------------------- шаги */

@Composable
private fun LabLabel(text: String, hint: String? = null) {
    val t = LocalUi.current.t
    Text(text, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
    if (hint != null) Text(hint, color = t.muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
}

/** Чипы «Не менять» + варианты. */
@Composable
private fun <T : Any> OptionalChips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T?) -> Unit) {
    ChoiceChips(listOf<T?>(null) + options, selected, { it?.let(label) ?: "Не менять" }) { onSelect(it) }
}

@Composable
private fun StepConcept(th: CustomTheme, onChange: (CustomTheme) -> Unit, onImage: () -> Unit, currentAccent: Color) {
    val t = LocalUi.current.t
    FieldBox(th.name, "Название темы") { onChange(th.copy(name = it.take(40))) }
    LabLabel("Быстрый старт", "Готовая идея — дальше её можно менять на любом шаге")
    ChoiceChips(CONCEPTS, null as Concept?, { it?.name ?: "" }) { c -> c?.let { onChange(it.make(th)) } }
    Spacer(Modifier.height(8.dp))
    BigButton("Палитра из картинки", Icons.Rounded.Add, primary = false, modifier = Modifier.fillMaxWidth(), onClick = onImage)
    LabLabel("Основа", "Стиль задаёт характер: формы плеера, шрифт, эффекты")
    ChoiceChips(AppStyle.entries, th.base, { it.title }) { onChange(th.copy(base = it)) }
    Spacer(Modifier.height(8.dp))
    val accent = if (th.accent != 0) th.accent.c() else currentAccent
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("Цвета стиля", Icons.Rounded.Check, primary = false, modifier = Modifier.weight(1f)) {
            onChange(filledFrom(th, tokensFor(th.base, accent), accent))
        }
        BigButton(if (th.light) "Сделать тёмной" else "Сделать светлой", Icons.Rounded.Check, primary = false, modifier = Modifier.weight(1f)) {
            val base = tokensFor(th.base, accent).withTheme(th)
            onChange(filledFrom(th, base.themed(!base.isLight, accent), accent).copy(radius = th.radius, coverRadius = th.coverRadius))
        }
    }
    Text("Тема хранит только то, что ты изменил: «Не менять» оставляет твои текущие настройки.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
}

private enum class Slot(val title: String) { BG("Фон"), SURFACE("Карточки"), TEXT("Текст"), MUTED("Второстепенный текст"), ACCENT("Акцент"), LINE("Линии") }

private fun CustomTheme.get(s: Slot) = when (s) { Slot.BG -> bg; Slot.SURFACE -> surface; Slot.TEXT -> text; Slot.MUTED -> muted; Slot.ACCENT -> accent; Slot.LINE -> line }
private fun CustomTheme.set(s: Slot, v: Int) = when (s) {
    Slot.BG -> copy(bg = v); Slot.SURFACE -> copy(surface = v); Slot.TEXT -> copy(text = v)
    Slot.MUTED -> copy(muted = v); Slot.ACCENT -> copy(accent = v); Slot.LINE -> copy(line = v)
}

@Composable
private fun StepPalette(th: CustomTheme, onChange: (CustomTheme) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var open by remember { mutableStateOf<Slot?>(null) }
    Slot.entries.forEach { slot ->
        val value = th.get(slot)
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(t.radius)).background(t.surface)) {
            Row(
                Modifier.fillMaxWidth().clickable { open = if (open == slot) null else slot }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(value.c()).border(1.dp, t.line, CircleShape))
                Text(slot.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Text("#" + Integer.toHexString(value).uppercase().padStart(8, '0'), color = t.muted, fontSize = 12.sp)
            }
            if (open == slot) ColorEditor(value) { onChange(th.set(slot, it)) }
        }
    }
    LabLabel("Гармония", "Подбор оттенков к акценту")
    val acc = th.accent.c()
    ChoiceChips(listOf("Соседний" to 30f, "Триада" to 120f, "Контраст" to 180f, "Теплее" to -20f), null as Pair<String, Float>?, { it?.first ?: "" }) { p ->
        p?.let { onChange(th.copy(accent = acc.shiftHue(it.second).toArgb())) }
    }
    Spacer(Modifier.height(8.dp))
    BigButton("Достроить остальные цвета", Icons.Rounded.Check, primary = false, modifier = Modifier.fillMaxWidth()) { onChange(harmonize(th)) }
    // Проверка читаемости.
    LabLabel("Читаемость", "Контраст по WCAG: от 4.5 — хорошо, от 3 — терпимо для крупного")
    val bg = th.bg.c()
    val card = th.surface.c().compositeOver(bg)
    val checks = listOf(
        Triple("Текст на фоне", contrast(th.text.c(), bg), 4.5f),
        Triple("Текст на карточке", contrast(th.text.c(), card), 4.5f),
        Triple("Второстепенный текст", contrast(th.muted.c(), bg), 3f),
        Triple("Акцент на фоне", contrast(acc, bg), 3f),
    )
    checks.forEach { (name, r, need) ->
        val ok = r >= need
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Color(0xFF3DD68C) else Color(0xFFE5484D)))
            Text(name, color = t.text, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
            Text("%.1f".format(r), color = if (ok) t.muted else Color(0xFFE5484D), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (checks.any { it.second < it.third }) {
        Spacer(Modifier.height(8.dp))
        BigButton("Исправить читаемость", Icons.Rounded.Check, primary = true, modifier = Modifier.fillMaxWidth()) {
            val light = bg.luminance() > 0.5f
            var n = th
            if (contrast(n.text.c(), bg) < 4.5f || contrast(n.text.c(), card) < 4.5f) n = n.copy(text = (if (light) Color(0xFF111114) else Color(0xFFF4F4F6)).toArgb())
            if (contrast(n.muted.c(), bg) < 3f) n = n.copy(muted = lerp(n.text.c(), bg, 0.38f).toArgb())
            var a = n.accent.c()
            repeat(8) { if (contrast(a, bg) < 3f) a = lerp(a, if (light) Color.Black else Color.White, 0.18f) }
            onChange(n.copy(accent = a.toArgb()))
        }
    }
}

@Composable
private fun StepMaterials(th: CustomTheme, onChange: (CustomTheme) -> Unit) {
    val surf = th.surface.c()
    LabLabel("Прозрачность карточек: ${((1f - surf.alpha) * 100).toInt()}%", "Стекло — сквозь карточки видно фон")
    AccentSlider(1f - surf.alpha, 0f..0.95f) { v -> onChange(th.copy(surface = surf.copy(alpha = 1f - v).toArgb())) }
    val line = th.line.c()
    LabLabel("Заметность линий: ${(line.alpha * 100).toInt()}%")
    AccentSlider(line.alpha, 0f..1f) { v -> onChange(th.copy(line = line.copy(alpha = v).toArgb())) }
    LabLabel("Свечение", "Ореол вокруг обложки и кнопок")
    OptionalChips(listOf(0f, 0.5f, 1f, 1.5f, 2f), th.glow, { when (it) { 0f -> "Нет"; 0.5f -> "Слабое"; 1f -> "Обычное"; 1.5f -> "Яркое"; else -> "Максимум" } }) { onChange(th.copy(glow = it)) }
    LabLabel("Обводка карточек")
    OptionalChips(listOf(0f, 1f, 2f, 3f), th.outline, { if (it == 0f) "Нет" else "${it.toInt()} dp" }) { onChange(th.copy(outline = it)) }
    LabLabel("Глубина", "Тени, уровни и наклон при движении телефона")
    OptionalChips(listOf(true, false), th.depth, { if (it) "Вкл" else "Выкл" }) { onChange(th.copy(depth = it)) }
    // 2.0: «фишки» стилей — частицы, фон плеера, стеклянное окно.
    LabLabel("Частицы", "Форма огоньков вокруг обложки")
    OptionalChips(com.glow.player.data.ParticleShape.entries, th.particles, { it.title }) { onChange(th.copy(particles = it)) }
    LabLabel("Фон плеера стиля")
    OptionalChips(com.glow.player.data.Backdrop.entries, th.backdrop, { it.title }) { onChange(th.copy(backdrop = it)) }
    LabLabel("Окно вокруг плеера", "Для основ Material Glass и Glass")
    OptionalChips(listOf(true, false), th.card, { if (it) "Вкл" else "Выкл" }) { onChange(th.copy(card = it)) }
}

@Composable
private fun StepGeometry(th: CustomTheme, onChange: (CustomTheme) -> Unit) {
    val r = th.radius.coerceAtLeast(0)
    LabLabel("Скругление карточек: $r")
    AccentSlider(r.toFloat(), 0f..32f) { onChange(th.copy(radius = it.toInt())) }
    val cr = th.coverRadius.coerceAtLeast(0)
    LabLabel("Скругление обложек: $cr")
    AccentSlider(cr.toFloat(), 0f..60f) { onChange(th.copy(coverRadius = it.toInt())) }
    LabLabel("Шрифт", "«Системный» — шрифт стиля-основы")
    OptionalChips(FontChoice.entries.filter { it != FontChoice.CUSTOM }, th.font, { it.title }) { onChange(th.copy(font = it)) }
}

@Composable
private fun StepMotion(th: CustomTheme, tk: Tokens, accent: Color, onChange: (CustomTheme) -> Unit) {
    LabLabel("Переходы между экранами")
    OptionalChips(Motion.entries, th.motion, { it.title }) { onChange(th.copy(motion = it)) }
    LabLabel("Смена альбома", "Как экран плеера переходит к другому альбому")
    OptionalChips(AlbumAnim.entries, th.albumAnim, { it.title }) { onChange(th.copy(albumAnim = it)) }
    // Демонстрация: обложка меняется каждые 2 секунды выбранным переходом.
    val ms = when (th.motion) { Motion.FAST -> 250; Motion.OFF -> 0; else -> 600 }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); n++ } }
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            n,
            transitionSpec = {
                val d = ms.coerceAtLeast(1)
                when (th.albumAnim ?: AlbumAnim.DEPTH) {
                    AlbumAnim.OFF -> fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    AlbumAnim.FADE -> fadeIn(tween(d)) togetherWith fadeOut(tween(d))
                    AlbumAnim.SLIDE -> slideInHorizontally(tween(d)) { it } togetherWith slideOutHorizontally(tween(d)) { -it }
                    AlbumAnim.DEPTH -> (scaleIn(tween(d), 0.7f) + fadeIn(tween(d))) togetherWith (scaleOut(tween(d), 1.2f) + fadeOut(tween(d)))
                }
            },
            label = "labAlbum",
        ) { k ->
            val c = accent.shiftHue(k % 4 * 70f)
            Box(
                Modifier.size(110.dp).clip(RoundedCornerShape(tk.coverRadius.coerceAtMost(40.dp)))
                    .background(Brush.linearGradient(listOf(c, c.shiftHue(40f).copy(alpha = 0.6f), tk.bg))),
            )
        }
    }
    LabLabel("Реакция на музыку", "Насколько частицы и свечение качаются в такт")
    OptionalChips(listOf(0f, 0.5f, 1f, 1.5f, 2f), th.beat, { "${(it * 100).toInt()}%" }) { onChange(th.copy(beat = it)) }
    LabLabel("Анимации интерфейса")
    OptionalChips(listOf(true, false), th.animations, { if (it) "Вкл" else "Выкл" }) { onChange(th.copy(animations = it)) }
}

@Composable
private fun StepScreens(th: CustomTheme, look: com.glow.player.data.Look, onChange: (CustomTheme) -> Unit) {
    LabLabel("Медиатека: строки")
    OptionalChips(RowKind.entries, th.rows, { it.title }) { onChange(th.copy(rows = it)) }
    LabLabel("Медиатека: плотность")
    OptionalChips(ListDensity.entries, th.density, { it.title }) { onChange(th.copy(density = it)) }
    LabLabel("Now Playing", "Вид экрана плеера из конструктора")
    val presets = PlayerPreset.BUILT_IN + look.presets + PlayerPreset.of("Как сейчас", look)
    ChoiceChips(listOf<PlayerPreset?>(null) + presets, th.player?.let { p -> presets.firstOrNull { it == p } ?: p }, { it?.name ?: "Не менять" }) { onChange(th.copy(player = it)) }
    // 2.0: пресет можно донастроить прямо здесь — обложка, кнопки, полоска, формы, рамки, окно.
    th.player?.let { p ->
        var open by remember { mutableStateOf(false) }
        Text(
            if (open) "Свернуть настройку плеера" else "Настроить плеер подробно",
            color = LocalUi.current.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp).clickable { open = !open }.padding(vertical = 6.dp),
        )
        if (open) PresetEditor(p) { onChange(th.copy(player = it.copy(name = it.name.ifBlank { th.name }))) }
    }
    Text(
        "Главная повторяет цвета, формы и материалы темы. Свою картинку фона плеера тема не переносит.",
        color = LocalUi.current.t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun StepSave(
    th: CustomTheme,
    isNew: Boolean,
    onChange: (CustomTheme) -> Unit,
    onSave: (apply: Boolean) -> Unit,
    onCode: () -> Unit,
    onFile: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val t = LocalUi.current.t
    FieldBox(th.name, "Название темы") { onChange(th.copy(name = it.take(40))) }
    LabLabel("Что войдёт в тему")
    val parts = buildList {
        add("Основа: ${th.base.title}, цвета, скругления ${th.radius.coerceAtLeast(0)}/${th.coverRadius.coerceAtLeast(0)}")
        th.glow?.let { add("Свечение ×${"%.1f".format(it)}") }
        th.outline?.let { add("Обводка ${it.toInt()} dp") }
        th.depth?.let { add("Глубина: ${if (it) "вкл" else "выкл"}") }
        th.font?.let { add("Шрифт: ${it.title}") }
        th.rows?.let { add("Строки: ${it.title}") }
        th.density?.let { add("Плотность: ${it.title}") }
        th.motion?.let { add("Переходы: ${it.title}") }
        th.albumAnim?.let { add("Смена альбома: ${it.title}") }
        th.beat?.let { add("Реакция на музыку ${(it * 100).toInt()}%") }
        th.animations?.let { add("Анимации: ${if (it) "вкл" else "выкл"}") }
        th.player?.let { add("Плеер: ${it.name}") }
    }
    parts.forEach { Text("• $it", color = t.text, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
    Spacer(Modifier.height(14.dp))
    BigButton("Сохранить и применить", Icons.Rounded.Check, primary = true, modifier = Modifier.fillMaxWidth()) { onSave(true) }
    Spacer(Modifier.height(10.dp))
    BigButton("Только сохранить", Icons.Rounded.Save, primary = false, modifier = Modifier.fillMaxWidth()) { onSave(false) }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("Код", Icons.Rounded.Share, primary = false, modifier = Modifier.weight(1f), onClick = onCode)
        BigButton("Файл .glowtheme", Icons.Rounded.Share, primary = false, modifier = Modifier.weight(1f), onClick = onFile)
    }
    Text("Файл .glowtheme откроется и в Glow на ПК (стили, которых там нет, заменятся похожими).", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    if (!isNew && onDelete != null) {
        Text(
            "Удалить тему", color = Color(0xFFE5484D), fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 18.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onDelete).padding(8.dp),
        )
    }
}

/* ---------------------------------------------------------------- предпросмотр */

/** Три экрана рядом: медиатека, главная и плеер — в цветах и формах темы. */
@Composable
private fun LabPreview(th: CustomTheme, tk: Tokens, accent: Color, modifier: Modifier) {
    val context = LocalContext.current
    val styleFont = rememberStyleFont(characterFor(th.base).font)
    val font: FontFamily? = when (val f = th.font) {
        null, FontChoice.SYSTEM -> styleFont ?: traitsFor(th.base).font
        else -> remember(f) { fontFor(context, f) }
    }
    val outline = (th.outline ?: traitsFor(th.base).border.value).dp
    val glow = (th.glow ?: 1f) * tk.glowFactor
    val depth = th.depth ?: LocalUi.current.depth
    val p = PreviewSpec(tk, accent, font, outline, glow, depth)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MiniPhone(p, Modifier.weight(1f)) { MiniLibrary(p, th.rows ?: RowKind.COVER, (th.density ?: ListDensity.NORMAL).scale) }
        MiniPhone(p, Modifier.weight(1f)) { MiniHome(p) }
        MiniPhone(p, Modifier.weight(1f)) { MiniPlayer(p, th.player) }
    }
}

private data class PreviewSpec(val tk: Tokens, val accent: Color, val font: FontFamily?, val outline: Dp, val glow: Float, val depth: Boolean)

@Composable
private fun MiniPhone(p: PreviewSpec, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.aspectRatio(0.56f).clip(shape).background(p.tk.bg).border(1.dp, LocalUi.current.t.line, shape).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun MiniText(p: PreviewSpec, s: String, size: Int, color: Color = p.tk.text, bold: Boolean = false, center: Boolean = false, modifier: Modifier = Modifier) {
    Text(
        s, color = color, fontSize = size.sp, lineHeight = (size + 2).sp, fontFamily = p.font,
        fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (center) TextAlign.Center else null, modifier = modifier,
    )
}

/** Карточка в стиле темы: поверхность, обводка, тень глубины. */
private fun Modifier.miniCard(p: PreviewSpec, shape: Shape): Modifier =
    (if (p.depth) shadow(4.dp, shape, clip = false) else this)
        .clip(shape).background(p.tk.surface)
        .then(if (p.outline > 0.dp) Modifier.border(p.outline.coerceAtMost(1.5.dp), p.tk.line, shape) else Modifier)

private fun miniShape(r: Dp, max: Dp = 8.dp): Shape = if (r == 0.dp) RectangleShape else RoundedCornerShape((r / 2.5f).coerceAtMost(max))

private fun coverBrush(p: PreviewSpec, shift: Float) = Brush.linearGradient(listOf(p.accent.shiftHue(shift), p.accent.shiftHue(shift + 40f).copy(alpha = 0.55f), p.tk.surface))

@Composable
private fun ColumnScope.MiniLibrary(p: PreviewSpec, rows: RowKind, scale: Float) {
    MiniText(p, "Медиатека", 11, bold = true)
    val cover = miniShape(p.tk.coverRadius, 5.dp)
    if (rows == RowKind.TILE) {
        repeat(2) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(2) { c ->
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(cover).background(coverBrush(p, (r * 2 + c) * 60f)))
                        MiniText(p, listOf("Dream", "Night", "Velvet", "Moon")[r * 2 + c], 7, if (r + c == 0) p.accent else p.tk.text)
                    }
                }
            }
        }
    } else {
        listOf("Moonlight" to "Starfall", "Lost Night" to "Velvet", "Aurora" to "Nova", "Echoes" to "Tide").forEachIndexed { i, (a, b) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (rows) {
                    RowKind.COVER -> Box(Modifier.size((16 * scale).dp).clip(cover).background(coverBrush(p, i * 60f)))
                    RowKind.NUMBER -> MiniText(p, "${i + 1}", 8, p.tk.muted, modifier = Modifier.width(10.dp))
                    else -> {}
                }
                Column(Modifier.padding(start = 4.dp).weight(1f)) {
                    MiniText(p, a, (8 * scale).toInt().coerceAtLeast(6), if (i == 0) p.accent else p.tk.text, bold = true)
                    MiniText(p, b, (7 * scale).toInt().coerceAtLeast(5), p.tk.muted)
                }
            }
        }
    }
    Spacer(Modifier.weight(1f))
    val bar = miniShape(p.tk.radius)
    Row(Modifier.fillMaxWidth().miniCard(p, bar).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(cover).background(coverBrush(p, 0f)))
        MiniText(p, "Сейчас", 7, modifier = Modifier.padding(start = 4.dp).weight(1f))
        Box(Modifier.size(10.dp).clip(CircleShape).background(p.tk.primaryButton))
    }
}

@Composable
private fun ColumnScope.MiniHome(p: PreviewSpec) {
    MiniText(p, "Добрый вечер", 10, bold = true)
    val card = miniShape(p.tk.radius)
    Box(
        Modifier.fillMaxWidth().height(46.dp).then(if (p.depth) Modifier.shadow(4.dp, card, clip = false) else Modifier).clip(card)
            .background(Brush.linearGradient(listOf(p.accent.copy(alpha = 0.85f), p.accent.shiftHue(50f).copy(alpha = 0.4f), p.tk.surface))),
        contentAlignment = Alignment.BottomStart,
    ) { MiniText(p, "Микс дня", 8, Color.White, bold = true, modifier = Modifier.padding(4.dp)) }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(2) { i ->
            Column(Modifier.weight(1f).miniCard(p, card).padding(4.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.3f).clip(miniShape(p.tk.coverRadius, 5.dp)).background(coverBrush(p, 90f + i * 80f)))
                MiniText(p, if (i == 0) "Недавние" else "Любимое", 7, bold = true)
            }
        }
    }
    MiniText(p, "Для тебя", 8, p.tk.muted, bold = true)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i -> Box(Modifier.weight(1f).aspectRatio(1f).clip(miniShape(p.tk.coverRadius, 5.dp)).background(coverBrush(p, 200f + i * 40f))) }
    }
}

@Composable
private fun ColumnScope.MiniPlayer(p: PreviewSpec, preset: PlayerPreset?) {
    val bg = preset?.playerBg ?: PlayerBg.STYLE
    val shapeKind = preset?.coverShape
    val coverShape: Shape = when (shapeKind) {
        CoverShape.CIRCLE, CoverShape.VINYL -> CircleShape
        CoverShape.SQUARE -> RectangleShape
        else -> miniShape(p.tk.coverRadius, 12.dp)
    }
    val frac = (preset?.coverSize ?: 88) / 100f
    Box(
        Modifier.fillMaxWidth().weight(1f).then(
            when (bg) {
                PlayerBg.GRADIENT, PlayerBg.BLUR -> Modifier.clip(RoundedCornerShape(8.dp)).background(Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.45f), p.tk.bg)))
                else -> Modifier
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (p.glow > 0.05f) Box(Modifier.fillMaxWidth(frac).aspectRatio(1f).background(Brush.radialGradient(listOf(p.accent.copy(alpha = (0.45f * p.glow).coerceAtMost(0.8f)), Color.Transparent))))
        Box(
            Modifier.fillMaxWidth(frac * 0.8f).aspectRatio(1f)
                .then(if (p.depth) Modifier.shadow(8.dp, coverShape, clip = false) else Modifier)
                .clip(coverShape).background(coverBrush(p, 0f)),
            contentAlignment = Alignment.Center,
        ) { if (shapeKind == CoverShape.VINYL) Box(Modifier.size(8.dp).clip(CircleShape).background(p.tk.bg)) }
    }
    val center = preset?.titleCenter ?: true
    MiniText(p, "Moonlight Dream", 9, bold = true, center = center, modifier = Modifier.fillMaxWidth())
    MiniText(p, "Starfall", 7, p.tk.muted, center = center, modifier = Modifier.fillMaxWidth())
    Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(p.tk.line)) {
        Box(Modifier.fillMaxWidth(0.4f).height(2.dp).background(p.accent))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(p.tk.muted))
        Box(Modifier.size(18.dp).clip(if (p.tk.square) RectangleShape else CircleShape).background(p.tk.primaryButton))
        Box(Modifier.size(8.dp).clip(CircleShape).background(p.tk.muted))
    }
}
