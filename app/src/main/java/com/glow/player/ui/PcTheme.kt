package com.glow.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel

/** 2.4: тема из Design Lab на ПК пришла на телефон — применить или только сохранить. */
@Composable
fun PcThemeSheet(vm: MainViewModel) {
    val theme by vm.pcTheme.collectAsStateWithLifecycle()
    // Имя держим и пока шторка уезжает.
    var name by remember { mutableStateOf("") }
    theme?.let { name = it.name }
    BottomPanel(theme != null, onDismiss = { vm.answerPcTheme(false) }) {
        val t = LocalUi.current.t
        Text("Тема с ПК", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Text("«$name» собрана в Design Lab. Применить на телефоне?", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Применить", Icons.Rounded.Check, primary = true, modifier = Modifier.weight(1f)) { vm.answerPcTheme(true) }
            BigButton("Только сохранить", Icons.Rounded.Download, primary = false, modifier = Modifier.weight(1f)) { vm.answerPcTheme(false) }
        }
    }
}
