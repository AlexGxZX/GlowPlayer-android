package com.glow.player.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AppSettings
import com.glow.player.data.Diag
import com.glow.player.data.TagWriter
import com.glow.player.data.Track
import com.glow.player.playback.AudioFx

/* ======================================================================
 * Теги сразу у многих треков
 * ====================================================================== */

@Composable
fun BatchTagPanel(vm: MainViewModel, tracks: List<Track>, visible: Boolean, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    // Если у всех треков поле одинаковое — подставляем его, иначе оставляем пустым («не менять»).
    fun common(f: (Track) -> String) = tracks.map(f).distinct().singleOrNull().orEmpty()
    var artist by remember(tracks) { mutableStateOf(common { it.artist }) }
    var album by remember(tracks) { mutableStateOf(common { it.album }) }
    var albumArtist by remember(tracks) { mutableStateOf(common { it.albumArtist }) }
    var genre by remember(tracks) { mutableStateOf(common { it.genre }) }
    var year by remember(tracks) { mutableStateOf(common { if (it.year > 0) it.year.toString() else "" }) }
    var cover by remember(tracks) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) cover = uri }
    BottomPanel(visible, onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Теги: ${tracksWord(tracks.size)}", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Пустое поле — не менять. Название у каждого трека остаётся своим.", color = t.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            ToolField("Исполнитель", artist) { artist = it }
            ToolField("Альбом", album) { album = it }
            ToolField("Исполнитель альбома", albumArtist) { albumArtist = it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { ToolField("Жанр", genre) { genre = it } }
                Box(Modifier.weight(0.6f)) { ToolField("Год", year) { year = it.filter(Char::isDigit).take(4) } }
            }
            Text(
                if (cover == null) "+ Обложка в файлы" else "✓ Обложка выбрана — нажми, чтобы сменить",
                color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(6.dp),
            )
            Spacer(Modifier.height(6.dp))
            BigButton("Записать в ${tracksWord(tracks.size)}", Icons.Rounded.Check, primary = true, modifier = Modifier.fillMaxWidth()) {
                vm.writeTags(tracks, TagWriter.Fields("", artist, album, genre, albumArtist, year), batch = true, cover = cover)
                onDismiss()
            }
            Text("Android один раз спросит разрешение на изменение файлов.", color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 8.dp))
        }
    }
}

