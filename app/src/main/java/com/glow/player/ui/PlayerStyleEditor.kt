package com.glow.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AlbumAnim
import com.glow.player.data.Arrange
import com.glow.player.data.CoverAnim
import com.glow.player.data.CoverFrame
import com.glow.player.data.CoverShape
import com.glow.player.data.HAlign
import com.glow.player.data.Knob
import com.glow.player.data.PlayShape
import com.glow.player.data.PlayerBg
import com.glow.player.data.PlayerBlock
import com.glow.player.data.PlayerCard
import com.glow.player.data.PlayerPreset
import com.glow.player.data.PlayerStyle
import com.glow.player.data.ProgressKind
import com.glow.player.data.SideButton
import com.glow.player.data.TextFont
import com.glow.player.data.TextWeight
import kotlin.math.roundToInt

/*
 * 2.0: общий редактор вида плеера — для конструктора в настройках и для шага «Now Playing» в Design Lab.
 * Всё, что раньше было «фишками» отдельных стилей (стеклянный шар, кольцо точек, рамка-картина, капля,
 * точечный дисплей, светящаяся полоска, окно-стекло), здесь можно собрать в любой комбинации.
 */

@Composable
private fun EdLabel(text: String, hint: String? = null) {
    val t = LocalUi.current.t
    Text(text, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
    if (hint != null) Text(hint, color = t.muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
}

/** Раскладка и формы (раздел layout .glowplayer v2). */
@Composable
fun PlayerStyleEditor(ps: PlayerStyle, onChange: (PlayerStyle) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        EdLabel("Обложка: место")
        ChoiceChips(HAlign.entries, ps.coverAlign, { it.title }) { onChange(ps.copy(coverAlign = it)) }
        EdLabel("Обложка: сдвиг ${if (ps.coverY > 0) "вниз" else if (ps.coverY < 0) "вверх" else ""} ${kotlin.math.abs(ps.coverY)} dp")
        AccentSlider(ps.coverY.toFloat(), -40f..40f) { onChange(ps.copy(coverY = it.roundToInt())) }
        EdLabel("Обложка: скругление ${if (ps.coverRadius < 0) "как в стиле" else "${ps.coverRadius} dp"}", "Для формы «Скруглённая». Влево до упора — как в стиле")
        AccentSlider(ps.coverRadius.toFloat(), -1f..80f) { onChange(ps.copy(coverRadius = it.roundToInt())) }
        EdLabel("Обложка: рамка")
        ChoiceChips(CoverFrame.entries, ps.coverFrame, { it.title }) { onChange(ps.copy(coverFrame = it)) }
        EdLabel("Обложка: движение", "«Вращение» — для круглой обложки")
        ChoiceChips(CoverAnim.entries, ps.coverAnim, { it.title }) { onChange(ps.copy(coverAnim = it)) }
        SwitchRow("Частицы вокруг обложки", "Если частицы включены в настройках", ps.particles) { onChange(ps.copy(particles = it)) }

        EdLabel("Полоска: ширина ${ps.progressWidth}%")
        AccentSlider(ps.progressWidth.toFloat(), 50f..100f) { onChange(ps.copy(progressWidth = it.roundToInt())) }
        EdLabel("Полоска: толщина ${ps.progressThick} dp")
        AccentSlider(ps.progressThick.toFloat(), 2f..14f) { onChange(ps.copy(progressThick = it.roundToInt())) }
        EdLabel("Полоска: бегунок")
        ChoiceChips(Knob.entries, ps.knob, { it.title }) { onChange(ps.copy(knob = it)) }

        EdLabel("Кнопка «Играть»")
        ChoiceChips(PlayShape.entries, ps.play, { it.title }) { onChange(ps.copy(play = it)) }
        EdLabel("Размер кнопки «Играть»: ${ps.playSize} dp")
        AccentSlider(ps.playSize.toFloat(), 48f..110f) { onChange(ps.copy(playSize = it.roundToInt())) }
        EdLabel("Остальные кнопки: ${(ps.btnScale * 100).roundToInt()}%")
        AccentSlider(ps.btnScale, 0.7f..1.5f) { onChange(ps.copy(btnScale = (it * 20).roundToInt() / 20f)) }
        EdLabel("Расстановка кнопок")
        ChoiceChips(Arrange.entries, ps.arrange, { it.title }) { onChange(ps.copy(arrange = it)) }

        EdLabel("Название: шрифт")
        ChoiceChips(TextFont.entries, ps.font, { it.title }) { onChange(ps.copy(font = it)) }
        EdLabel("Название: размер ${ps.titleSize}")
        AccentSlider(ps.titleSize.toFloat(), 16f..40f) { onChange(ps.copy(titleSize = it.roundToInt())) }
        EdLabel("Название: насыщенность")
        ChoiceChips(TextWeight.entries, ps.weight, { it.title }) { onChange(ps.copy(weight = it)) }

        EdLabel("Окно вокруг блоков", "Всё, кроме обложки, — на стеклянной или обычной карточке")
        ChoiceChips(PlayerCard.entries, ps.card, { it.title }) { onChange(ps.copy(card = it)) }
    }
}

/** Порядок и видимость блоков. */
@Composable
fun BlocksEditor(blocks: List<String>, onChange: (List<String>) -> Unit) {
    val t = LocalUi.current.t
    Column(Modifier.fillMaxWidth()) {
        blocks.forEachIndexed { i, raw ->
            val hidden = raw.startsWith("-")
            val block = runCatching { PlayerBlock.valueOf(raw.removePrefix("-")) }.getOrNull() ?: return@forEachIndexed
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(block.title, color = if (hidden) t.muted else t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                EdIcon(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (hidden) "Показать" else "Скрыть") {
                    onChange(blocks.toMutableList().also { it[i] = if (hidden) block.name else "-" + block.name })
                }
                EdIcon(Icons.Rounded.KeyboardArrowUp, "Выше") { if (i > 0) onChange(blocks.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) }
                EdIcon(Icons.Rounded.KeyboardArrowDown, "Ниже") { if (i < blocks.lastIndex) onChange(blocks.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) }
            }
        }
    }
}

@Composable
private fun EdIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val t = LocalUi.current.t
    androidx.compose.foundation.layout.Box(
        Modifier.padding(2.dp).pressable(bounded = false, onClick = onClick).padding(8.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = t.muted, modifier = Modifier.padding(0.dp)) }
}

