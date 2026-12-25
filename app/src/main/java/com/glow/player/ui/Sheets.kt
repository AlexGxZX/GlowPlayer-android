package com.glow.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.Playlist
import com.glow.player.data.Track

/** Для какого трека открыто меню и откуда. */
data class MenuTarget(
    val track: Track,
    val playlistId: String? = null,
    val position: Int = -1,
    val fromPlayer: Boolean = false,
)

/** Действия, которые меню умеет вызывать. */
class TrackActions(
    val playNext: (Track) -> Unit,
    val addToQueue: (Track) -> Unit,
    val toggleFavorite: (Track) -> Unit,
    val addToPlaylist: (Playlist, Track) -> Unit,
    val newPlaylistWith: (Track) -> Unit,
    val removeFromPlaylist: (String, Int) -> Unit,
    val pickCover: (List<Track>) -> Unit,
    val clearCover: (List<Track>) -> Unit,
    val albumOf: (Track) -> List<Track>,
    val openSleepTimer: () -> Unit,
    val openEqualizer: () -> Unit,
    val showInfo: (Track) -> Unit,
    val editInfo: (Track) -> Unit,
    val openVisualizer: () -> Unit,
    val startSelection: (Track) -> Unit,
    val openLyrics: () -> Unit,
    val startRadio: (Track) -> Unit = {},
    val rate: (Track, Int) -> Unit = { _, _ -> },
    val openSpeed: () -> Unit = {},
    val markAB: () -> Unit = {},
    val openBookmarks: () -> Unit = {},
    val openOutput: () -> Unit = {},
    val online: Boolean = true,
    val fetchLyrics: (Track) -> Unit = {},
    val fetchCover: (Track) -> Unit = {},
    /** type: RingtoneManager.TYPE_RINGTONE / TYPE_NOTIFICATION / TYPE_ALARM */
    val setAsSound: (Track, Int) -> Unit = { _, _ -> },
    val share: (Track) -> Unit = {},
    /** 2.3: карточка «Сейчас играет» для сторис. */
    val storyCard: (Track) -> Unit = {},
    /** 2.4: на телефоне есть видео с этой песней — клип. */
    val hasClip: (Track) -> Boolean = { false },
    val openClip: (Track) -> Unit = {},
    /** Удалить файлы с телефона (сначала спросит подтверждение). */
    val deleteTracks: (List<Track>) -> Unit = {},
    /** 1.10: открыть экран альбома / исполнителя трека. */
    val openAlbum: (Track) -> Unit = {},
    val openArtist: (Track) -> Unit = {},
    /** 1.13: открыть аудиоредактор для трека. */
    val openEditor: (Track) -> Unit = {},
)

/** Общая «шторка» снизу со стилем текущей темы. */
@Composable
fun BottomPanel(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible,
            enter = slideInVertically(tween(if (ui.animations) 260 else 0)) { it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(if (ui.animations) 200 else 0)) { it } + fadeOut(tween(120)),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(10.dp)
                    .panelSurface(t.cardShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .heightIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 10.dp),
                content = content,
            )
        }
    }
}

