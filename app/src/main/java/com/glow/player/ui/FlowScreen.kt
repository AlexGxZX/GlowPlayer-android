package com.glow.player.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.SmartKind
import com.glow.player.data.AppStyle
import com.glow.player.flow.FlowAction
import com.glow.player.flow.FlowRule
import com.glow.player.flow.FlowStep
import com.glow.player.flow.FlowTrigger

private val DAY_NAMES = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

/** Краткая строка «Когда → Сделать» для списков. */
fun flowSummary(r: FlowRule): String {
    val whenText = when (r.triggerKind) {
        FlowTrigger.TIME -> "В ${r.arg}" + if (r.days != 127) " (" + DAY_NAMES.filterIndexed { i, _ -> r.dayOn(i) }.joinToString(", ") + ")" else ""
        FlowTrigger.BT_ON, FlowTrigger.BT_OFF -> r.triggerKind!!.title + if (r.arg.isNotBlank()) " «${r.arg}»" else ""
        null -> r.trigger
        else -> r.triggerKind!!.title
    }
    val doText = r.steps.joinToString(", ") { it.action?.title?.lowercase() ?: it.type }
    return "$whenText → ${doText.ifBlank { "…" }}"
}

/** 1.14: экран Glow Flow — список правил и редактор. */
@Composable
fun FlowScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val rules by vm.flowRules.collectAsStateWithLifecycle()
    val graphs by vm.flowGraphs.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<FlowRule?>(null) }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFlow(uri) }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportFlow(uri) }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val glass = ui.style == AppStyle.GLASS
    BackHandler(enabled = edit != null) { edit = null }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.6f)
        val e = edit
        if (e != null) {
            val themes by vm.customThemes.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(LocalFlowThemes provides themes.map { it.id to it.name }) {
                FlowEditor(vm, e, top, bottom, onClose = { edit = null })
            }
            return@Box
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 12.dp, bottom = bottom + 40.dp),
        ) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                    Spacer(Modifier.width(14.dp))
                    Text("Glow Flow", color = t.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                }
                Text(
                    "Когда → Сделать. Правила срабатывают, пока Glow запущен (открыт, свёрнут или играет). " +
                        "Схемы из узлов рисуются в Glow на ПК и приходят сюда при синхронизации или файлом .glowflow.",
                    color = t.muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, bottom = 14.dp),
                )
                FlowBackgroundCard(vm)
            }
            if (graphs.isNotEmpty()) {
                item(key = "graphsHead") { Text("Схемы", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) }
                items(graphs, key = { "g" + it.id }) { g -> GraphCard(vm, g) }
                item(key = "rulesHead") { Text("Правила", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
            }
            items(rules, key = { it.id }) { r ->
                FlowCard(r, onClick = { edit = r }, onToggle = { vm.setFlowRuleEnabled(r.id, it) })
            }
            item(key = "add") {
                Spacer(Modifier.height(10.dp))
                BigButton("Новое правило", Icons.Rounded.Add, primary = true, modifier = Modifier.fillMaxWidth()) {
                    edit = FlowRule(name = "Правило ${rules.size + 1}")
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("Импорт", Icons.Rounded.Add, primary = false, modifier = Modifier.weight(1f)) { importer.launch(arrayOf("*/*")) }
                    BigButton("Экспорт", Icons.Rounded.Add, primary = false, modifier = Modifier.weight(1f)) { exporter.launch("Glow.glowflow") }
                }
                if (rules.isEmpty()) {
                    Text("Примеры — нажми, чтобы добавить:", color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
                    FlowRule.examples().forEach { ex ->
                        FlowCard(ex, onClick = { vm.saveFlowRule(ex) }, onToggle = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowCard(r: FlowRule, onClick: () -> Unit, onToggle: ((Boolean) -> Unit)?) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(shape).background(t.surface)
            .border(1.dp, if (r.problem != null && r.enabled) ui.accent.copy(alpha = 0.6f) else t.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.name.ifBlank { "Правило" }, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(flowSummary(r), color = t.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            r.problem?.let { Text("⚠ $it", color = ui.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp)) }
        }
        if (onToggle != null) Switch(checked = r.enabled, onCheckedChange = onToggle)
    }
}

@Composable
private fun FlowEditor(vm: MainViewModel, start: FlowRule, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, onClose: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val exists = vm.flowRules.collectAsStateWithLifecycle().value.any { it.id == start.id }
    var r by remember(start.id) { mutableStateOf(start) }
    val glass = ui.style == AppStyle.GLASS

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 12.dp, bottom = bottom + 40.dp),
    ) {
        item(key = "head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onClose, background = t.surface, glassy = glass)
                Spacer(Modifier.width(14.dp))
                Text(if (exists) "Правило" else "Новое правило", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(16.dp))
            FlowField(r.name, "Название") { r = r.copy(name = it) }
            r.problem?.let { Text("⚠ $it", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp)) }
        }
        item(key = "when") {
            FlowLabel("Когда")
            ChipRow(FlowTrigger.entries.map { it.title }, FlowTrigger.entries.indexOfFirst { it.name == r.trigger }) { i ->
                val k = FlowTrigger.entries[i]
                r = r.copy(trigger = k.name, arg = if (k == FlowTrigger.TIME) r.arg.takeIf { FlowEngineTime.ok(it) } ?: "22:00" else if (r.triggerKind == FlowTrigger.TIME) "" else r.arg)
            }
            when (r.triggerKind) {
                FlowTrigger.BT_ON, FlowTrigger.BT_OFF -> {
                    Spacer(Modifier.height(10.dp))
                    FlowField(r.arg, "Имя устройства (пусто — любое)") { r = r.copy(arg = it) }
                    Text("Например «Car» или «Buds» — достаточно части имени.", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                FlowTrigger.TIME -> {
                    Spacer(Modifier.height(10.dp))
                    FlowField(r.arg, "Время, ЧЧ:ММ") { r = r.copy(arg = it.filter { c -> c.isDigit() || c == ':' }.take(5)) }
                    if (!FlowEngineTime.ok(r.arg)) Text("Время в формате 07:30", color = ui.accentText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DAY_NAMES.forEachIndexed { i, d ->
                            FilterChip(d, r.dayOn(i)) { r = r.copy(days = r.days xor (1 shl i)) }
                        }
                    }
                }
                else -> {}
            }
        }
        item(key = "do") { FlowLabel("Сделать") }
        r.steps.forEachIndexed { i, s ->
            item(key = "step$i") {
                StepCard(s, playlists.map { it.id to it.name },
                    onArg = { a -> r = r.copy(steps = r.steps.toMutableList().also { it[i] = s.copy(arg = a) }) },
                    onRemove = { r = r.copy(steps = r.steps.toMutableList().also { it.removeAt(i) }) },
                )
            }
        }
        item(key = "add") {
            Text("Добавить действие:", color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            ChipRow(FlowAction.entries.map { it.title }, -1) { i ->
                val a = FlowAction.entries[i]
                val def = when (a) {
                    FlowAction.PLAY_PLAYLIST -> playlists.firstOrNull()?.id.orEmpty()
                    FlowAction.PLAY_SMART -> SmartKind.entries.first().name
                    FlowAction.STYLE -> ui.style.name
                    FlowAction.VOLUME -> "50"
                    FlowAction.SLEEP -> "30"
                    FlowAction.VIDEO_SPEED -> "1.5"
                    FlowAction.VIDEO_GLOW -> "мягкое"
                    else -> ""
                }
                r = r.copy(steps = r.steps + FlowStep(a.name, def))
            }
        }
        item(key = "buttons") {
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Сохранить", Icons.Rounded.Add, primary = true, modifier = Modifier.weight(1f)) {
                    vm.saveFlowRule(r); onClose()
                }
                BigButton("Проверить", Icons.Rounded.PlayArrow, primary = false, modifier = Modifier.weight(1f)) { vm.runFlowRule(r) }
            }
            if (exists) {
                Text(
                    "Удалить правило", color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).clickable { vm.deleteFlowRule(r.id); onClose() }.padding(10.dp),
                )
            }
        }
    }
}

/** Свои темы для действия «Своя тема» (id → имя). */
private val LocalFlowThemes = androidx.compose.runtime.compositionLocalOf<List<Pair<String, String>>> { emptyList() }

/** Проверка «ЧЧ:ММ» для редактора. */
private object FlowEngineTime {
    fun ok(s: String) = com.glow.player.flow.FlowEngine.timeOf(s) >= 0
}

@Composable
private fun StepCard(s: FlowStep, playlists: List<Pair<String, String>>, onArg: (String) -> Unit, onRemove: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.action?.title ?: "Незнакомое действие «${s.type}»", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.Close, "Убрать", tint = t.muted, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onRemove).padding(6.dp))
        }
        when (s.action) {
            FlowAction.PLAY_PLAYLIST -> if (playlists.isEmpty()) {
                Text("Сначала создай плейлист", color = ui.accentText, fontSize = 12.sp)
            } else {
                ChipRow(playlists.map { it.second }, playlists.indexOfFirst { it.first == s.arg }) { onArg(playlists[it].first) }
            }
            FlowAction.PLAY_SMART -> ChipRow(SmartKind.entries.map { it.title }, SmartKind.entries.indexOfFirst { it.name == s.arg }) { onArg(SmartKind.entries[it].name) }
            FlowAction.STYLE -> ChipRow(AppStyle.entries.map { it.title }, AppStyle.entries.indexOfFirst { it.name == s.arg }) { onArg(AppStyle.entries[it].name) }
            FlowAction.VOLUME -> {
                val v = s.arg.toIntOrNull() ?: 50
                Text("$v%", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Slider(value = v.toFloat(), onValueChange = { onArg(it.toInt().toString()) }, valueRange = 0f..100f)
            }
            FlowAction.SLEEP -> {
                val opts = listOf(10, 15, 30, 45, 60, 90)
                ChipRow(opts.map { "$it мин" }, opts.indexOf(s.arg.toIntOrNull() ?: -1)) { onArg(opts[it].toString()) }
            }
            FlowAction.NOTIFY -> FieldBox(s.arg, "Текст уведомления") { onArg(it.take(120)) }
            FlowAction.THEME -> {
                val themes = LocalFlowThemes.current
                if (themes.isEmpty()) Text("Сначала создай тему в Design Lab", color = ui.accentText, fontSize = 12.sp)
                else ChipRow(themes.map { it.second }, themes.indexOfFirst { it.first == s.arg }) { onArg(themes[it].first) }
            }
            FlowAction.VIS_PRESET -> {
                val vp = com.glow.player.data.VisPreset.BUILT_IN
                ChipRow(vp.map { it.name }, vp.indexOfFirst { it.name == s.arg }) { onArg(vp[it].name) }
            }
            FlowAction.VIDEO_SPEED -> ChipRow(VIDEO_SPEEDS.map(::speedLabel), VIDEO_SPEEDS.indexOf(s.arg.toFloatOrNull() ?: 1f)) { onArg(VIDEO_SPEEDS[it].toString()) }
            FlowAction.VIDEO_GLOW -> {
                val kinds = listOf("выкл", "мягкое", "яркое")
                ChipRow(kinds, kinds.indexOf(s.arg)) { onArg(kinds[it]) }
            }
            else -> {}
        }
    }
}