@Composable
private fun ToolField(label: String, value: String, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, color = t.muted, fontSize = 11.sp)
        Box(
            Modifier.fillMaxWidth().height(42.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text("не менять", color = t.muted.copy(alpha = 0.6f), fontSize = 14.sp)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = TextStyle(color = t.text, fontSize = 15.sp), cursorBrush = SolidColor(ui.accent), modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/* ======================================================================
 * Дубликаты
 * ====================================================================== */

@Composable
fun DuplicatesScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    var groups by remember { mutableStateOf<List<List<Track>>?>(null) }
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val playCounts by vm.playCounts.collectAsStateWithLifecycle()
    LaunchedEffect(tracks) { groups = vm.findDuplicates() }
    // Какую копию оставить в каждой группе (по умолчанию — лучшую: больше файл, чаще слушали).
    val keep = remember { mutableStateMapOf<Int, Long>() }
    Box(Modifier.fillMaxSize().background(t.bg)) {
        AmbientBackdrop(ui.accent, ui.glow * 0.4f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Дубликаты", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (val g = groups) {
                        null -> "Ищу…"
                        else -> if (g.isEmpty()) "Одинаковых треков нет." else "Групп: ${g.size}. Отметь копию, которую оставить, — остальные удалятся с телефона. Плейлисты, история и оценки перейдут на оставленную."
                    },
                    color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
            }
            val g = groups.orEmpty()
            g.forEachIndexed { gi, group ->
                item(key = "g$gi") {
                    val best = group.maxWith(compareBy<Track>({ playCounts[it.id] ?: 0 }, { it.sizeBytes }))
                    val chosen = keep[gi] ?: best.id
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(t.radius)).background(t.surface).padding(10.dp)) {
                        Text("${group.first().artist} — ${group.first().title}", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        group.forEach { tr ->
                            val on = tr.id == chosen
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { keep[gi] = tr.id }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(22.dp).clip(RoundedCornerShape(11.dp)).background(if (on) ui.accent else Color.Transparent).border(1.5.dp, if (on) ui.accent else t.muted, RoundedCornerShape(11.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { if (on) Icon(Icons.Rounded.Check, null, tint = t.onPrimaryButton, modifier = Modifier.size(14.dp)) }
                                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                    Text(tr.fileName.ifBlank { tr.title }, color = t.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${tr.folderPath} · ${tr.mime.substringAfter('/')} · ${"%.1f".format(tr.sizeBytes / 1_048_576.0)} МБ · ${formatTime(tr.durationMs)} · слушал ${playCounts[tr.id] ?: 0}",
                                        color = t.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (g.isNotEmpty()) item {
                Spacer(Modifier.height(12.dp))
                BigButton("Удалить лишние копии", Icons.Rounded.Delete, primary = true, modifier = Modifier.fillMaxWidth()) {
                    val remove = ArrayList<Track>()
                    val remap = HashMap<Long, Long>()
                    g.forEachIndexed { gi, group ->
                        val best = group.maxWith(compareBy<Track>({ playCounts[it.id] ?: 0 }, { it.sizeBytes }))
                        val k = keep[gi] ?: best.id
                        group.filter { it.id != k }.forEach { remove += it; remap[it.id] = k }
                    }
                    vm.deleteFiles(remove, remap)
                }
                Text("Android покажет, какие файлы удаляются, и попросит подтвердить.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/* ======================================================================
 * Настройки: сеть, звук, журнал, обновления
 * ====================================================================== */

@Composable
fun ToolsSettings(vm: MainViewModel, settings: AppSettings, onOpenSync: () -> Unit = {}, onOpenDuplicates: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val lan by vm.lanSync.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val bitInfo by AudioFx.bitPerfectInfo.collectAsStateWithLifecycle()
    val look = settings.look

    if (showSection("Синхронизация по Wi-Fi")) {
        SectionLabel("Синхронизация по Wi-Fi")
        Card {
            LinkRow("ПК ↔ телефон", "Общий список треков с ПК и телефона: что где лежит, скачать или удалить. Нужен Glow для ПК 1.15+", onOpenSync)
            Divider()
            SwitchRow(
                "Разрешить Glow на ПК подключаться",
                "Работает, пока включено и телефон с ПК в одной сети. Glow на ПК найдёт телефон сам или по адресу",
                lan,
            ) { vm.setLanSync(it) }
            if (lan) {
                Column(Modifier.padding(16.dp)) {
                    Text("Адрес: ${vm.lanServer.address() ?: "нет сети Wi-Fi"}", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Код: ${vm.lanServer.code}", color = ui.accentText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Введи код в Glow на ПК. Данные сливаются так же, как через файл: ничего не удаляется.", color = t.muted, fontSize = 12.sp)
                }
            }
        }

    }
    if (showSection("Звук на USB-ЦАП")) {
        SectionLabel("Звук на USB-ЦАП")
        Card {
            SwitchRow(
                "Bit-perfect",
                if (android.os.Build.VERSION.SDK_INT >= 34) "Звук идёт на ЦАП без пересчёта частоты. Эквалайзер, громкость и скорость в этом режиме не действуют"
                else "Нужен Android 14 или новее",
                look.bitPerfect,
            ) { on -> vm.updateLook { it.copy(bitPerfect = on) } }
            if (look.bitPerfect) Text(
                bitInfo ?: "Подключи USB-ЦАП",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

    }
    if (showSection("Медиатека: инструменты")) {
        SectionLabel("Медиатека: инструменты")
        Card {
            LinkRow("Найти дубликаты", "Одинаковые треки в разных файлах — оставить лучшую копию", onOpenDuplicates)
            Text(
                "Через FFmpeg теперь играют AC3, E-AC3, DTS и TrueHD (например, в MKA/MP4). APE, WMA и DSD плеер Android не умеет даже открыть — такие файлы лучше один раз перевести во FLAC.",
                color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
            )
        }

    }
    if (showSection("Журнал ошибок")) {
        SectionLabel("Журнал ошибок")
        Card {
            LinkRow(
                "Отправить журнал",
                "Падения (${Diag.crashCount()}), подвисания и ошибки — файлом. Хранится только на телефоне, пока ты сам не отправишь",
            ) {
                Diag.share(
                    context,
                    "Настройки: стиль ${settings.style.name}, треков ${vm.tracks.value.size}, " +
                        "минимал=${settings.minimalMode}, движение=${settings.coverMotion.name}, " +
                        "анимации=${settings.animations}, свой экран=${look.customPlayer}",
                )
            }
            Divider()
            LinkRow("Очистить журнал", null) { Diag.clear() }
        }

    }
    if (showSection("Обновления")) {
        SectionLabel("Обновления")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Сейчас: ${vm.appVersion}", color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier.fillMaxWidth().height(42.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (look.updateRepo.isEmpty()) Text("владелец/репозиторий на GitHub", color = t.muted, fontSize = 14.sp)
                    BasicTextField(
                        look.updateRepo, { v -> vm.updateLook { it.copy(updateRepo = v.trim().take(100)) } }, singleLine = true,
                        textStyle = TextStyle(color = t.text, fontSize = 15.sp), cursorBrush = SolidColor(ui.accent), modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Glow проверяет раз в 3 дня последний релиз на GitHub. Скачивать и ставить — только по твоему нажатию.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            update?.let { u ->
                Divider()
                LinkRow("Доступна версия ${u.version}", "Что нового и установка", vm::showUpdate)
            }
            Divider()
            LinkRow("Проверить сейчас", null) { vm.checkUpdates(manual = true) }
        }
    }
}


/**
 * 1.11: окно обновления. Показывает «что нового» во всех версиях новее установленной
 * (если пропущено несколько), затем кнопку скачать APK. Ставит Android — по нажатию пользователя.
 */
@Composable
fun UpdatePanel(vm: com.glow.player.MainViewModel) {
    val ui = LocalUi.current
    val t = ui.t
    val update by vm.update.collectAsStateWithLifecycle()
    val dismissed by vm.updateDismissed.collectAsStateWithLifecycle()
    val progress by vm.apkProgress.collectAsStateWithLifecycle()
    val ready by vm.apkReady.collectAsStateWithLifecycle()
    val u = update
    BottomPanel(visible = u != null && !dismissed, onDismiss = vm::dismissUpdate) {
        if (u == null) return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Доступна версия ${u.version}", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("Сейчас: ${vm.appVersion}", color = t.muted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                val entries = u.entries.ifEmpty { listOf(u.version to u.notes.ifBlank { "Без описания" }) }
                entries.forEach { (v, body) ->
                    if (entries.size > 1) Text("Версия $v", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    ReleaseNotes(body)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Позже", Icons.Rounded.Close, primary = false, modifier = Modifier.weight(1f)) { vm.dismissUpdate() }
                // 1.14.1: качаем внутри Glow и открываем установщик Android.
                val label = when {
                    u.apk == null -> "Открыть"
                    progress != null -> if (progress!! < 0f) "Скачиваю…" else "Скачано ${(progress!! * 100).toInt()}%"
                    ready?.name == "Glow-${u.version}.apk" -> "Установить"
                    else -> "Скачать"
                }
                BigButton(label, Icons.Rounded.Download, primary = true, modifier = Modifier.weight(1f)) {
                    if (u.apk == null) { vm.dismissUpdate(); vm.openUpdate() } else if (progress == null) vm.downloadUpdate()
                }
            }
            if (progress != null) {
                Spacer(Modifier.height(10.dp))
                if (progress!! < 0f) androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ui.accent)
                else androidx.compose.material3.LinearProgressIndicator(progress = { progress!! }, modifier = Modifier.fillMaxWidth(), color = ui.accent)
            }
            if (u.apk == null) Text("К этому выпуску не приложен APK — откроется страница релиза.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Простой Markdown релиза: заголовки, пункты списка, без ** и `. */
@Composable
private fun ReleaseNotes(md: String) {
    val ui = LocalUi.current
    val t = ui.t
    md.replace("\r", "").lines().map { it.trimEnd() }.filter { it.isNotBlank() }.forEach { raw ->
        val clean = { s: String -> s.replace("**", "").replace("`", "").replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1") }
        when {
            raw.startsWith("#") -> Text(clean(raw.trimStart('#', ' ')), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            raw.trimStart().startsWith("- ") || raw.trimStart().startsWith("* ") -> Row(Modifier.padding(vertical = 2.dp)) {
                Text("•", color = ui.accentText, fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
                Text(clean(raw.trimStart().drop(2)), color = t.text, fontSize = 14.sp)
            }
            else -> Text(clean(raw), color = t.text, fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}