@Composable
fun TrackMenu(
    ratings: Map<Long, Int> = emptyMap(),
    target: MenuTarget?,
    playlists: List<Playlist>,
    favorites: Set<String>,
    customCovers: Set<Long>,
    actions: TrackActions,
    onDismiss: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    var choosingPlaylist by remember { mutableStateOf(false) }
    var choosingSound by remember { mutableStateOf(false) }
    LaunchedEffect(target) { choosingPlaylist = false; choosingSound = false }

    // Запоминаем последний трек, чтобы содержимое не пропадало во время анимации закрытия.
    val holder = remember { arrayOfNulls<MenuTarget>(1) }
    if (target != null) holder[0] = target
    val shown = target ?: holder[0]

    BottomPanel(visible = target != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        val track = shown.track
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArt(track, Modifier.size(52.dp), if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp), size = 144)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Оценка 1–5 звёзд прямо в меню трека.
        Stars(ratings[track.id] ?: 0, { actions.rate(track, it) }, Modifier.padding(horizontal = 12.dp))
        // 2.5: из плеера в меню идут чаще всего за этим — плитки сразу под рукой, а не после трёх экранов прокрутки.
        if (shown.fromPlayer && !choosingPlaylist && !choosingSound) {
            val ym = com.glow.player.data.Yandex.isYm(track)
            MenuTiles(
                listOfNotNull(
                    MenuTile(Icons.Rounded.Bedtime, "Таймер сна", actions.openSleepTimer),
                    MenuTile(Icons.Rounded.GraphicEq, "Эквалайзер", actions.openEqualizer),
                    MenuTile(Icons.Rounded.SpeakerGroup, "Выход звука", actions.openOutput),
                    MenuTile(Icons.Rounded.FormatQuote, "Текст", actions.openLyrics),
                    if (ym) null else MenuTile(Icons.Rounded.Speed, "Скорость", actions.openSpeed),
                    if (ym) null else MenuTile(Icons.Rounded.Repeat, "Отрезок A–B", actions.markAB),
                    if (ym) null else MenuTile(Icons.Rounded.Bookmarks, "Закладки", actions.openBookmarks),
                    MenuTile(Icons.Rounded.AutoAwesome, "Визуализатор", actions.openVisualizer),
                ),
                onDismiss,
            )
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))

        if (choosingPlaylist) {
            MenuItem(Icons.Rounded.Add, "Новый плейлист…") {
                actions.newPlaylistWith(track)
                onDismiss()
            }
            playlists.forEach { p ->
                val already = track.id in p.trackIds
                MenuItem(Icons.Rounded.QueueMusic, p.name, subtitle = if (already) "Уже в плейлисте" else tracksWord(p.trackIds.size), enabled = !already) {
                    actions.addToPlaylist(p, track)
                    onDismiss()
                }
            }
            return@BottomPanel
        }
        if (choosingSound) {
            MenuItem(Icons.Rounded.Call, "Мелодия звонка") { actions.setAsSound(track, android.media.RingtoneManager.TYPE_RINGTONE); onDismiss() }
            MenuItem(Icons.Rounded.Notifications, "Звук уведомлений") { actions.setAsSound(track, android.media.RingtoneManager.TYPE_NOTIFICATION); onDismiss() }
            MenuItem(Icons.Rounded.Alarm, "Системный будильник") { actions.setAsSound(track, android.media.RingtoneManager.TYPE_ALARM); onDismiss() }
            return@BottomPanel
        }

        val liked = track.id.toString() in favorites
        // 2.2: трек Яндекс Музыки — файла на телефоне нет: только очередь, лайк в Яндексе и волна по треку.
        if (com.glow.player.data.Yandex.isYm(track)) {
            if (!shown.fromPlayer) MenuItem(Icons.Rounded.SkipNext, "Играть следующим") { actions.playNext(track); onDismiss() }
            MenuItem(Icons.Rounded.QueueMusic, "В конец очереди") { actions.addToQueue(track); onDismiss() }
            MenuItem(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Убрать лайк в Яндексе" else "Лайк в Яндекс Музыке") {
                actions.toggleFavorite(track); onDismiss()
            }
            MenuItem(Icons.Rounded.Radio, "Волна по треку", "Яндекс Музыка подберёт похожее") { onDismiss(); actions.startRadio(track) }
            return@BottomPanel
        }
        if (!shown.fromPlayer) {
            MenuItem(Icons.Rounded.SkipNext, "Играть следующим") { actions.playNext(track); onDismiss() }
        }
        MenuItem(Icons.Rounded.QueueMusic, "В конец очереди") { actions.addToQueue(track); onDismiss() }
        MenuItem(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Убрать из избранного" else "В избранное") {
            actions.toggleFavorite(track); onDismiss()
        }
        if (remember(track.id) { actions.hasClip(track) }) {
            MenuItem(Icons.Rounded.Movie, "Смотреть клип", "С того же места, потом песня продолжится") { onDismiss(); actions.openClip(track) }
        }
        MenuItem(Icons.Rounded.PlaylistAdd, "Добавить в плейлист") { choosingPlaylist = true }
        MenuItem(Icons.Rounded.Album, "Открыть альбом", subtitle = track.album.ifBlank { null }) { onDismiss(); actions.openAlbum(track) }
        if (track.artist.isNotBlank()) MenuItem(Icons.Rounded.Person, "Открыть исполнителя", subtitle = track.artist) { onDismiss(); actions.openArtist(track) }
        if (!shown.fromPlayer && shown.playlistId == null) {
            MenuItem(Icons.Rounded.CheckCircle, "Выбрать несколько") { onDismiss(); actions.startSelection(track) }
        }
        if (shown.playlistId != null && shown.position >= 0) {
            MenuItem(Icons.Rounded.Delete, "Убрать из этого плейлиста") {
                actions.removeFromPlaylist(shown.playlistId, shown.position); onDismiss()
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))
        MenuItem(Icons.Rounded.Image, "Своя обложка для трека") { actions.pickCover(listOf(track)); onDismiss() }
        MenuItem(Icons.Rounded.Album, "Своя обложка для всего альбома", subtitle = track.album.ifBlank { null }) {
            actions.pickCover(actions.albumOf(track)); onDismiss()
        }
        if (track.id in customCovers) {
            MenuItem(Icons.Rounded.Restore, "Вернуть обложку из файла") {
                actions.clearCover(actions.albumOf(track).filter { it.id in customCovers }.ifEmpty { listOf(track) }); onDismiss()
            }
        }
        if (actions.online) {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))
            MenuItem(Icons.Rounded.FormatQuote, "Найти текст в интернете", "Несколько баз на выбор · сохранится на устройстве") { onDismiss(); actions.fetchLyrics(track) }
            MenuItem(Icons.Rounded.CloudDownload, "Найти обложку в интернете", "Cover Art Archive · для всего альбома") { onDismiss(); actions.fetchCover(track) }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))
        MenuItem(Icons.Rounded.Share, "Карточка для сторис", "«Сейчас играет» · Instagram, Telegram, VK") { onDismiss(); actions.storyCard(track) }
        MenuItem(Icons.Rounded.Share, "Поделиться файлом") { onDismiss(); actions.share(track) }
        MenuItem(Icons.Rounded.MusicNote, "Поставить на звонок…", "Звонок, уведомления или будильник") { choosingSound = true }
        MenuItem(Icons.Rounded.Radio, "Радио по треку") { onDismiss(); actions.startRadio(track) }
        MenuItem(Icons.Rounded.Info, "Информация о файле") { onDismiss(); actions.showInfo(track) }
        MenuItem(Icons.Rounded.Edit, "Изменить название, исполнителя…") { onDismiss(); actions.editInfo(track) }
        if (!track.isCue) MenuItem(Icons.Rounded.ContentCut, "Аудиоредактор", "Обрезать, вырезать, затухания · сохранит копию") { onDismiss(); actions.openEditor(track) }
        // Удаление — последним, подальше от частых пунктов.
        if (!track.isCue) MenuItem(Icons.Rounded.Delete, "Удалить с телефона", "Файл удалится насовсем", danger = true) { onDismiss(); actions.deleteTracks(listOf(track)) }
    }
}