@Composable
private fun ChipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { i, l -> FilterChip(l, i == selected) { onPick(i) } }
    }
}

@Composable
private fun FlowLabel(text: String) {
    Text(text, color = LocalUi.current.t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))
}

@Composable
private fun FlowField(value: String, hint: String, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().height(48.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, color = t.muted, fontSize = 15.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(ui.accent), modifier = Modifier.fillMaxWidth(),
        )
    }
}


/** 2.0: работа при закрытом Glow — Bluetooth и время, через уведомление. */
@Composable
private fun FlowBackgroundCard(vm: MainViewModel) {
    val ui = LocalUi.current
    val t = ui.t
    val settings by vm.settings.collectAsStateWithLifecycle()
    val on = settings.look.flowBackground
    val perm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { vm.setFlowBackground(true) }
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape)) {
        SwitchRow(
            "Когда Glow закрыт",
            "Bluetooth и время сработают и без открытого Glow: придёт уведомление, нажми — и правило выполнится. Наушники по проводу и зарядку Android закрытому приложению не сообщает.",
            on,
        ) { v ->
            if (v && android.os.Build.VERSION.SDK_INT >= 31) {
                perm.launch(buildList {
                    add(android.Manifest.permission.BLUETOOTH_CONNECT)
                    if (android.os.Build.VERSION.SDK_INT >= 33) add(android.Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray())
            } else vm.setFlowBackground(v)
        }
    }
}

/** Схема с ПК: название, что внутри, вкл/выкл, проверка и удаление. Редактируется на ПК. */
@Composable
private fun GraphCard(vm: MainViewModel, g: com.glow.player.flow.FlowGraph) {
    val ui = LocalUi.current
    val t = ui.t
    var open by remember { mutableStateOf(false) }
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(shape).background(t.surface)
            .border(1.dp, if (g.problem != null && g.enabled) ui.accent.copy(alpha = 0.6f) else t.line, shape)
            .clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(g.name.ifBlank { "Схема" }, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    g.problem ?: (if (g.src == "pc") "С ПК · " else "") + "узлов ${g.nodes.size} · " + g.starts.joinToString(", ") { it.label },
                    color = if (g.problem != null) ui.accentText else t.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            androidx.compose.material3.Switch(checked = g.enabled, onCheckedChange = { vm.setFlowGraphEnabled(g.id, it) })
        }
        if (open) {
            // Схема по шагам: от каждого «Когда» — что идёт дальше (ветки «да/нет» с отступом).
            g.starts.forEach { st -> GraphBranch(g, st, 0, HashSet()) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                g.starts.firstOrNull()?.let { st -> BigButton("Проверить", Icons.Rounded.Add, primary = true, modifier = Modifier.weight(1f)) { vm.runFlowGraph(g, st) } }
                BigButton("Удалить", Icons.Rounded.Close, primary = false, modifier = Modifier.weight(1f)) { vm.deleteFlowGraph(g.id) }
            }
        }
    }
}

@Composable
private fun GraphBranch(g: com.glow.player.flow.FlowGraph, n: com.glow.player.flow.FlowNode, depth: Int, seen: HashSet<String>) {
    val t = LocalUi.current.t
    if (!seen.add(n.id) || depth > 12) return
    val mark = when (n.kind) { "when" -> "Когда"; "if" -> "Если"; "wait" -> "Ждать"; else -> "→" }
    Text("$mark ${n.label}", color = if (n.known) t.text else LocalUi.current.accentText, fontSize = 13.sp, modifier = Modifier.padding(start = (depth * 14).dp, top = 4.dp))
    if (n.kind == "if") {
        g.next(n.id, "yes").forEach { Text("да:", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(start = ((depth + 1) * 14).dp)); GraphBranch(g, it, depth + 2, seen) }
        g.next(n.id, "no").forEach { Text("нет:", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(start = ((depth + 1) * 14).dp)); GraphBranch(g, it, depth + 2, seen) }
    } else g.next(n.id).forEach { GraphBranch(g, it, depth, seen) }
}
