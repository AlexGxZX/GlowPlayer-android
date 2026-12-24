package com.glow.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AppStyle
import com.glow.player.data.SyncItem
import com.glow.player.data.Where
import com.glow.player.net.PcBackup
import com.glow.player.net.SyncJob
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/** Фильтр списка на экране синхронизации. */
private enum class SyncFilter(val label: String) { ALL("Все"), PHONE("Только тут"), PC("Только на ПК"), BOTH("На обоих") }

/**
 * Синхронизация 2.0 — упрощённый экран телефона. Полное управление обеими медиатеками — на ПК.
 * Общий список ПК + телефон с пометкой «где лежит»; пользователь сам выбирает, что куда скачать или удалить.
 */
@Composable
fun SyncScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val peer by vm.glowSync.peer.collectAsStateWithLifecycle()
    val status by vm.glowSync.status.collectAsStateWithLifecycle()
    val merged by vm.syncItems.collectAsStateWithLifecycle()
    val jobs by vm.glowSync.jobs.collectAsStateWithLifecycle()
    val dataBusy by vm.syncDataBusy.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val backups by vm.pcBackups.collectAsStateWithLifecycle()
    val restoreOffer by vm.restoreOffer.collectAsStateWithLifecycle()
    val backupBusy by vm.backupBusy.collectAsStateWithLifecycle()
    var restorePick by remember { mutableStateOf<PcBackup?>(null) }
    var showBackups by remember { mutableStateOf(false) }
    LaunchedEffect(peer, status.online) { if (peer != null && status.online == true) vm.loadPcBackups() }

    // Сервер открывается при входе и остаётся открытым, пока жив Glow: ПК может управлять и дальше.
    DisposableEffect(Unit) {
        vm.syncOpen()
        onDispose { }
    }

    // Android 8–9: для записи в Music/Glow нужно обычное разрешение на память.
    val storagePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) storagePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { res ->
        res.contents?.let { vm.syncPair(it) }
    }
    fun startScan() {
        scan.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Наведи камеру на QR-код в Glow на ПК")
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }

    var linkDialog by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(SyncFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    val all = merged.orEmpty()
    val shown = remember(all, filter, query) {
        val q = query.trim().lowercase()
        all.filter { i ->
            (filter == SyncFilter.ALL || (filter == SyncFilter.PHONE && i.where == Where.PHONE) ||
                (filter == SyncFilter.PC && i.where == Where.PC) || (filter == SyncFilter.BOTH && i.where == Where.BOTH)) &&
                (q.isEmpty() || i.title.lowercase().contains(q) || i.artist.lowercase().contains(q) || i.album.lowercase().contains(q))
        }
    }
    val picked = remember(all, selected) { all.filter { it.uid() in selected } }
    val toPhone = picked.count { it.where == Where.PC }
    val toPc = picked.count { it.where == Where.PHONE }

    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (picked.isNotEmpty()) 120.dp else 24.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("ПК ↔ телефон", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    if (peer != null) RoundIconButton(Icons.Rounded.Refresh, "Обновить", vm::syncRefresh, background = t.surface)
                }
                Spacer(Modifier.height(14.dp))
                if (peer == null) {
                    PairCard(onScan = ::startScan, onLink = { linkDialog = true })
                } else {
                    PeerCard(
                        name = status.pcName.ifBlank { peer?.name.orEmpty() },
                        online = status.online,
                        busy = status.busy,
                        error = status.error,
                        free = status.free,
                        onScan = ::startScan,
                        onForget = { selected = emptySet(); vm.syncForget() },
                        dataBusy = dataBusy,
                        onData = vm::syncExchangeData,
                    )
                }
            }
            if (peer != null) item {
                Spacer(Modifier.height(12.dp))
                BackupCard(
                    autoSync = settings.look.autoSync,
                    onAutoSync = { on -> vm.updateLook { it.copy(autoSync = on) } },
                    backups = backups,
                    online = status.online == true,
                    busy = backupBusy,
                    onSend = { vm.sendBackupToPc() },
                    onRestore = { showBackups = true },
                )
            }
            if (jobs.isNotEmpty()) item { JobsCard(jobs, onCancel = vm.glowSync::cancel, onClear = vm.glowSync::clearDone) }
            if (peer != null && merged != null) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SyncFilter.entries.forEach { f ->
                            val n = when (f) {
                                SyncFilter.ALL -> all.size
                                SyncFilter.PHONE -> all.count { it.where == Where.PHONE }
                                SyncFilter.PC -> all.count { it.where == Where.PC }
                                SyncFilter.BOTH -> all.count { it.where == Where.BOTH }
                            }
                            Chip("${f.label} · $n", filter == f) { filter = f }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SearchField(query) { query = it }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (selected.isEmpty()) "Отметь треки, чтобы скачать или удалить" else "Выбрано: ${picked.size}",
                            color = t.muted, fontSize = 12.sp, modifier = Modifier.weight(1f),
                        )
                        val allShown = shown.isNotEmpty() && shown.all { it.uid() in selected }
                        Text(
                            if (allShown) "Снять" else "Выбрать все",
                            color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                selected = if (allShown) selected - shown.map { it.uid() }.toSet() else selected + shown.map { it.uid() }
                            }.padding(6.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
                items(shown, key = { it.uid() }) { i ->
                    SyncRow(i, i.uid() in selected) {
                        val k = i.uid()
                        selected = if (k in selected) selected - k else selected + k
                    }
                }
                if (shown.isEmpty()) item {
                    Text("Ничего не найдено.", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
                }
            }
        }

        if (picked.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp)
                    .clip(t.cardShape).background(t.surfaceStrong).border(1.dp, t.line, t.cardShape).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (toPhone > 0) BarButton("На телефон · $toPhone", primary = true, modifier = Modifier.weight(1f)) {
                    vm.syncFetch(picked); selected = emptySet()
                }
                if (toPc > 0) BarButton("На ПК · $toPc", primary = toPhone == 0, modifier = Modifier.weight(1f)) {
                    vm.syncSend(picked); selected = emptySet()
                }
                BarButton("Удалить", modifier = Modifier.weight(if (toPhone > 0 && toPc > 0) 0.8f else 1f)) { confirmDelete = true }
            }
        }

        // Чистый телефон, а на ПК есть копия — предложить восстановиться.
        RestorePanel(
            offer = restoreOffer,
            busy = backupBusy,
            onRestore = { b -> vm.restoreFromPc(b) },
            onOther = { vm.dismissRestore(); showBackups = true },
            onDismiss = vm::dismissRestore,
        )
        BackupListPanel(
            visible = showBackups,
            list = backups.orEmpty(),
            onPick = { showBackups = false; restorePick = it },
            onDismiss = { showBackups = false },
        )
        ConfirmRestorePanel(restorePick, onConfirm = { b -> restorePick = null; vm.restoreFromPc(b) }, onDismiss = { restorePick = null })
        LinkPanel(linkDialog, onDismiss = { linkDialog = false }) { link -> if (vm.syncPair(link)) linkDialog = false }
        DeleteWherePanel(
            visible = confirmDelete,
            onPhone = picked.count { it.phone != null },
            onPc = picked.count { it.pc != null },
            onDismiss = { confirmDelete = false },
            onDeletePhone = { vm.syncDeleteOnPhone(picked); selected = emptySet(); confirmDelete = false },
            onDeletePc = { vm.syncDeleteOnPc(picked); selected = emptySet(); confirmDelete = false },
        )
    }
}