private class MenuTile(val icon: ImageVector, val title: String, val run: () -> Unit)

/** Плитки быстрых действий, по четыре в ряд. */
@Composable
private fun MenuTiles(tiles: List<MenuTile>, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = RoundedCornerShape(if (t.radius == 0.dp) 0.dp else 16.dp)
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Пиксельный шрифт вдвое шире: по две плитки, иначе подписи обрываются.
        val cols = if (pixelUi()) 2 else 4
        tiles.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m ->
                    Column(
                        Modifier.weight(1f).height(64.dp).clip(shape).background(t.surface)
                            .clickable(role = Role.Button) { onDismiss(); m.run() }.padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(m.icon, contentDescription = null, tint = ui.accentText, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(5.dp))
                        FitText(m.title, color = t.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 2.5: вопрос перед тем, чего не вернуть. */
data class ConfirmRequest(val title: String, val text: String, val confirm: String, val onConfirm: () -> Unit)

@Composable
fun ConfirmDialog(request: ConfirmRequest?, onDismiss: () -> Unit) {
    val t = LocalUi.current.t
    val holder = remember { arrayOfNulls<ConfirmRequest>(1) }
    if (request != null) holder[0] = request
    val shown = request ?: holder[0]
    BottomPanel(visible = request != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(shown.title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(shown.text, color = t.muted, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TipButton("Отмена", primary = false, Modifier.weight(1f), onDismiss)
                TipButton(shown.confirm, primary = true, Modifier.weight(1f)) { shown.onConfirm(); onDismiss() }
            }
        }
    }
}

@Composable
fun MenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val color = when {
        !enabled -> t.muted.copy(alpha = 0.5f)
        danger -> Color(0xFFFF6B6B)
        else -> t.text
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled && !danger) t.muted else color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (ui.style == AppStyle.SWISS) title.uppercase() else title,
                color = color,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) Text(subtitle, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Запрос на ввод имени (создать / переименовать плейлист). */
data class NameRequest(val title: String, val initial: String, val confirm: String, val onConfirm: (String) -> Unit)

@Composable
fun NameDialog(request: NameRequest?, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val holder = remember { arrayOfNulls<NameRequest>(1) }
    if (request != null) holder[0] = request
    val shown = request ?: holder[0]
    var text by remember(request) { mutableStateOf(request?.initial ?: "") }
    val focus = remember { FocusRequester() }

    BottomPanel(visible = request != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        LaunchedEffect(request) { if (request != null) runCatching { focus.requestFocus() } }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(shown.title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp))
                    .background(t.surface)
                    .border(1.dp, ui.accent.copy(alpha = 0.6f), if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) Text("Название", color = t.muted, fontSize = 16.sp)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(60) },
                    singleLine = true,
                    textStyle = TextStyle(color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(ui.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(t.surface)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Text("Отмена", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(t.primaryButton)
                        .clickable(role = Role.Button) {
                            shown.onConfirm(text)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(shown.confirm, color = t.onPrimaryButton, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}

/** Подтверждение удаления файлов с телефона. */
@Composable
fun DeleteFilesDialog(tracks: List<Track>?, onConfirm: (List<Track>) -> Unit, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val holder = remember { arrayOfNulls<List<Track>>(1) }
    if (tracks != null) holder[0] = tracks
    val shown = tracks ?: holder[0]
    val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp)
    BottomPanel(visible = tracks != null, onDismiss = onDismiss) {
        if (shown.isNullOrEmpty()) return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            val title = if (shown.size == 1) "Удалить «${shown[0].title}»?" else "Удалить ${tracksWord(shown.size)}?"
            Text(title, color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            val mb = shown.distinctBy { it.uri }.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
            val sizeText = if (mb > 0) " Освободится %.1f МБ.".format(mb) else ""
            Text("Файлы удалятся с телефона насовсем, вернуть их нельзя. Они пропадут из плейлистов и очереди.$sizeText", color = t.muted, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(48.dp).clip(shape).background(t.surface).clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Text("Отмена", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier.weight(1f).height(48.dp).clip(shape).background(Color(0xFFD32F2F))
                        .clickable(role = Role.Button) { onConfirm(shown); onDismiss() },
                    contentAlignment = Alignment.Center,
                ) { Text("Удалить", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}

/** Панель «Информация о файле». Для играющего трека добавляет данные декодера. */
@Composable
fun FileInfoPanel(
    track: Track?,
    stream: com.glow.player.playback.StreamInfo?,
    onDismiss: () -> Unit,
    features: com.glow.player.data.TrackFeatures? = null,
    mood: com.glow.player.data.Mood? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val holder = remember { arrayOfNulls<Track>(1) }
    if (track != null) holder[0] = track
    val shown = track ?: holder[0]
    BottomPanel(visible = track != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        val live = stream?.takeIf { it.mediaId == shown.id.toString() }
        val format = formatName(live?.mime ?: shown.mime)
        val bitrate = live?.bitrate?.takeIf { it > 0 }?.let { it / 1000 }
            ?: if (shown.durationMs > 0 && shown.sizeBytes > 0) (shown.sizeBytes * 8 / shown.durationMs).toInt() else null
        val rows = buildList {
            add("Название" to shown.title)
            add("Исполнитель" to shown.artist)
            if (shown.album.isNotBlank()) add("Альбом" to shown.album)
            if (shown.genre.isNotBlank()) add("Жанр" to shown.genre)
            add("Длительность" to formatTime(shown.durationMs))
            add("Формат" to format)
            if (live != null && live.sampleRate > 0) add("Частота" to "%.1f кГц".format(live.sampleRate / 1000f))
            if (live != null && live.channels > 0) add("Каналы" to if (live.channels == 2) "Стерео" else if (live.channels == 1) "Моно" else "${live.channels}")
            if (bitrate != null) add("Битрейт" to "$bitrate кбит/с" + if (live?.bitrate?.takeIf { it > 0 } == null) " (примерно)" else "")
            if (shown.sizeBytes > 0) add("Размер" to "%.1f МБ".format(shown.sizeBytes / 1_048_576f))
            add("Папка" to shown.folderPath)
            if (live != null) add("ReplayGain" to (live.replayGainDb?.let { "%+.2f дБ".format(it) } ?: "нет тега"))
            if (mood != null) add("Настроение" to mood.title)
            if (features != null && features.bpm > 0f) add("Темп" to "≈ ${features.bpm.toInt()} BPM")
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Информация о файле", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            if (live == null) {
                Text("Включи трек, чтобы увидеть частоту, каналы и точный битрейт", color = t.muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(k, color = t.muted, fontSize = 14.sp, modifier = Modifier.width(120.dp))
                    Text(v, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun formatName(mime: String?): String = when {
    mime == null || mime.isBlank() -> "—"
    "flac" in mime -> "FLAC"
    "mpeg" in mime || "mp3" in mime -> "MP3"
    "opus" in mime -> "OPUS"
    "vorbis" in mime || "ogg" in mime -> "OGG Vorbis"
    "wav" in mime || "raw" in mime -> "WAV"
    "mp4a" in mime || "aac" in mime || "mp4" in mime || "m4a" in mime -> "AAC / M4A"
    "alac" in mime -> "ALAC"
    else -> mime.substringAfter('/').uppercase()
}

/** Редактор информации о треке. Меняет то, что видишь в Glow; сам файл не трогает. */
@Composable
fun EditInfoPanel(
    track: Track?,
    original: Track?,
    onSave: (title: String, artist: String, album: String, genre: String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    onWriteFile: ((com.glow.player.data.TagWriter.Fields) -> Unit)? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val holder = remember { arrayOfNulls<Track>(1) }
    if (track != null) holder[0] = track
    val shown = track ?: holder[0]
    var title by remember(track) { mutableStateOf(track?.title ?: "") }
    var artist by remember(track) { mutableStateOf(track?.artist ?: "") }
    var album by remember(track) { mutableStateOf(track?.album ?: "") }
    var genre by remember(track) { mutableStateOf(track?.genre ?: "") }
    var albumArtist by remember(track) { mutableStateOf(track?.albumArtist ?: "") }
    var year by remember(track) { mutableStateOf(track?.year?.takeIf { it > 0 }?.toString() ?: "") }
    var trackNo by remember(track) { mutableStateOf(track?.trackInDisc?.takeIf { it > 0 }?.toString() ?: "") }
    var disc by remember(track) { mutableStateOf(track?.let { if (it.trackNumber >= 1000) it.disc.toString() else "" } ?: "") }
    var more by remember(track) { mutableStateOf(false) }

    BottomPanel(visible = track != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Изменить информацию", color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Меняется только в Glow и в шторке — сам файл остаётся как был", color = t.muted, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            EditField("Название", title, original?.title) { title = it }
            EditField("Исполнитель", artist, original?.artist) { artist = it }
            EditField("Альбом", album, original?.album) { album = it }
            EditField("Жанр", genre, original?.genre) { genre = it }
            if (onWriteFile != null) {
                Text(
                    if (more) "Скрыть дополнительные поля" else "Ещё поля для файла: исполнитель альбома, год, номер",
                    color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { more = !more }.padding(vertical = 8.dp),
                )
                if (more) {
                    EditField("Исполнитель альбома", albumArtist, original?.albumArtist) { albumArtist = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { EditField("Год", year, null) { year = it.filter(Char::isDigit).take(4) } }
                        Box(Modifier.weight(1f)) { EditField("Трек", trackNo, null) { trackNo = it.filter(Char::isDigit).take(3) } }
                        Box(Modifier.weight(1f)) { EditField("Диск", disc, null) { disc = it.filter(Char::isDigit).take(2) } }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(t.surface)
                        .clickable(role = Role.Button) {
                            onReset()
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("Как в файле", color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .background(t.primaryButton)
                        .clickable(role = Role.Button) {
                            onSave(title, artist, album, genre)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("Сохранить", color = t.onPrimaryButton, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold) }
            }
            if (onWriteFile != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .border(1.dp, ui.accent, if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp))
                        .clickable(role = Role.Button) {
                            onWriteFile(com.glow.player.data.TagWriter.Fields(title, artist, album, genre, albumArtist, year, trackNo, disc))
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("Записать в сам файл", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Text(
                    "Теги изменятся в файле — их увидят и другие плееры, и Glow на ПК. Android спросит разрешение",
                    color = t.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun EditField(label: String, value: String, original: String?, onChange: (String) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(label, color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(t.surface)
                .border(1.dp, t.line, shape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text(original?.ifBlank { null } ?: "—", color = t.muted, fontSize = 15.sp)
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(120)) },
                singleLine = true,
                textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(ui.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
