package com.glow.player.ui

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.data.AppStyle
import com.glow.player.data.CustomSmart
import com.glow.player.data.RuleField
import com.glow.player.data.RuleOp
import com.glow.player.data.SmartRule
import com.glow.player.data.SmartSort

/** Список своих умных плейлистов. */
@Composable
fun SmartListScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (String) -> Unit, onEdit: (String?) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val lists by vm.customSmarts.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Умные плейлисты", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Плейлист собирается сам по правилам и обновляется, когда меняется медиатека, оценки или история.",
                    color = t.muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(16.dp))
                BigButton("Создать", Icons.Rounded.Add, primary = true, modifier = Modifier.fillMaxWidth()) { onEdit(null) }
                Spacer(Modifier.height(12.dp))
            }
            items(lists, key = { it.id }) { s ->
                val count = remember(s, tracks) { vm.runSmart(s).size }
                Row(
                    Modifier.fillMaxWidth().height(68.dp).clickable { onOpen(s.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${tracksWord(count)} · ${s.rules.size} ${if (s.matchAll) "условия, все сразу" else "условия, любое"}",
                            color = t.muted, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                    RoundIconButton(Icons.Rounded.PlayArrow, "Играть", { vm.play(vm.runSmart(s), 0) }, background = t.surface)
                    Spacer(Modifier.width(8.dp))
                    RoundIconButton(Icons.Rounded.Edit, "Изменить", { onEdit(s.id) }, background = t.surface, iconSize = 20.dp)
                }
            }
        }
    }
}

/** Редактор правил. */
@Composable
fun SmartEditorScreen(vm: MainViewModel, id: String?, onBack: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val lists by vm.customSmarts.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    var s by remember(id) { mutableStateOf(lists.firstOrNull { it.id == id } ?: CustomSmart()) }
    val preview = remember(s, tracks) { vm.runSmart(s) }
    val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)

    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text(
                        if (id == null) "Новый умный плейлист" else "Правила",
                        color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(start = 12.dp).weight(1f),
                    )
                    if (id != null) RoundIconButton(Icons.Rounded.Delete, "Удалить", { vm.deleteSmart(id); onBack() }, background = t.surface, iconSize = 20.dp)
                }
                Spacer(Modifier.height(16.dp))
                InputBox(s.name, "Название", shape) { s = s.copy(name = it.take(60)) }
                Spacer(Modifier.height(14.dp))
                Text("Подходит, если выполняются", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                ChoiceChips(listOf(true, false), s.matchAll, { if (it) "все условия" else "любое условие" }) { s = s.copy(matchAll = it) }
                Spacer(Modifier.height(10.dp))
            }
            itemsIndexed(s.rules) { index, rule ->
                RuleCard(rule, shape,
                    onChange = { r -> s = s.copy(rules = s.rules.toMutableList().also { it[index] = r }) },
                    onRemove = { s = s.copy(rules = s.rules.filterIndexed { i, _ -> i != index }) },
                )
                Spacer(Modifier.height(10.dp))
            }
            item {
                Text(
                    "+ Условие", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { s = s.copy(rules = s.rules + SmartRule.default(RuleField.GENRE)) }.padding(vertical = 10.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text("Порядок", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                ChoiceChips(SmartSort.entries, s.sort, { it.title }) { s = s.copy(sort = it) }
                Spacer(Modifier.height(12.dp))
                Text("Сколько треков (0 — все)", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                InputBox(if (s.limit == 0) "" else s.limit.toString(), "все", shape, number = true) {
                    s = s.copy(limit = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0)
                }
                Spacer(Modifier.height(18.dp))
                Text("Сейчас подходит: ${tracksWord(preview.size)}", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                preview.take(5).forEach { tr ->
                    Text("${tr.artist} — ${tr.title}", color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
                BigButton("Сохранить", Icons.Rounded.Add, primary = true, modifier = Modifier.fillMaxWidth()) {
                    vm.saveSmart(s.copy(name = s.name.ifBlank { "Умный плейлист" }))
                    onBack()
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

@Composable
private fun RuleCard(rule: SmartRule, shape: androidx.compose.ui.graphics.Shape, onChange: (SmartRule) -> Unit, onRemove: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Column(Modifier.fillMaxWidth().clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ChoiceChips(RuleField.entries, rule.field, { it.title }) { f -> onChange(SmartRule.default(f)) }
            }
            Icon(
                Icons.Rounded.Close, contentDescription = "Убрать", tint = t.muted,
                modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onRemove).padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        val ops = when {
            rule.field == RuleField.FAVORITE -> listOf(RuleOp.IS, RuleOp.IS_NOT)
            rule.field.numeric -> listOf(RuleOp.AT_LEAST, RuleOp.AT_MOST)
            else -> listOf(RuleOp.CONTAINS, RuleOp.NOT_CONTAINS)
        }
        ChoiceChips(ops, rule.op, { it.title }) { onChange(rule.copy(op = it)) }
        if (rule.field != RuleField.FAVORITE) {
            Spacer(Modifier.height(8.dp))
            InputBox(
                rule.value,
                if (rule.field.numeric) "число${if (rule.field.unit.isNotEmpty()) ", " + rule.field.unit else ""}" else "текст, несколько — через запятую",
                shape, number = rule.field.numeric,
            ) { onChange(rule.copy(value = it.take(80))) }
        }
    }
}

@Composable
private fun InputBox(value: String, hint: String, shape: androidx.compose.ui.graphics.Shape, number: Boolean = false, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Box(
        Modifier.fillMaxWidth().height(46.dp).clip(shape).background(t.bg.copy(alpha = 0.4f)).border(1.dp, t.line, shape).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, color = t.muted, fontSize = 14.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
            textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(ui.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