private fun SyncItem.uid(): String = "${pc?.id.orEmpty()}|${phone?.id.orEmpty()}"

@Composable
private fun PairCard(onScan: () -> Unit, onLink: () -> Unit) {
    val t = LocalUi.current.t
    Card {
        Column(Modifier.padding(16.dp)) {
            Text("Подключи Glow на ПК", color = t.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "На ПК открой «Синхронизация» и включи её. Появится QR-код — отсканируй его. " +
                    "Телефон и ПК должны быть в одной сети Wi-Fi. Интернет не нужен, ничего не копируется само.",
                color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(14.dp))
            BarButton("Сканировать QR-код", primary = true, onClick = onScan)
            Spacer(Modifier.height(8.dp))
            BarButton("Вставить ссылку", onClick = onLink)
        }
    }
}

@Composable
private fun PeerCard(
    name: String,
    online: Boolean?,
    busy: Boolean,
    error: String,
    free: Long?,
    onScan: () -> Unit,
    onForget: () -> Unit,
    dataBusy: Boolean,
    onData: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    Card {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when { busy -> t.muted; online == true -> Color(0xFF4CD964); online == false -> Color(0xFFFF5A5A); else -> t.muted }
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = t.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            busy -> "Подключаюсь…"
                            online == true -> "На связи" + (free?.let { " · свободно на ПК ${sizeText(it)}" } ?: "")
                            online == false -> "Не отвечает: $error"
                            else -> "Подключаюсь…"
                        },
                        color = t.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (online == false) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Проверь, что синхронизация на ПК включена и оба устройства в одной сети. Если ПК «забыл» телефон, отсканируй QR заново.",
                    color = t.muted, fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
            if (online == true) {
                Spacer(Modifier.height(12.dp))
                BarButton(if (dataBusy) "Обмен…" else "История и плейлисты", primary = true) { if (!dataBusy) onData() }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Обменяться историей, оценками, избранным и плейлистами для треков, которые есть на обоих. Ничего не удаляется.",
                    color = t.muted, fontSize = 11.sp, lineHeight = 15.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BarButton("Новый QR", modifier = Modifier.weight(1f), onClick = onScan)
                BarButton("Забыть ПК", modifier = Modifier.weight(1f), onClick = onForget)
            }
            Spacer(Modifier.height(8.dp))
            Text("Скачанное с ПК лежит в Music/Glow/Исполнитель/Альбом.", color = t.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun JobsCard(jobs: List<SyncJob>, onCancel: () -> Unit, onClear: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val active = jobs.count { it.state == "wait" || it.state == "run" }
    val ok = jobs.count { it.state == "ok" || it.state == "skip" }
    val failed = jobs.count { it.state == "err" }
    Spacer(Modifier.height(12.dp))
    Card {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (active > 0) "Передача: осталось $active" else "Передача закончена",
                    color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                Text(
                    if (active > 0) "Отменить" else "Очистить",
                    color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { if (active > 0) onCancel() else onClear() }.padding(6.dp),
                )
            }
            Text("Готово: $ok" + if (failed > 0) " · ошибок: $failed" else "", color = t.muted, fontSize = 12.sp)
            jobs.firstOrNull { it.state == "run" }?.let { j ->
                Spacer(Modifier.height(8.dp))
                Text((if (j.kind == "fetch") "↓ " else "↑ ") + j.title, color = t.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                val p = if (j.size > 0) (j.done.toFloat() / j.size).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(t.line)) {
                    Box(Modifier.fillMaxWidth(p).height(4.dp).background(ui.accent))
                }
            }
            jobs.filter { it.state == "err" }.take(3).forEach { j ->
                Text("${j.title}: ${j.error}", color = Color(0xFFFF7A7A), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun SyncRow(i: SyncItem, checked: Boolean, onToggle: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox, onClick = onToggle).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(6.dp))
                .background(if (checked) ui.accent else Color.Transparent)
                .border(1.5.dp, if (checked) ui.accent else t.muted, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(i.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(i.artist, i.format, sizeText(i.size)).filter { it.isNotBlank() }.joinToString(" · "),
                color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        val (label, strong) = when (i.where) { Where.BOTH -> "ПК + тел." to true; Where.PC -> "ПК" to false; Where.PHONE -> "Телефон" to false }
        Text(
            label,
            color = if (strong) ui.accentText else t.muted,
            fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.surface).border(1.dp, if (strong) ui.accent else t.line, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(50)
    Text(
        text,
        color = if (on) t.onPrimaryButton else t.text,
        fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(shape).background(if (on) t.primaryButton else t.surface).border(1.dp, if (on) t.primaryButton else t.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text("Поиск по названию, исполнителю, альбому", color = t.muted, fontSize = 14.sp)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(80)) },
            singleLine = true,
            textStyle = TextStyle(color = t.text, fontSize = 14.sp),
            cursorBrush = SolidColor(ui.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BarButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val t = LocalUi.current.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(
        modifier.height(46.dp).clip(shape)
            .background(if (primary) t.primaryButton else t.surface)
            .border(1.dp, if (primary) t.primaryButton else t.line, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) t.onPrimaryButton else t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LinkPanel(visible: Boolean, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    BottomPanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Ссылка с ПК", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text("На ПК нажми «Скопировать ссылку», перешли её себе и вставь сюда. Она начинается с glow://pair", color = t.muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            SearchFieldPlain(text) { text = it }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BarButton("Вставить", modifier = Modifier.weight(1f)) { text = clipboard.getText()?.text.orEmpty().trim() }
                BarButton("Подключить", primary = true, modifier = Modifier.weight(1f)) { onSubmit(text) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SearchFieldPlain(value: String, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text("glow://pair?…", color = t.muted, fontSize = 14.sp)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(400)) },
            singleLine = true,
            textStyle = TextStyle(color = t.text, fontSize = 14.sp),
            cursorBrush = SolidColor(ui.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DeleteWherePanel(
    visible: Boolean,
    onPhone: Int,
    onPc: Int,
    onDismiss: () -> Unit,
    onDeletePhone: () -> Unit,
    onDeletePc: () -> Unit,
) {
    val t = LocalUi.current.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    BottomPanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Где удалить?", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "С телефона — насовсем, Android попросит подтвердить. На ПК файлы уйдут в корзину Windows.",
                color = t.muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))
            if (onPhone > 0) {
                Box(
                    Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Color(0xFFD32F2F)).clickable(role = Role.Button, onClick = onDeletePhone),
                    contentAlignment = Alignment.Center,
                ) { Text("С телефона · $onPhone", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
                Spacer(Modifier.height(8.dp))
            }
            if (onPc > 0) {
                Box(
                    Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Color(0xFF8E2424)).clickable(role = Role.Button, onClick = onDeletePc),
                    contentAlignment = Alignment.Center,
                ) { Text("С ПК · $onPc", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
                Spacer(Modifier.height(8.dp))
            }
            BarButton("Отмена", onClick = onDismiss)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BackupCard(
    autoSync: Boolean,
    onAutoSync: (Boolean) -> Unit,
    backups: List<PcBackup>?,
    online: Boolean,
    busy: Boolean,
    onSend: () -> Unit,
    onRestore: () -> Unit,
) {
    val t = LocalUi.current.t
    Card {
        SwitchRow(
            "Синхронизировать в фоне",
            "Пока Glow запущен: раз в 15 минут история, избранное и плейлисты, раз в сутки — резервная копия на ПК",
            autoSync, onAutoSync,
        )
        Divider()
        Column(Modifier.padding(16.dp)) {
            Text("Резервная копия на ПК", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val last = backups?.firstOrNull()
            Text(
                when {
                    !online -> "ПК не на связи"
                    backups == null -> "Проверяю…"
                    last == null -> "На ПК копий пока нет"
                    else -> "Копий: ${backups.size} · последняя ${dateText(last.time)} с «${last.device}», ${sizeText(last.size)}"
                },
                color = t.muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BarButton(if (busy) "Подождите…" else "Отправить сейчас", primary = true, modifier = Modifier.weight(1f)) { if (!busy && online) onSend() }
                BarButton("Восстановить…", modifier = Modifier.weight(1f)) { if (!busy && online && !backups.isNullOrEmpty()) onRestore() }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "В копии плейлисты, история, оценки, обложки, тексты и настройки — без музыки. ПК хранит 5 последних копий.",
                color = t.muted, fontSize = 11.sp, lineHeight = 15.sp,
            )
        }
    }
}

@Composable
private fun RestorePanel(offer: PcBackup?, busy: Boolean, onRestore: (PcBackup) -> Unit, onOther: () -> Unit, onDismiss: () -> Unit) {
    val t = LocalUi.current.t
    BottomPanel(visible = offer != null, onDismiss = onDismiss) {
        val b = offer ?: return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Восстановить с ПК?", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "На ПК есть резервная копия телефона «${b.device}» от ${dateText(b.time)}: плейлисты, история, оценки и настройки. Glow перезапустится.",
                color = t.muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))
            BarButton(if (busy) "Восстанавливаю…" else "Восстановить", primary = true) { if (!busy) onRestore(b) }
            Spacer(Modifier.height(8.dp))
            BarButton("Выбрать другую копию", onClick = onOther)
            Spacer(Modifier.height(8.dp))
            BarButton("Не нужно", onClick = onDismiss)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BackupListPanel(visible: Boolean, list: List<PcBackup>, onPick: (PcBackup) -> Unit, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    BottomPanel(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Копии на ПК", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            if (list.isEmpty()) Text("Копий нет.", color = t.muted, fontSize = 13.sp)
            list.take(20).forEach { b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(b) }.padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(b.device, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            dateText(b.time) + " · " + sizeText(b.size) + (if (b.version.isNotBlank() && b.version != "0") " · Glow ${b.version}" else ""),
                            color = t.muted, fontSize = 12.sp,
                        )
                    }
                    Text("Выбрать", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            BarButton("Закрыть", onClick = onDismiss)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ConfirmRestorePanel(pick: PcBackup?, onConfirm: (PcBackup) -> Unit, onDismiss: () -> Unit) {
    val t = LocalUi.current.t
    BottomPanel(visible = pick != null, onDismiss = onDismiss) {
        val b = pick ?: return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Заменить данные телефона?", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Плейлисты, история, оценки и настройки станут как в копии «${b.device}» от ${dateText(b.time)}. Музыка не трогается. Glow перезапустится.",
                color = t.muted, fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))
            BarButton("Восстановить", primary = true) { onConfirm(b) }
            Spacer(Modifier.height(8.dp))
            BarButton("Отмена", onClick = onDismiss)
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun dateText(ms: Long): String =
    java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale("ru")).format(java.util.Date(ms))

private fun sizeText(b: Long): String {
    if (b <= 0) return ""
    val u = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var v = b.toDouble()
    var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    val n = if (i == 0) v.toLong().toString() else if (v < 10) "%.1f".format(v).replace('.', ',') else v.toLong().toString()
    return "$n ${u[i]}"
}
