package com.glow.player.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.FolderInfo
import com.glow.player.data.AppSettings
import com.glow.player.data.AccentMode
import com.glow.player.data.Backdrop
import com.glow.player.data.AlbumLayout
import com.glow.player.data.TrackDensity
import com.glow.player.data.ParticleShape
import com.glow.player.data.GlassLevel
import com.glow.player.data.CoverMotion
import com.glow.player.data.CoverStyle
import com.glow.player.data.FontChoice
import com.glow.player.data.HeadsetAction
import com.glow.player.data.ProgressStyle
import androidx.compose.foundation.horizontalScroll
import com.glow.player.data.AppStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance

@Composable
fun SettingsScreen(
    settings: AppSettings,
    folders: List<FolderInfo>,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onFolderExcluded: (String, Boolean) -> Unit,
    onRescan: () -> Unit,
    onOpenEq: () -> Unit,
    analysis: com.glow.player.MainViewModel.AnalysisState,
    analyzedCount: Int,
    totalCount: Int,
    onAnalyzeNow: () -> Unit,
    onStopAnalysis: () -> Unit,
    onResetAnalysis: () -> Unit,
    onPickFont: () -> Unit,
    onBack: () -> Unit,
    extras: @Composable () -> Unit = {},
    extraSections: List<@Composable () -> Unit> = emptyList(),
    page: SettingsPage? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val sections = extraSections.ifEmpty { listOf(extras) }
    var pickerOpen by remember { mutableStateOf(false) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsJump(listState)
    // Раздел открывали — «новое» в нём больше не новое.
    if (page != null) androidx.compose.runtime.DisposableEffect(page) {
        onDispose {
            val ids = WhatsNew.items.filter { it.page == page }.map { it.id }
            onChange { s -> s.look.newSeen?.let { seen -> if (seen.containsAll(ids)) s else s.copy(look = s.look.copy(newSeen = seen + ids)) } ?: s }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent)
        // Список ленивый: строится только то, что видно на экране, — настройки открываются мгновенно.
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item(key = "s0") { Column {
            if (ui.oneHand) Spacer(Modifier.height((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.2f).dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = ui.style == AppStyle.GLASS)
                FitText(
                    page?.title ?: "Настройки", maxLines = 2,
                    color = t.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }

            } }
            if (page == null || pageOf("Стиль") == page) item(key = "s1") { Column {
            SectionLabel("Стиль")
            AppStyle.entries.filter { !it.minimal && !it.md3 && !it.night }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { style ->
                        StyleCard(style, selected = settings.style == style, Modifier.weight(1f)) {
                            onChange { it.copy(style = style, look = it.look.copy(themeId = "")) }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            } }
            if (page == null || pageOf("Material 3") == page) item(key = "s2") { Column {
            SectionLabel("Material 3")
            AppStyle.entries.filter { it.md3 }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { style ->
                        StyleCard(style, selected = settings.style == style, Modifier.weight(1f)) {
                            onChange { it.copy(style = style, look = it.look.copy(themeId = "")) }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            } }
            if (page == null || pageOf("Минимализм") == page) item(key = "s3") { Column {
                        SectionLabel("Минимализм")
            AppStyle.entries.filter { it.minimal }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { style ->
                        StyleCard(style, selected = settings.style == style, Modifier.weight(1f)) {
                            onChange { it.copy(style = style, look = it.look.copy(themeId = "")) }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }

            } }
            if (page == null || pageOf("Ночь") == page) item(key = "s4") { Column {
            SectionLabel("Ночь")
            AppStyle.entries.filter { it.night }.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { style ->
                        StyleCard(style, selected = settings.style == style, Modifier.weight(1f)) {
                            onChange { it.copy(style = style, look = it.look.copy(themeId = "")) }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            Card {
                SwitchRow(
                    "Нарисованная сцена вместо обложки",
                    "В ночных стилях: луна, облака и спящий кот (в «Сказке» и «Замке» — замок) вместо обложки трека",
                    settings.nightScene,
                ) { on -> onChange { it.copy(nightScene = on) } }
                Divider()
                SwitchRow(
                    "Живая ночь",
                    "Облака медленно плывут, звёзды мерцают, у играющего трека пульсирует созвездие. В энергосбережении замирает",
                    settings.liveNight,
                ) { on -> onChange { it.copy(liveNight = on) } }
                Divider()
                SwitchRow(
                    "Живая ночь в других стилях",
                    "Звёзды, облака и созвездие поверх фона любого стиля",
                    settings.liveNightAll,
                ) { on -> onChange { it.copy(liveNightAll = on) } }
            }

            } }
            if (page == null || pageOf("Тема") == page) item(key = "s5") { Column {
            SectionLabel("Тема")
            Card {
                Column(Modifier.padding(16.dp)) {
                    ChoiceChips(com.glow.player.data.ThemeMode.entries, settings.themeMode, { it.title }) { v -> onChange { it.copy(themeMode = v) } }
                    Text(
                        "Светлая и тёмная версия есть у каждого стиля. «Как в стиле» — так, как стиль задуман.",
                        color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            } }
            if (page == null || pageOf("Акцентный цвет") == page) item(key = "s6") { Column {
            SectionLabel("Акцентный цвет")
            Card {
                // Режим: из обложки / свой / смешать
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccentMode.entries.forEach { mode ->
                        val on = settings.accentMode == mode
                        val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(shape)
                                .background(if (on) ui.accent else Color.Transparent)
                                .border(1.dp, if (on) ui.accent else t.line, shape)
                                .clickable(role = Role.RadioButton) { onChange { it.copy(accentMode = mode) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                mode.title,
                                color = if (on) (if (ui.accent.luminance() > 0.5f) Color.Black else Color.White) else t.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Text(
                    when (settings.accentMode) {
                        AccentMode.COVER -> "Цвет берётся из обложки каждого трека"
                        AccentMode.CUSTOM -> "Всегда твой цвет — и в свечении, и в кнопках"
                        AccentMode.MIX -> "Цвет обложки, подтянутый к твоему"
                    },
                    color = t.muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (settings.accentMode != AccentMode.COVER) {
                    Column(Modifier.padding(16.dp)) {
                        SwatchGrid(
                            selected = settings.customAccent,
                            onSelect = { c -> onChange { it.copy(customAccent = c) } },
                            onOpenPicker = { pickerOpen = true },
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Палитра · #${settings.customAccent.toHex()}",
                            color = ui.accentText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable(role = Role.Button) { pickerOpen = true }
                                .padding(vertical = 8.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                }
                Divider()
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Сила свечения", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("${(settings.glow * 100).toInt()}%", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    AccentSlider(settings.glow, 0f..1f) { v -> onChange { it.copy(glow = v) } }
                    if (ui.t.glowFactor == 0f) {
                        Text("В этом стиле свечение не используется", color = t.muted, fontSize = 12.sp)
                    }
                }
            }

            } }
            if (page == null || pageOf("Экран плеера") == page) item(key = "s7") { Column {
            SectionLabel("Экран плеера")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("Обложка", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(CoverStyle.entries, settings.coverStyle, { it.title }) { v -> onChange { it.copy(coverStyle = v) } }
                    if (settings.coverStyle != CoverStyle.FULL) {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Размер обложки", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${(settings.coverScale * 100).toInt()}%", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        AccentSlider(settings.coverScale, 0.6f..1f) { v -> onChange { it.copy(coverScale = v) } }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Живая обложка", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(CoverMotion.entries, settings.coverMotion, { it.title }) { v -> onChange { it.copy(coverMotion = v) } }
                    Text(
                        when (settings.coverMotion) {
                            CoverMotion.NONE -> "Обложка стоит на месте"
                            CoverMotion.BREATHE -> "Медленно и еле заметно «дышит»"
                            CoverMotion.PARALLAX -> "Смещается и наклоняется вслед за телефоном"
                            CoverMotion.KEN_BURNS -> "Плавный наезд и панорама по картинке"
                            CoverMotion.BEAT -> "Пульсирует на ударах баса"
                        },
                        color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Фон", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(Backdrop.entries, settings.backdrop, { it.title }) { v -> onChange { it.copy(backdrop = v) } }
                    Text(
                        "Работает в стилях Aura, Dynamic Art, Dark Premium и Clean Light. Волны и частицы реагируют на бас.",
                        color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Полоса прогресса", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(ProgressStyle.entries, settings.progressStyle, { it.title }) { v -> onChange { it.copy(progressStyle = v) } }
                }
                Divider()
                SwitchRow("Минималистичный режим", "Только обложка, название, прогресс и три кнопки. Касание показывает остальное", settings.minimalMode) { on ->
                    onChange { it.copy(minimalMode = on) }
                }
                Divider()
                SwitchRow("Альбом под названием", "Показывать название альбома", settings.showAlbum) { on -> onChange { it.copy(showAlbum = on) } }
                Divider()
                SwitchRow("Кнопка «В избранное»", "Сердечко рядом с названием", settings.showFavorite) { on -> onChange { it.copy(showFavorite = on) } }
                Divider()
                SwitchRow("Перемешать и повтор", "Кнопки по краям от управления", settings.showShuffleRepeat) { on -> onChange { it.copy(showShuffleRepeat = on) } }
                Divider()
                SwitchRow("Кнопка «Очередь»", "Внизу экрана плеера", settings.showQueueButton) { on -> onChange { it.copy(showQueueButton = on) } }
                if (settings.style == AppStyle.MATERIAL_GLASS || settings.style == AppStyle.GLASS) {
                    Divider()
                    SwitchRow("Окно вокруг плеера", "Стеклянная панель под названием и кнопками", settings.look.glassCard) { on -> onChange { it.copy(look = it.look.copy(glassCard = on)) } }
                }
            }

            } }
            if (page == null || pageOf("Шрифт") == page) item(key = "s8") { Column {
            SectionLabel("Шрифт")
            Card {
                Column(Modifier.padding(16.dp)) {
                    ChoiceChips(FontChoice.entries, settings.font, { it.title }) { v ->
                        if (v == FontChoice.CUSTOM) onPickFont() else onChange { it.copy(font = v) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (settings.font == FontChoice.CUSTOM) "Свой шрифт загружен. Нажми «Свой файл», чтобы выбрать другой."
                        else "«Свой файл» — выбери .ttf или .otf, например скачанный с Google Fonts.",
                        color = t.muted,
                        fontSize = 12.sp,
                    )
                }
                if (settings.style == AppStyle.GLASS || settings.style == AppStyle.MATERIAL_GLASS) {
                    Divider()
                    Column(Modifier.padding(16.dp)) {
                        Text("Интенсивность стекла", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        ChoiceChips(GlassLevel.entries, settings.glassLevel, { it.title }) { v -> onChange { it.copy(glassLevel = v) } }
                        Text(settings.glassLevel.subtitle, color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    Divider()
                    SwitchRow(
                        "Размытие под стеклом",
                        "Настоящий blur под мини-плеером и навигацией (Android 12+). На слабых телефонах лучше выключить",
                        settings.glassBlur,
                    ) { on -> onChange { it.copy(glassBlur = on) } }
                }
            }

            } }
            if (page == null || pageOf("Партиклы в бит") == page) item(key = "s9") { Column {
            SectionLabel("Партиклы в бит")
            Card {
                SwitchRow("Партиклы", "Вылетают из-за обложки на ударах — в плеере и мини-плеере", settings.particles) { on ->
                    onChange { it.copy(particles = on) }
                }
                if (settings.particles) {
                    Divider()
                    Column(Modifier.padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Интенсивность", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${(settings.particleIntensity * 100).toInt()}%", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        AccentSlider(settings.particleIntensity, 0.1f..1f) { v -> onChange { it.copy(particleIntensity = v) } }
                        Spacer(Modifier.height(8.dp))
                        Text("Форма", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        ChoiceChips(ParticleShape.entries, settings.particleShape, { it.title }) { v -> onChange { it.copy(particleShape = v) } }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Синхронизация", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${settings.particleSyncMs} мс", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        AccentSlider(settings.particleSyncMs.toFloat(), 0f..500f) { v -> onChange { it.copy(particleSyncMs = v.toInt()) } }
                        Text(
                            "Если вспышки опережают удары — увеличь, если опаздывают — уменьши. С Bluetooth-наушниками обычно нужно 250–400 мс.",
                            color = t.muted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            } }
            if (page == null || pageOf("Звук") == page) item(key = "s10") { Column {
            SectionLabel("Звук")
            Card {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Button, onClick = onOpenEq)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text("Эквалайзер и звук", modifier = Modifier.settingsSpot("Эквалайзер и звук"), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (settings.eqEnabled) "Включён · ${settings.eqPreset}" else "Выключен",
                            color = t.muted,
                            fontSize = 12.sp,
                        )
                    }
                    Text("›", color = t.muted, fontSize = 24.sp)
                }
            }

            } }
            if (page == null || pageOf("Гарнитура и наушники") == page) item(key = "s11") { Column {
            SectionLabel("Гарнитура и наушники")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("Два нажатия", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(HeadsetAction.entries, settings.headsetDouble, { it.title }) { v -> onChange { it.copy(headsetDouble = v) } }
                    Spacer(Modifier.height(12.dp))
                    Text("Три нажатия", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(HeadsetAction.entries, settings.headsetTriple, { it.title }) { v -> onChange { it.copy(headsetTriple = v) } }
                    Spacer(Modifier.height(6.dp))
                    Text("Одно нажатие — пауза / продолжить.", color = t.muted, fontSize = 12.sp)
                }
                Divider()
                SwitchRow("Продолжать при подключении", "Наушники или Bluetooth подключились — музыка продолжается", settings.resumeOnConnect) { on ->
                    onChange { it.copy(resumeOnConnect = on) }
                }
            }

            } }
            if (page == null || pageOf("Движение") == page) item(key = "s12") { Column {
            SectionLabel("Движение")
            Card {
                SwitchRow("Плавные анимации", "Переходы, пульсация свечения, эквалайзер", settings.animations) { on ->
                    onChange { it.copy(animations = on) }
                }
            }

            } }
            if (page == null || pageOf("Воспроизведение") == page) item(key = "s13") { Column {
            SectionLabel("Воспроизведение")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Box(Modifier.weight(1f)) { RowTitle("Кроссфейд") }
                        Text(
                            if (settings.crossfadeSec == 0) "Выкл" else "${settings.crossfadeSec} с",
                            color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    AccentSlider(settings.crossfadeSec.toFloat(), 0f..12f) { v -> onChange { it.copy(crossfadeSec = v.toInt()) } }
                    Text("Треки плавно перетекают друг в друга", color = t.muted, fontSize = 12.sp)
                }
                if (settings.crossfadeSec > 0) {
                    Divider()
                    SwitchRow("Кроссфейд внутри альбома", "Выкл — альбомы играют без пауз и наложений (gapless)", settings.crossfadeInAlbum) { on ->
                        onChange { it.copy(crossfadeInAlbum = on) }
                    }
                }
                Divider()
                SwitchRow("Плавный старт", "Музыка не начинается резко на полной громкости", settings.fadeIn) { on -> onChange { it.copy(fadeIn = on) } }
                Divider()
                SwitchRow("Умное перемешивание", "Без одного исполнителя подряд, недавно звучавшее — в конец", settings.smartShuffle) { on ->
                    onChange { it.copy(smartShuffle = on) }
                }
                Divider()
                SwitchRow(
                    "Умный микс",
                    if (analyzedCount == 0) "Перемешивает так, чтобы темп не скакал. Сначала нужен анализ музыки: «Медиатека» → «Анализ музыки»"
                    else "Перемешивает так, чтобы темп не скакал. Темп известен у $analyzedCount из $totalCount треков",
                    settings.look.tempoMix,
                ) { on -> onChange { it.copy(look = it.look.copy(tempoMix = on)) } }
                Divider()
                Column(Modifier.padding(16.dp)) {
                    Text("Не повторять трек", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(listOf(0, 1, 3, 12, 24), settings.noRepeatHours, { if (it == 0) "Выкл" else "$it ч" }) { v ->
                        onChange { it.copy(noRepeatHours = v) }
                    }
                    Text("Для «Продолжать похожими» и умного перемешивания", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Divider()
                SwitchRow("Продолжить альбом", "После альбома включается похожий альбом, а не случайные треки", settings.continueAlbum) { on ->
                    onChange { it.copy(continueAlbum = on) }
                }
            }

            } }
            if (page == null || pageOf("Вид медиатеки") == page) item(key = "s14") { Column {
            SectionLabel("Вид медиатеки")
            Card {
                SwitchRow("Нижняя панель", "Плавающая навигация внизу в стиле темы. Выкл — вкладки сверху", settings.bottomNav) { on ->
                    onChange { it.copy(bottomNav = on) }
                }
                Divider()
                Column(Modifier.padding(16.dp)) {
                    Text("Альбомы", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(AlbumLayout.entries, settings.albumLayout, { it.title }) { v -> onChange { it.copy(albumLayout = v) } }
                    Spacer(Modifier.height(12.dp))
                    Text("Список треков", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ChoiceChips(TrackDensity.entries, settings.trackDensity, { it.title }) { v -> onChange { it.copy(trackDensity = v) } }
                }
                Divider()
                SwitchRow("Исполнители кругами", "Сетка с круглыми обложками вместо списка", settings.artistCircles) { on ->
                    onChange { it.copy(artistCircles = on) }
                }
            }

            } }
            sections.forEachIndexed { xi, sec ->
                item(key = "x$xi") { androidx.compose.runtime.CompositionLocalProvider(LocalSettingsPage provides page) { Column { sec() } } }
            }
            if (page == null || pageOf("Анализ музыки") == page) item(key = "s15") { Column {
            SectionLabel("Анализ музыки")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        if (analysis.running) "Слушаю треки: ${analysis.done} из ${analysis.total}"
                        else "Разобрано $analyzedCount из $totalCount треков",
                        color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    val frac = if (analysis.running && analysis.total > 0) analysis.done.toFloat() / analysis.total
                    else if (totalCount > 0) analyzedCount.toFloat() / totalCount else 0f
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(t.line)) {
                        Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(ui.accent))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Плеер без звука «прослушивает» по 40 секунд из середины каждого трека и определяет энергию, темп и яркость. Из этого получаются настроения и умный подбор похожих.",
                        color = t.muted, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            if (analysis.running) "Остановить" else "Анализировать сейчас",
                            color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable(role = Role.Button) { if (analysis.running) onStopAnalysis() else onAnalyzeNow() }
                                .padding(vertical = 8.dp),
                        )
                        if (!analysis.running && analyzedCount > 0) {
                            Text(
                                "Заново",
                                color = t.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable(role = Role.Button, onClick = onResetAnalysis)
                                    .padding(vertical = 8.dp),
                            )
                        }
                    }
                }
                Divider()
                SwitchRow("В фоне при зарядке", "Само разбирает новые треки, пока телефон заряжается", settings.backgroundAnalysis) { on ->
                    onChange { it.copy(backgroundAnalysis = on) }
                }
            }

            } }
            if (page == null || pageOf("Медиатека") == page) item(key = "s16") { Column {
            SectionLabel("Медиатека")
            Card {
                SwitchRow("Продолжать похожими", "Когда очередь кончится", settings.autoContinue) { on ->
                    onChange { it.copy(autoContinue = on) }
                }
                Divider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(role = Role.Button, onClick = onRescan)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Пересканировать устройство", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            } }
            if (page == null || pageOf("Папки в медиатеке") == page) item(key = "s17") { Column {
            SectionLabel("Папки в медиатеке")
            Card {
                if (folders.isEmpty()) {
                    Text("Папки появятся после сканирования", color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                }
                folders.forEachIndexed { i, f ->
                    if (i > 0) Divider()
                    val included = f.path !in settings.excludedFolders
                    SwitchRow(f.name, "${f.path} · ${tracksWord(f.count)}", included) { on ->
                        onFolderExcluded(f.path, !on)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            // Номер сборки — чтобы сразу видеть, какая версия стоит на телефоне.
            val context = androidx.compose.ui.platform.LocalContext.current
            val version = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            }
            Text(
                "Glow $version",
                color = t.muted, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            } }
        }
        ColorPickerPanel(
            visible = pickerOpen,
            initial = settings.customAccent,
            onPick = { c -> onChange { it.copy(customAccent = c) } },
            onDismiss = { pickerOpen = false },
        )
    }
}

/** Ряд вариантов-«чипов» с прокруткой. */
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .height(36.dp)
                    .clip(shape)
                    .background(if (on) ui.accent else Color.Transparent)
                    .border(1.dp, if (on) ui.accent else t.line, shape)
                    .clickable(role = Role.RadioButton) { onSelect(o) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o),
                    color = if (on) (if (ui.accent.luminance() > 0.5f) Color.Black else Color.White) else t.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun AccentSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    val ui = LocalUi.current
    // Ползунок двигается по своему локальному значению — плавно, без ожидания сохранения настроек.
    // Наружу значение отдаём не чаще ~20 раз в секунду и обязательно — в конце движения.
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(value) }
    var lastSent by remember { mutableStateOf(0L) }
    val latest by rememberUpdatedState(onChange)
    if (!dragging && local != value) local = value
    Slider(
        value = local.coerceIn(range.start, range.endInclusive),
        onValueChange = { v ->
            dragging = true
            local = v
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastSent >= 50) { lastSent = now; latest(v) }
        },
        onValueChangeFinished = {
            latest(local)
            dragging = false
            onValueChangeFinished?.invoke()
        },
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = ui.accent,
            activeTrackColor = ui.accent,
            inactiveTrackColor = ui.t.line,
        ),
    )
}

@Composable
internal fun SectionLabel(text: String) {
    val t = LocalUi.current.t
    Spacer(Modifier.height(26.dp))
    Text(text.uppercase(), color = t.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.settingsSpot("= $text"))
    Spacer(Modifier.height(10.dp))
}

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = t.cardShape
    val mod = if (ui.style == AppStyle.GLASS) Modifier.depthLayer(shape, 2).glass(shape, 0.10f)
    else Modifier.depthLayer(shape, 2).clip(shape).background(t.surface).border(ui.traits.border.coerceAtLeast(1.dp), t.line, shape)
    Column(Modifier.fillMaxWidth().then(mod), content = content)
}

@Composable
internal fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalUi.current.t.line))
}

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalUi.current.t
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .settingsSpot(title)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            RowTitle(title)
            Text(subtitle, color = t.muted, fontSize = 12.sp)
        }
        GlowSwitch(checked, onChange)
    }
}

@Composable
private fun StyleCard(style: AppStyle, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(if (t.radius == 0.dp) 0.dp else 18.dp)
    Column(
        modifier
            .clip(shape)
            .background(t.surface)
            .border(2.dp, if (selected) ui.accent else t.line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StylePreview(style, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(if (style == AppStyle.SWISS) 2.dp else 12.dp)))
        FitText(style.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, modifier = Modifier.padding(start = 4.dp))
        FitText(style.subtitle, maxLines = 3, color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
    }
}

/** Готовые картинки превью: рисуются один раз в фоновом потоке, дальше только показываются. */
private val previewCache = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.graphics.ImageBitmap>()

/** Миниатюра стиля, нарисованная прямо в коде (в фоне — главный поток не занят). */
@Composable
private fun StylePreview(style: AppStyle, modifier: Modifier) {
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val key = "${style.name}:${box.width}:${box.height}"
    val img by androidx.compose.runtime.produceState(previewCache[key], key) {
        if (box.width == 0 || box.height == 0 || value != null) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            previewCache.getOrPut(key) {
                val bmp = androidx.compose.ui.graphics.ImageBitmap(box.width, box.height)
                androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
                    density, androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(bmp),
                    androidx.compose.ui.geometry.Size(box.width.toFloat(), box.height.toFloat()),
                ) { drawStylePreview(style) }
                bmp
            }
        }
    }
    Box(modifier.onSizeChanged { box = it }) {
        img?.let { androidx.compose.foundation.Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStylePreview(style: AppStyle) {
    run {
        val w = size.width
        val h = size.height
        fun glowDot(c: Color, cx: Float, cy: Float, r: Float, a: Float = 0.9f) =
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))

        if (style.minimal) {
            drawMinimalPreview(style, w, h)
            return@run
        }
        if (style.md3) {
            drawMd3Preview(style, w, h)
            return@run
        }
        if (style.night) {
            drawNightPreview(style, w, h)
            return@run
        }
        when (style) {
            AppStyle.AURA -> {
                drawRect(Color(0xFF0B0B0F))
                glowDot(Color(0xFF7C5CFF), w * 0.4f, h * 0.38f, w * 0.55f)
                drawRoundRect(
                    Brush.linearGradient(listOf(Color(0xFFB9A6FF), Color(0xFF2A1F55))),
                    Offset(w * 0.18f, h * 0.14f), Size(w * 0.44f, w * 0.44f), CornerRadius(12f),
                )
                drawRoundRect(Color(0xFFF4F4F6), Offset(w * 0.18f, h * 0.76f), Size(w * 0.4f, 8f), CornerRadius(4f))
            }
            AppStyle.DYNAMIC -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF5A2E1E), Color(0xFF1E0F0A))))
                glowDot(Color(0xFFFF7A59), w * 0.5f, h * 0.38f, w * 0.6f, 0.7f)
                drawRoundRect(
                    Brush.linearGradient(listOf(Color(0xFFFFC2A8), Color(0xFFB2401F))),
                    Offset(w * 0.25f, h * 0.12f), Size(w * 0.5f, w * 0.5f), CornerRadius(16f),
                )
                drawRoundRect(Color.White, Offset(w * 0.25f, h * 0.78f), Size(w * 0.5f, 8f), CornerRadius(4f))
            }
            AppStyle.PREMIUM -> {
                drawRect(Color(0xFF050505))
                drawRoundRect(Color(0xFF1A1A18), Offset(w * 0.12f, h * 0.12f), Size(w * 0.76f, w * 0.5f), CornerRadius(10f))
                drawRoundRect(Color(0xFFE2B857), Offset(w * 0.12f, h * 0.72f), Size(w * 0.3f, 8f), CornerRadius(4f))
                drawCircle(Color(0xFFE2B857), w * 0.11f, Offset(w * 0.76f, h * 0.8f))
            }
            AppStyle.LIGHT -> {
                drawRect(Color(0xFFF6F6F3))
                drawRoundRect(
                    Brush.linearGradient(listOf(Color(0xFFBFD0FF), Color(0xFF3F6BFF))),
                    Offset(w * 0.2f, h * 0.12f), Size(w * 0.6f, w * 0.48f), CornerRadius(14f),
                )
                drawRoundRect(Color(0xFF16161A), Offset(w * 0.2f, h * 0.72f), Size(w * 0.45f, 8f), CornerRadius(4f))
                drawRoundRect(Color(0xFFD6D6D0), Offset(w * 0.2f, h * 0.83f), Size(w * 0.3f, 6f), CornerRadius(3f))
            }
            AppStyle.SWISS -> {
                drawRect(Color(0xFF0E0E0E))
                drawRect(Color(0xFFF2F0EB), Offset(w * 0.08f, h * 0.08f), Size(w * 0.84f, 3f))
                drawRect(Color(0xFF3A3A37), Offset(w * 0.42f, h * 0.16f), Size(w * 0.5f, w * 0.5f))
                drawRect(Color(0xFFFF4A1C), Offset(w * 0.42f, h * 0.16f + w * 0.3f), Size(w * 0.2f, w * 0.2f))
                drawRect(Color(0xFFF2F0EB), Offset(w * 0.08f, h * 0.72f), Size(w * 0.7f, 12f))
                drawRect(Color(0xFFF2F0EB), Offset(w * 0.08f, h * 0.84f), Size(w * 0.5f, 12f))
            }
            AppStyle.HOLO -> {
                drawRect(Color(0xFF08070F))
                val holo = listOf(Color(0xFFFF9AD5), Color(0xFFA8C0FF), Color(0xFF8FFFF0), Color(0xFFFFF6A8), Color(0xFFFF9AD5))
                glowDot(Color(0xFFA8C0FF), w * 0.5f, h * 0.3f, w * 0.7f, 0.6f)
                drawRoundRect(Brush.sweepGradient(holo, Offset(w * 0.5f, h * 0.36f)), Offset(w * 0.2f, h * 0.1f), Size(w * 0.6f, w * 0.6f), CornerRadius(16f))
                drawRoundRect(Color(0xFF1A1636), Offset(w * 0.2f + 4f, h * 0.1f + 4f), Size(w * 0.6f - 8f, w * 0.6f - 8f), CornerRadius(13f))
                drawRoundRect(Brush.horizontalGradient(holo.take(3)), Offset(w * 0.18f, h * 0.82f), Size(w * 0.64f, 7f), CornerRadius(4f))
            }
            AppStyle.ORGANIC -> {
                drawRect(Color(0xFF13160F))
                glowDot(Color(0xFF7F9A6A), w * 0.25f, h * 0.3f, w * 0.6f, 0.6f)
                glowDot(Color(0xFFC98B6B), w * 0.85f, h * 0.75f, w * 0.5f, 0.45f)
                val blob = Path().apply {
                    val cx = w * 0.5f; val cy = h * 0.38f; val r = w * 0.3f
                    for (i in 0..60) {
                        val a = i / 60f * 6.2832f
                        val k = 1f + 0.08f * kotlin.math.sin(3f * a + 1f) + 0.05f * kotlin.math.sin(5f * a)
                        val x = cx + kotlin.math.cos(a) * r * k
                        val y = cy + kotlin.math.sin(a) * r * k
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(blob, Brush.linearGradient(listOf(Color(0xFFA8B89A), Color(0xFF2B3122))))
                drawRoundRect(Color(0xFFEFE7D6), Offset(w * 0.18f, h * 0.8f), Size(w * 0.5f, 8f), CornerRadius(4f))
            }
            AppStyle.IMMERSIVE -> {
                drawRect(Brush.verticalGradient(listOf(Color(0xFFF0A070), Color(0xFFE0703A), Color(0xFF2A120A), Color(0xFF120806))))
                drawRect(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xFF120806)))
                drawRoundRect(Color.White, Offset(w * 0.1f, h * 0.7f), Size(w * 0.7f, 12f), CornerRadius(6f))
                drawRoundRect(Color.White.copy(alpha = 0.6f), Offset(w * 0.1f, h * 0.8f), Size(w * 0.4f, 7f), CornerRadius(4f))
            }
            AppStyle.MATERIAL_GLASS -> {
                // Тональный фон Material You + тонированная стеклянная капсула и мини-плеер.
                drawRect(Color(0xFF15121C))
                glowDot(Color(0xFF9A6BFF), w * 0.5f, h * 0.3f, w * 0.65f, 0.55f)
                drawRoundRect(Color(0xFF241F30), Offset(w * 0.1f, h * 0.1f), Size(w * 0.36f, w * 0.36f), CornerRadius(14f))
                drawRoundRect(Color(0xFF241F30), Offset(w * 0.54f, h * 0.1f), Size(w * 0.36f, w * 0.36f), CornerRadius(14f))
                drawRoundRect(Color(0xFFF2ECFF), Offset(w * 0.1f, h * 0.46f), Size(w * 0.5f, 9f), CornerRadius(4f))
                drawRoundRect(Color(0x669A6BFF), Offset(w * 0.08f, h * 0.6f), Size(w * 0.84f, h * 0.14f), CornerRadius(20f))
                drawRoundRect(Color(0x33FFFFFF), Offset(w * 0.12f, h * 0.8f), Size(w * 0.76f, h * 0.12f), CornerRadius(30f))
                drawRoundRect(Color(0x66FFFFFF), Offset(w * 0.12f, h * 0.8f), Size(w * 0.76f, h * 0.12f), CornerRadius(30f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
            AppStyle.GLASS -> {
                drawRect(Color(0xFF07070B))
                glowDot(Color(0xFF5B7CFF), w * 0.1f, h * 0.1f, w * 0.8f)
                glowDot(Color(0xFFFF5B7C), w * 0.95f, h * 0.65f, w * 0.7f, 0.8f)
                drawRoundRect(Color.White.copy(alpha = 0.16f), Offset(w * 0.1f, h * 0.58f), Size(w * 0.8f, h * 0.32f), CornerRadius(18f))
                drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(w * 0.1f, h * 0.58f), Size(w * 0.8f, h * 0.32f), CornerRadius(18f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
            else -> Unit
        }
    }
}


/** Превью минималистичных стилей — набросок именно их экрана плеера. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMinimalPreview(style: AppStyle, w: Float, h: Float) {
    val tk = tokensFor(style, tokensFor(style, Color.Gray).defaultAccent)
    val ac = tk.defaultAccent
    val cover = Brush.linearGradient(listOf(Color(0xFFE76F51), Color(0xFF7B5CFF)))
    fun coverAt(x: Float, y: Float, cw: Float, ch: Float = cw, r: Float = 0f) =
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFFE76F51), Color(0xFF7B5CFF)), Offset(x, y), Offset(x + cw, y + ch)), Offset(x, y), Size(cw, ch), CornerRadius(r))
    fun bar(x: Float, y: Float, bw: Float, bh: Float, c: Color, r: Float = bh / 2) = drawRoundRect(c, Offset(x, y), Size(bw, bh), CornerRadius(r))
    fun stroke(x: Float, y: Float, bw: Float, bh: Float, c: Color, sw: Float = 1.5f, r: Float = 0f) =
        drawRoundRect(c, Offset(x, y), Size(bw, bh), CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
    drawRect(tk.bg)
    when (style) {
        AppStyle.MONO -> {
            drawRect(Color.Black); coverAt(w * 0.1f, h * 0.08f, w * 0.8f, h * 0.5f, 6f)
            bar(w * 0.1f, h * 0.65f, w * 0.5f, 8f, Color.White); bar(w * 0.1f, h * 0.73f, w * 0.3f, 5f, Color(0xFF8C8C8C))
            bar(w * 0.1f, h * 0.85f, w * 0.8f, 2f, Color(0xFF2A2A2A)); bar(w * 0.1f, h * 0.85f, w * 0.35f, 2f, Color.White)
        }
        AppStyle.NORDIC -> {
            coverAt(w * 0.2f, h * 0.06f, w * 0.6f, h * 0.42f, 18f)
            bar(w * 0.06f, h * 0.56f, w * 0.88f, h * 0.38f, tk.surface, 20f)
            bar(w * 0.14f, h * 0.62f, w * 0.45f, 7f, tk.text); bar(w * 0.14f, h * 0.74f, w * 0.72f, 5f, Color(0xFFB9CCC1))
            bar(w * 0.43f, h * 0.8f, w * 0.14f, h * 0.1f, Color(0xFFCFDCD3), 8f)
        }
        AppStyle.GALLERY -> {
            coverAt(0f, h * 0.1f, w, h * 0.56f)
            bar(w * 0.1f, h * 0.73f, w * 0.45f, 6f, tk.text); bar(w * 0.1f, h * 0.8f, w * 0.3f, 4f, tk.muted)
            bar(w * 0.1f, h * 0.88f, w * 0.8f, 1f, tk.text)
        }
        AppStyle.BRUTALIST -> {
            drawRect(Color(0xFF0A0A0A))
            bar(w * 0.06f, h * 0.06f, w * 0.88f, h * 0.12f, Color.White, 0f); bar(w * 0.06f, h * 0.2f, w * 0.7f, h * 0.12f, Color.White, 0f)
            bar(w * 0.06f, h * 0.34f, w * 0.88f, h * 0.07f, Color(0xFFFFE600), 0f)
            coverAt(w * 0.06f, h * 0.44f, w * 0.88f, h * 0.3f); stroke(w * 0.06f, h * 0.44f, w * 0.88f, h * 0.3f, Color.White, 3f)
            stroke(w * 0.06f, h * 0.8f, w * 0.25f, h * 0.13f, Color.White, 3f); bar(w * 0.34f, h * 0.8f, w * 0.32f, h * 0.13f, Color.White, 0f); stroke(w * 0.69f, h * 0.8f, w * 0.25f, h * 0.13f, Color.White, 3f)
        }
        AppStyle.MODULAR -> {
            val g = w * 0.03f
            coverAt(w * 0.08f, h * 0.08f, w * 0.54f, w * 0.54f * 0.78f, 8f)
            bar(w * 0.65f, h * 0.08f, w * 0.27f, h * 0.2f, tk.surface, 8f); bar(w * 0.65f, h * 0.31f, w * 0.27f, h * 0.17f, tk.surface, 8f)
            bar(w * 0.08f, h * 0.53f, w * 0.84f, h * 0.15f, tk.surface, 8f)
            for (i in 0 until 5) bar(w * 0.08f + i * (w * 0.84f + g) / 5, h * 0.72f, w * 0.84f / 5 - g, h * 0.14f, if (i == 2) tk.primaryButton else tk.surface, 8f)
        }
        AppStyle.CHAMPAGNE -> {
            drawCircle(Brush.radialGradient(listOf(Color(0x33D9C29A), Color.Transparent), Offset(w / 2, h * 0.3f), w * 0.6f), w * 0.6f, Offset(w / 2, h * 0.3f))
            drawCircle(ac, w * 0.24f, Offset(w / 2, h * 0.32f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f))
            drawCircle(cover, w * 0.21f, Offset(w / 2, h * 0.32f))
            bar(w * 0.3f, h * 0.64f, w * 0.4f, 6f, tk.text); bar(w * 0.38f, h * 0.71f, w * 0.24f, 4f, ac)
            listOf(0.3f, 0.5f, 0.7f).forEach { x -> drawCircle(ac, if (x == 0.5f) w * 0.07f else w * 0.05f, Offset(w * x, h * 0.86f), style = androidx.compose.ui.graphics.drawscope.Stroke(1f)) }
        }
        AppStyle.AERO -> {
            drawCircle(Brush.radialGradient(listOf(Color(0x557CC4FF), Color.Transparent), Offset(w * 0.85f, h * 0.1f), w * 0.6f), w * 0.6f, Offset(w * 0.85f, h * 0.1f))
            bar(w * 0.1f, h * 0.06f, w * 0.8f, h * 0.7f, Color(0x1ABFD9FF), 14f); stroke(w * 0.1f, h * 0.06f, w * 0.8f, h * 0.7f, Color(0x80EAF3FF), 1f, 14f)
            coverAt(w * 0.16f, h * 0.1f, w * 0.68f, h * 0.44f, 10f); bar(w * 0.16f, h * 0.6f, w * 0.4f, 5f, tk.text)
            drawCircle(Color(0xFF7CC4FF), w * 0.08f, Offset(w / 2, h * 0.87f))
        }
        AppStyle.DOT_MATRIX -> {
            var y = 4f; while (y < h) { var x = 4f; while (x < w) { drawCircle(Color.White.copy(alpha = 0.06f), 1f, Offset(x, y)); x += 8f }; y += 8f }
            for (i in 0 until 10) drawCircle(Color.White, 2.2f, Offset(w * 0.25f + i * w * 0.055f, h * 0.12f))
            val r = w * 0.22f
            for (i in 0 until 40) {
                val a = Math.toRadians(-90.0 + 9.0 * i)
                drawCircle(if (i < 16) Color.White else Color(0xFF2A2A2A), 1.8f, Offset(w / 2 + (kotlin.math.cos(a) * r).toFloat(), h * 0.45f + (kotlin.math.sin(a) * r).toFloat()))
            }
            drawCircle(cover, r - 8f, Offset(w / 2, h * 0.45f))
            for (i in 0 until 18) drawCircle(if (i < 7) ac else Color(0xFF2A2A2A), 2f, Offset(w * 0.1f + i * w * 0.047f, h * 0.86f))
        }
        else -> Unit
    }
}


/** Превью стилей Material 3: тональные поверхности, FAB, волна или «печенье». */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMd3Preview(style: AppStyle, w: Float, h: Float) {
    val ac = Color(0xFF9A6BFF)
    val tk = tokensFor(style, ac)
    drawRect(tk.bg)
    drawRect(Brush.verticalGradient(listOf(ac.copy(alpha = 0.16f), Color.Transparent), endY = h * 0.6f))
    val cover = Brush.linearGradient(listOf(Color(0xFFE76F51), Color(0xFF7B5CFF)), Offset(w * 0.15f, h * 0.06f), Offset(w * 0.85f, h * 0.5f))
    when (style) {
        AppStyle.EXPRESSIVE -> {
            val path = androidx.compose.ui.graphics.Path()
            val cx = w / 2; val cy = h * 0.3f; val r = w * 0.24f
            for (i in 0..120) {
                val a = 2 * Math.PI * i / 120
                val rr = r * (1 + 0.08 * kotlin.math.cos(9 * a))
                val x = (cx + rr * kotlin.math.cos(a)).toFloat(); val y = (cy + rr * kotlin.math.sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawCircle(tk.surface, w * 0.32f, Offset(cx, cy))
            drawPath(path, cover)
            drawRoundRect(tk.text, Offset(w * 0.1f, h * 0.62f), Size(w * 0.6f, 10f), CornerRadius(5f))
            drawRoundRect(tk.primaryButton, Offset(w * 0.34f, h * 0.78f), Size(w * 0.32f, h * 0.14f), CornerRadius(14f))
        }
        AppStyle.TONAL_CARDS -> {
            drawRoundRect(tk.surface, Offset(w * 0.06f, h * 0.05f), Size(w * 0.88f, h * 0.42f), CornerRadius(16f))
            drawRoundRect(cover, Offset(w * 0.3f, h * 0.08f), Size(w * 0.4f, h * 0.36f), CornerRadius(12f))
            drawRoundRect(lerp(tk.surface, ac, 0.1f), Offset(w * 0.06f, h * 0.5f), Size(w * 0.88f, h * 0.18f), CornerRadius(16f))
            drawRoundRect(lerp(tk.surfaceStrong, ac, 0.16f), Offset(w * 0.06f, h * 0.71f), Size(w * 0.88f, h * 0.12f), CornerRadius(16f))
            drawRoundRect(tk.primaryButton, Offset(w * 0.42f, h * 0.73f), Size(w * 0.16f, h * 0.08f), CornerRadius(8f))
            drawRoundRect(lerp(tk.surface, ac, 0.1f), Offset(w * 0.06f, h * 0.86f), Size(w * 0.52f, h * 0.1f), CornerRadius(14f))
            drawRoundRect(lerp(tk.surfaceStrong, ac, 0.16f), Offset(w * 0.62f, h * 0.86f), Size(w * 0.32f, h * 0.1f), CornerRadius(14f))
        }
        else -> {
            drawRoundRect(cover, Offset(w * 0.15f, h * 0.06f), Size(w * 0.7f, h * 0.44f), CornerRadius(16f))
            drawRoundRect(tk.text, Offset(w * 0.1f, h * 0.56f), Size(w * 0.55f, 9f), CornerRadius(4f))
            drawRoundRect(tk.muted, Offset(w * 0.1f, h * 0.63f), Size(w * 0.35f, 6f), CornerRadius(3f))
            if (style == AppStyle.WAVY) {
                val path = androidx.compose.ui.graphics.Path()
                var x = w * 0.1f
                path.moveTo(x, h * 0.73f)
                while (x < w * 0.55f) { x += 2f; path.lineTo(x, h * 0.73f + 4f * kotlin.math.sin((x / 12f).toDouble()).toFloat()) }
                drawPath(path, tk.primaryButton, style = androidx.compose.ui.graphics.drawscope.Stroke(3f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawLine(lerp(tk.surface, tk.primaryButton, 0.3f), Offset(w * 0.58f, h * 0.73f), Offset(w * 0.9f, h * 0.73f), 3f)
            } else {
                drawRoundRect(tk.primaryButton, Offset(w * 0.1f, h * 0.71f), Size(w * 0.42f, 7f), CornerRadius(4f))
                drawRoundRect(lerp(tk.surface, tk.primaryButton, 0.25f), Offset(w * 0.56f, h * 0.71f), Size(w * 0.34f, 7f), CornerRadius(4f))
            }
            drawCircle(tk.surface, w * 0.07f, Offset(w * 0.25f, h * 0.87f))
            drawRoundRect(tk.primaryButton, Offset(w * 0.38f, h * 0.8f), Size(w * 0.24f, h * 0.14f), CornerRadius(12f))
            drawCircle(tk.surface, w * 0.07f, Offset(w * 0.75f, h * 0.87f))
        }
    }
}


/** Превью ночных стилей. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNightPreview(style: AppStyle, w: Float, h: Float) {
    val bg = when (style) {
        AppStyle.KITTY -> Color(0xFF2A1F48)
        AppStyle.FAIRY_TALE -> Color(0xFF15112A)
        else -> Color(0xFF1C1733)
    }
    val lav = Color(0xFFA891E6)
    val moon = Color(0xFFD9CCFF)
    val dark = Color(0xFF0F0B1E)
    drawRect(Brush.verticalGradient(listOf(Color(0xFF2B2350), bg)))
    listOf(0.15f to 0.12f, 0.8f to 0.08f, 0.62f to 0.3f, 0.3f to 0.4f, 0.9f to 0.45f).forEach { (x, y) ->
        drawSparkle(Offset(w * x, h * y), w * 0.03f, moon.copy(alpha = 0.8f))
    }
    when (style) {
        AppStyle.MOON_CAT -> {
            drawMoon(Offset(w * 0.4f, h * 0.24f), w * 0.15f, moon)
            drawCloud(Offset(w * 0.2f, h * 0.5f), w * 0.5f, Color(0x55463A7A))
            drawCloud(Offset(w * 0.85f, h * 0.45f), w * 0.45f, Color(0x55463A7A))
            drawHill(h * 0.58f, Color(0xFF241D42))
            drawSleepingCat(w * 0.64f, h * 0.6f, w * 0.42f, dark, eye = moon.copy(alpha = 0.6f))
        }
        AppStyle.FAIRY_TALE -> {
            val l = w * 0.18f; val top = h * 0.1f; val s = w * 0.64f
            drawRoundRect(Color(0xFF2A2250), Offset(l, top), Size(s, s), CornerRadius(10f))
            drawMoon(Offset(l + s * 0.6f, top + s * 0.3f), s * 0.14f, moon)
            drawCastle(l + s * 0.62f, top + s * 0.92f, s * 0.42f, dark, Color(0xFFFFC6A8))
            drawSleepingCat(l + s * 0.42f, top + s * 0.96f, s * 0.42f, dark)
            drawRoundRect(lav.copy(alpha = 0.6f), Offset(l, top), Size(s, s), CornerRadius(10f), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            drawRect(lav.copy(alpha = 0.45f), Offset(l, top), Size(s * 0.18f, s))
        }
        AppStyle.KITTY -> {
            val l = w * 0.16f; val top = h * 0.14f; val s = w * 0.68f
            val ears = Path().apply {
                moveTo(l + s * 0.1f, top + 2f); lineTo(l + s * 0.18f, top - s * 0.14f); lineTo(l + s * 0.32f, top + 2f); close()
                moveTo(l + s * 0.68f, top + 2f); lineTo(l + s * 0.82f, top - s * 0.14f); lineTo(l + s * 0.9f, top + 2f); close()
            }
            drawPath(ears, lav.copy(alpha = 0.7f))
            drawRoundRect(lav.copy(alpha = 0.35f), Offset(l, top), Size(s, s * 0.9f), CornerRadius(14f))
            drawMoon(Offset(l + s * 0.65f, top + s * 0.28f), s * 0.12f, moon)
            drawSleepingCat(l + s * 0.55f, top + s * 0.8f, s * 0.5f, dark, eye = moon.copy(alpha = 0.6f))
            drawPaw(Offset(w * 0.18f, h * 0.9f), w * 0.06f, lav.copy(alpha = 0.6f))
        }
        else -> {
            drawMoon(Offset(w * 0.3f, h * 0.22f), w * 0.13f, moon)
            drawCloud(Offset(w * 0.7f, h * 0.42f), w * 0.5f, Color(0x55463A7A))
            drawCastle(w * 0.6f, h * 0.72f, w * 0.6f, dark, Color(0xFFFFC6A8))
            drawHill(h * 0.7f, Color(0xFF221B3E), 0.03f)
        }
    }
    drawRoundRect(lav, Offset(w * 0.2f, h * 0.82f), Size(w * 0.6f, 6f), CornerRadius(3f))
    drawCircle(lav, w * 0.045f, Offset(w * 0.5f, h * 0.82f + 3f))
}
