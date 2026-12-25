package com.glow.player.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle

/** Разделы настроек — вместо одной бесконечной ленты. */
enum class SettingsPage(val title: String, val subtitle: String, val icon: ImageVector) {
    LOOK("Внешний вид", "Стиль, темы, цвета, шрифт, фон, иконка", Icons.Rounded.Palette),
    PLAYER("Плеер и эффекты", "Экран плеера, конструктор, частицы, анимации", Icons.Rounded.PlayCircle),
    SOUND("Звук", "Эквалайзер, громкость, наушники, звонки, USB-ЦАП", Icons.Rounded.Tune),
    LIBRARY("Медиатека", "Вид списка, папки, CUE, тексты, анализ, дубликаты", Icons.Rounded.LibraryMusic),
    CONVENIENCE("Удобство", "Язык, панель, будильник, уведомление, виджет", Icons.Rounded.TouchApp),
    SYNC("Синхронизация", "С ПК файлом и по Wi-Fi, резервная копия", Icons.Rounded.Sync),
    ONLINE("Онлайн", "Яндекс Музыка, прокси для онлайн-функций", Icons.Rounded.Public),
    ABOUT("Журнал и обновления", "Отправить журнал, проверить версию", Icons.Rounded.BugReport),
}

/** Какой раздел открыт сейчас (null — показывать всё). */
val LocalSettingsPage = compositionLocalOf<SettingsPage?> { null }

/** В каком разделе живёт секция с этим заголовком. */
fun pageOf(section: String): SettingsPage = when (section) {
    "Стиль", "Material 3", "Минимализм", "Ночь", "Тема", "Акцентный цвет", "Шрифт",
    "Мои темы", "Тема по расписанию", "Свой фон", "Иконка приложения", "Профили оформления", "Глубина и цвет" -> SettingsPage.LOOK
    "Экран плеера", "Партиклы в бит", "Движение", "Эффекты" -> SettingsPage.PLAYER
    "Звук", "Гарнитура и наушники", "Воспроизведение", "Устройства и громкость",
    "Звонки и другие приложения", "Звук на USB-ЦАП" -> SettingsPage.SOUND
    "Вид медиатеки", "Список треков", "Анализ музыки", "Медиатека", "Папки в медиатеке",
    "Тексты песен", "Медиатека: инструменты" -> SettingsPage.LIBRARY
    "Синхронизация с ПК", "Синхронизация по Wi-Fi", "Резервная копия" -> SettingsPage.SYNC
    "Журнал ошибок", "Обновления" -> SettingsPage.ABOUT
    "Яндекс Музыка", "Прокси" -> SettingsPage.ONLINE
    // Остальное, в том числе «Подсказки» и «Удобство».
    else -> SettingsPage.CONVENIENCE
}

/** Показывать ли секцию в открытом разделе. */
@Composable
fun showSection(section: String): Boolean {
    val p = LocalSettingsPage.current
    return p == null || pageOf(section) == p
}

/** Главная страница настроек: список разделов. */
@Composable
fun SettingsHub(version: String, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    androidx.activity.compose.BackHandler(query.isNotEmpty()) { query = "" }
    val lang = I18n.lang
    val found = androidx.compose.runtime.remember(query, lang) { SettingsIndex.find(query) }
    val ui = LocalUi.current
    val t = ui.t
    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.4f)
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Text("Настройки", color = t.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(16.dp))
                SearchField(query, "Найти настройку") { query = it }
                Spacer(Modifier.height(10.dp))
            }
            if (query.isNotBlank()) {
                if (found.isEmpty()) item {
                    Text("Такой настройки нет. Попробуй другое слово", color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 18.dp))
                }
                items(found) { f ->
                    val page = pageOf(f.section)
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(t.radius)).background(t.surface)
                            .pressable(onClick = { SettingsIndex.target = f; onOpen(page) }).padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(f.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(I18n.tr(page.title) + " → " + I18n.tr(f.section), color = t.muted, fontSize = 12.sp)
                    }
                }
            } else items(SettingsPage.entries) { p ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(t.radius)).background(t.surface)
                        .pressable(onClick = { onOpen(p) }).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(ui.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(p.icon, null, tint = ui.accentText, modifier = Modifier.size(22.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                            if (hasNew(p)) NewDot(Modifier.padding(start = 8.dp))
                        }
                        Text(p.subtitle, color = t.muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = t.muted)
                    Spacer(Modifier.width(2.dp))
                }
            }
            item {
                Text("Glow $version", color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
            }
        }
    }
}
