package com.glow.player.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.MainViewModel
import com.glow.player.PlayerUi
import com.glow.player.data.AppStyle
import com.glow.player.data.Yandex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 2.2: раздел «Яндекс Музыка» — вход по коду, «Моя волна», «Мне нравится» и плейлисты.
 * Списки открываются тем же экраном, что и плейлисты Glow ([onOpenList]: "likes" или "uid:kind").
 */
@Composable
fun YandexScreen(
    vm: MainViewModel,
    player: PlayerUi,
    onBack: () -> Unit,
    onOpenList: (String) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val glass = ui.style == AppStyle.GLASS
    val swiss = ui.style == AppStyle.SWISS
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val status by vm.ymStatus.collectAsStateWithLifecycle()
    val likes by vm.ymLikes.collectAsStateWithLifecycle()
    val playlists by vm.ymPlaylists.collectAsStateWithLifecycle()
    val error by vm.ymError.collectAsStateWithLifecycle()
    val busy by vm.ymBusy.collectAsStateWithLifecycle()
    val login by vm.ymLogin.collectAsStateWithLifecycle()
    val waveOn by vm.ymWaveOn.collectAsStateWithLifecycle()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val on = settings.look.ymOn
    val signed = status?.on == true

    LaunchedEffect(on, signed) {
        if (on && signed) {
            if (vm.ymLikes.value == null) vm.ymLoad("likes")
            if (vm.ymPlaylists.value == null) {
                // Вторая загрузка ждёт, пока закончится первая.
                while (vm.ymBusy.value) kotlinx.coroutines.delay(150)
                vm.ymLoad("playlists")
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (glass) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.7f)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = top + 12.dp,
                bottom = bottom + if (player.current != null) BottomInset + 20.dp else 40.dp,
            ),
        ) {
            item(key = "head") {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface, glassy = glass)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        if (swiss) "ЯНДЕКС МУЗЫКА" else "Яндекс Музыка",
                        color = t.text, fontSize = if (swiss) 30.sp else 26.sp,
                        fontWeight = if (swiss) FontWeight.Black else FontWeight.ExtraBold,
                    )
                    val sub = when {
                        !on -> "Онлайн-дополнение · выключено"
                        status == null -> "Проверяю вход…"
                        !signed -> "Вход не выполнен"
                        else -> status!!.name.ifBlank { status!!.login } + if (status!!.plus) " · Плюс" else " · без Плюса слышны только отрывки"
                    }
                    Text(sub, color = t.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(18.dp))
                }
            }
            when {
                !on -> item(key = "off") {
                    YmNotice(
                        "Яндекс Музыка выключена",
                        "Онлайн-дополнение: «Моя волна», лайки и плейлисты из твоего аккаунта. Музыка играет потоком и не сохраняется на телефон. API неофициальный — Яндекс может его изменить.",
                        "Включить",
                    ) { vm.ymSetOn(true) }
                }
                !signed && login == null -> item(key = "login") {
                    YmNotice(
                        "Войди в Яндекс Музыку",
                        "Glow покажет код, а ты подтвердишь его на странице Яндекса своим аккаунтом. Пароль в Glow вводить не нужно.",
                        "Войти в Яндекс",
                    ) { vm.ymLoginStart() }
                }
                !signed -> item(key = "code") {
                    val l = login!!
                    val open = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.surface).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Открой страницу Яндекса, войди в свой аккаунт и введи этот код. Glow получит доступ только к музыке.", color = t.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(14.dp))
                        Text(l.code, color = ui.accentText, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigButton("Открыть " + l.url.substringAfter("://"), Icons.Rounded.PlayArrow, primary = true, modifier = Modifier.weight(1f)) {
                                copyCode(context, l.code)
                                open()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigButton("Скопировать код", Icons.Rounded.Refresh, primary = false, modifier = Modifier.weight(1f)) { copyCode(context, l.code) }
                            BigButton("Отмена", Icons.Rounded.ArrowBack, primary = false, modifier = Modifier.weight(1f)) { vm.ymLoginCancel() }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(l.note, color = t.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
                else -> {
                    item(key = "wave") { WaveCard(waveOn) { vm.ymStartWave() } }
                    item(key = "coll") {
                        Text("Коллекция", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))
                    }
                    val tiles = listOf<YmTile>(YmTile("likes", "Мне нравится", likes?.let { tracksWord(it.size) } ?: "Лайки из Яндекса", null)) +
                        (playlists ?: emptyList()).map { YmTile(it.key, it.title, tracksWord(it.count), it.cover) }
                    items(tiles.chunked(2), key = { row -> row.first().key }) { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { tile -> YmTileView(tile, Modifier.weight(1f)) { onOpenList(tile.key) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    item(key = "state") {
                        Column(Modifier.padding(top = 6.dp)) {
                            if (error.isNotBlank()) {
                                Text(error, color = t.muted, fontSize = 13.sp)
                                Spacer(Modifier.height(8.dp))
                                BigButton("Ещё раз", Icons.Rounded.Refresh, primary = false, modifier = Modifier.fillMaxWidth()) { vm.ymRetry() }
                            } else if (busy || playlists == null) {
                                Text("Загружаю из Яндекс Музыки…", color = t.muted, fontSize = 13.sp)
                            }
                            Spacer(Modifier.height(24.dp))
                            Text(
                                "Выйти из аккаунта",
                                color = t.muted, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.ymLogout() }.padding(8.dp),
                            )
                        }
                    }
                }
            }
        }
        if (player.current != null) {
            MiniPlayer(
                player = player,
                vm = vm,
                haze = null,
                onOpen = onOpenPlayer,
                onToggle = vm::togglePlay,
                onNext = vm::next,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            )
        }
    }
}

private data class YmTile(val key: String, val title: String, val sub: String, val cover: String?)

private fun copyCode(context: Context, code: String) {
    runCatching {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", code))
    }
}

@Composable
private fun YmNotice(title: String, text: String, button: String, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.surface).padding(20.dp)) {
        Text(title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(text, color = t.muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        BigButton(button, Icons.Rounded.PlayArrow, primary = true, modifier = Modifier.fillMaxWidth(), onClick = onClick)
    }
}

/** «Моя волна»: кольца расходятся от центра в цвете акцента — живые, пока волна играет. */
@Composable
private fun WaveCard(active: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val tr = rememberInfiniteTransition(label = "wave")
    val phase by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(if (active) 2600 else 5200, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(shape)
            .background(Brush.linearGradient(listOf(lerp(t.surface, ui.accent, 0.35f), t.surface)))
            .border(1.dp, ui.accent.copy(alpha = 0.35f), shape)
            .clickable(onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.82f, size.height * 0.5f)
            val maxR = size.height * 0.95f
            for (i in 0 until 3) {
                val k = (phase + i / 3f) % 1f
                drawCircle(ui.accent.copy(alpha = (1f - k) * 0.55f), radius = maxR * (0.2f + 0.8f * k), center = c, style = Stroke(width = 3.dp.toPx() * (1f - k) + 1f))
            }
            drawCircle(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.9f), Color.Transparent), center = c, radius = maxR * 0.3f), radius = maxR * 0.3f, center = c)
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp, end = 120.dp)) {
            Text("Моя волна", color = t.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text("Бесконечный поток под твой вкус. Пропуски и лайки её настраивают.", color = t.muted, fontSize = 12.sp, maxLines = 3)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(ui.accent).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (active) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (active) "Заново" else "Слушать", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun YmTileView(tile: YmTile, modifier: Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val context = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    val bmp by produceState<ImageBitmap?>(null, tile.cover) {
        val url = tile.cover ?: return@produceState
        value = withContext(Dispatchers.IO) { runCatching { Yandex.image(context, url)?.asImageBitmap() }.getOrNull() }
    }
    Column(modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (tile.key == "likes") {
                Box(
                    Modifier.fillMaxSize().clip(shape)
                        .background(Brush.linearGradient(listOf(ui.accent, lerp(ui.accent, Color.Black, 0.45f)))),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(54.dp)) }
            } else {
                CoverArt(null, Modifier.fillMaxSize(), shape, bitmap = bmp, size = 400)
            }
        }
        Text(tile.title, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(tile.sub, color = t.muted, fontSize = 12.sp, maxLines = 1)
    }
}

/** 2.2: настройки «Онлайн»: Яндекс Музыка (включение, вход, качество) и прокси для онлайн-функций. */
@Composable
fun OnlineSettings(vm: MainViewModel, settings: com.glow.player.data.AppSettings, onOpenYandex: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val look = settings.look
    val status by vm.ymStatus.collectAsStateWithLifecycle()
    if (showSection("Яндекс Музыка")) {
        SectionLabel("Яндекс Музыка")
        Card {
            SwitchRow(
                "Яндекс Музыка в Glow",
                "Онлайн-дополнение: «Моя волна», лайки и плейлисты. Музыка играет потоком, на телефон не сохраняется. API неофициальный — может перестать работать",
                look.ymOn,
            ) { vm.ymSetOn(it) }
            if (look.ymOn) {
                Divider()
                LinkRow(
                    "Открыть Яндекс Музыку",
                    when {
                        status?.on == true -> "Вход выполнен: ${status!!.name.ifBlank { status!!.login }}" + if (status!!.plus) " · Плюс" else " · без Плюса слышны только отрывки"
                        else -> "Вход по коду на странице Яндекса, без пароля"
                    },
                    onOpenYandex,
                )
                Divider()
                Column(Modifier.padding(16.dp)) {
                    Text("Качество", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    val options = listOf("lossless" to "Без потерь", "hq" to "Высокое", "nq" to "Экономия")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { (k, label) ->
                            val sel = look.ymQuality == k
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (sel) ui.accent else t.surface)
                                    .border(1.dp, if (sel) ui.accent else t.line, RoundedCornerShape(50))
                                    .clickable { vm.updateLook { it.copy(ymQuality = k) } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) { Text(label, color = if (sel) Color.White else t.text, fontSize = 13.sp) }
                        }
                    }
                    Text(
                        "«Без потерь» — FLAC, если он есть у трека (нужен Плюс и хороший интернет). «Экономия» бережёт мобильный трафик.",
                        color = t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (status?.on == true) {
                    Divider()
                    LinkRow("Выйти из аккаунта Яндекса", null) { vm.ymLogout() }
                }
            }
        }
    }
    if (showSection("Прокси")) {
        SectionLabel("Прокси")
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Прокси для онлайн-функций", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier.fillMaxWidth().height(42.dp).clip(shape).background(t.surface).border(1.dp, t.line, shape).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (look.proxy.isEmpty()) Text("хост:порт или socks5://хост:порт", color = t.muted, fontSize = 14.sp)
                    androidx.compose.foundation.text.BasicTextField(
                        look.proxy, { v -> vm.updateLook { it.copy(proxy = v.trim().take(120)) } }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = t.text, fontSize = 15.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(ui.accent), modifier = Modifier.fillMaxWidth(),
                    )
                }
                val bad = look.proxy.isNotBlank() && com.glow.player.data.OnlineProxy.parse(look.proxy) == null
                Text(
                    if (bad) "Не понял адрес: нужен вид 192.168.1.5:8080 или socks5://127.0.0.1:1080"
                    else "Через прокси идут Яндекс Музыка, тексты, обложки и обновления. Синхронизация с ПК, Chromecast и DLNA в домашней сети — напрямую. Пусто — без прокси.",
                    color = if (bad) ui.accentText else t.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