/** Полный редактор пресета: всё из конструктора + раскладка. Для Design Lab (тема несёт пресет с собой). */
@Composable
fun PresetEditor(p: PlayerPreset, onChange: (PlayerPreset) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Column(Modifier.fillMaxWidth()) {
        EdLabel("Блоки — порядок и видимость")
        BlocksEditor(p.blocks) { onChange(p.copy(blocks = it)) }
        EdLabel("Форма обложки")
        ChoiceChips(CoverShape.entries, p.coverShape, { it.title }) { onChange(p.copy(coverShape = it)) }
        EdLabel("Размер обложки: ${p.coverSize}%")
        AccentSlider(p.coverSize / 100f, 0.4f..1f) { onChange(p.copy(coverSize = (it * 100).roundToInt().coerceIn(40, 100))) }
        SwitchRow("Название по центру", "Название и исполнитель посередине экрана", p.titleCenter) { onChange(p.copy(titleCenter = it)) }
        EdLabel("Полоска трека")
        ChoiceChips(ProgressKind.entries, p.progress, { it.title }) { onChange(p.copy(progress = it)) }
        if (p.progress == ProgressKind.SYMBOL) FieldBox(p.symbol, "Символ или эмодзи") { onChange(p.copy(symbol = it.take(2))) }
        ConstructorSeek(p.progress, p.symbol, 0.4f, {}, ui.accentText, t.text.copy(alpha = 0.18f), p.style.progressThick, p.style.knob)
        EdLabel("Кнопка слева")
        ChoiceChips(SideButton.entries, p.leftBtn, { it.title }) { onChange(p.copy(leftBtn = it)) }
        EdLabel("Кнопка справа")
        ChoiceChips(SideButton.entries, p.rightBtn, { it.title }) { onChange(p.copy(rightBtn = it)) }
        EdLabel("Фон плеера")
        ChoiceChips(PlayerBg.entries.filter { it != PlayerBg.IMAGE }, p.playerBg, { it.title }) { onChange(p.copy(playerBg = it)) }
        EdLabel("Смена альбома")
        ChoiceChips(AlbumAnim.entries, p.albumAnim, { it.title }) { onChange(p.copy(albumAnim = it)) }
        PlayerStyleEditor(p.style) { onChange(p.copy(style = it)) }
    }
}
