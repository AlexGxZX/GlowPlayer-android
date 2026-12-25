package com.glow.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.Playlist
import com.glow.player.data.Track

/** Состояние множественного выбора. Живёт в App, чтобы его можно было включить из меню трека. */
class SelectionState(val ids: SnapshotStateList<Long>) {
    var active by mutableStateOf(false)

    fun start(first: Long? = null) {
        active = true
        ids.clear()
        if (first != null) ids += first
    }

    fun toggle(id: Long) {
        if (id in ids) ids.remove(id) else ids += id
    }

    fun clear() {
        active = false
        ids.clear()
    }
}

/** Кружок с галочкой. */
@Composable
fun CheckMark(checked: Boolean, disabled: Boolean = false) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else CircleShape
    val scale by animateFloatAsState(if (checked) 1f else 0.85f, tween(if (ui.animations) 150 else 0), label = "check")
    Box(
        Modifier
            .size(26.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(if (checked) (if (disabled) t.muted else ui.accent) else Color.Transparent)
            .border(2.dp, if (checked) Color.Transparent else t.muted.copy(alpha = 0.6f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                Icons.Rounded.Check, contentDescription = null,
                tint = if (ui.accent.luminance() > 0.55f) Color.Black else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Верхняя панель режима выбора. */
@Composable
fun SelectionTopBar(count: Int, allSelected: Boolean, onSelectAll: () -> Unit, onCancel: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(Icons.Rounded.Close, "Отменить выбор", onCancel, background = t.surface)
        Text(
            if (count == 0) "Отметь треки" else "Выбрано: $count",
            color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        Text(
            if (allSelected) "Снять все" else "Все",
            color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(role = Role.Button, onClick = onSelectAll).tapHeight(48.dp).padding(12.dp),
        )
    }
}

/** Нижняя панель действий для выбранных треков. */
@Composable
fun SelectionActions(
    count: Int,
    onAddToPlaylist: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    onTags: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val ui = LocalUi.current
    val t = ui.t
    val enabled = count > 0
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(12.dp)
            .then(if (ui.mGlass) Modifier.liquidGlass(shape) else Modifier.panelSurface(shape))
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        ActionButton(Icons.Rounded.PlaylistAdd, "В плейлист", enabled, highlight = true, onClick = onAddToPlaylist)
        ActionButton(Icons.Rounded.SkipNext, "Следующими", enabled, onClick = onPlayNext)
        ActionButton(Icons.Rounded.QueueMusic, "В очередь", enabled, onClick = onAddToQueue)
        ActionButton(Icons.Rounded.Favorite, "В избранное", enabled, onClick = onFavorite)
        if (onTags != null) ActionButton(Icons.Rounded.Edit, "Теги", enabled, onClick = onTags)
        if (onDelete != null) ActionButton(Icons.Rounded.Delete, "Удалить", enabled, onClick = onDelete)
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, enabled: Boolean, highlight: Boolean = false, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val color = when {
        !enabled -> t.muted.copy(alpha = 0.4f)
        highlight -> ui.accentText
        else -> t.text
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** Выбор плейлиста для нескольких треков сразу. */
@Composable
fun PlaylistPickerPanel(
    tracks: List<Track>?,
    playlists: List<Playlist>,
    onPick: (Playlist) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val holder = remember { arrayOfNulls<List<Track>>(1) }
    if (tracks != null) holder[0] = tracks
    val shown = tracks ?: holder[0]
    BottomPanel(visible = tracks != null, onDismiss = onDismiss) {
        if (shown == null) return@BottomPanel
        Text(
            "Добавить ${tracksWord(shown.size)} в плейлист",
            color = t.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        MenuItem(Icons.Rounded.Add, "Новый плейлист…") {
            onNew()
            onDismiss()
        }
        playlists.forEach { p ->
            val ids = p.trackIds.toHashSet()
            val already = shown.count { it.id in ids }
            MenuItem(
                Icons.Rounded.QueueMusic, p.name,
                subtitle = when {
                    already == shown.size -> "Все уже там"
                    already > 0 -> "${tracksWord(p.trackIds.size)} · $already из выбранных уже там"
                    else -> tracksWord(p.trackIds.size)
                },
                enabled = already < shown.size,
            ) {
                onPick(p)
                onDismiss()
            }
        }
    }
}

/**
 * Экран «Добавить треки» в плейлист: вся медиатека с поиском и галочками.
 * Уже добавленные отмечены серым.
 */
@Composable
fun PickTracksScreen(
    playlist: Playlist,
    tracks: List<Track>,
    onAdd: (List<Track>) -> Unit,
    onBack: () -> Unit,
    allPlaylists: List<Playlist> = emptyList(),
) {
    val ui = LocalUi.current
    val t = ui.t
    var query by rememberSaveable { mutableStateOf("") }
    var onlyUnlisted by rememberSaveable { mutableStateOf(false) }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<Long>() }
    val existing = remember(playlist.trackIds) { playlist.trackIds.toHashSet() }
    val listedAnywhere = remember(allPlaylists) { allPlaylists.flatMap { it.trackIds }.toHashSet() }
    val filtered = remember(tracks, query, onlyUnlisted, listedAnywhere) {
        val q = query.trim()
        val base = if (onlyUnlisted) tracks.filter { it.id !in listedAnywhere } else tracks
        if (q.isEmpty()) base else base.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
        }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize()) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent) else AmbientBackdrop(ui.accent, ui.glow * 0.5f)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 12.dp, bottom = 140.dp),
        ) {
            item(key = "head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Rounded.ArrowBack, "Назад", onBack, background = t.surface)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Добавить треки", color = t.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text("в «${playlist.name}»", color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val selectable = filtered.filter { it.id !in existing }
                    val all = selectable.isNotEmpty() && selectable.all { it.id in picked }
                    Text(
                        if (all) "Снять все" else "Все",
                        color = ui.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable(role = Role.Button) {
                                if (all) picked.removeAll(selectable.map { it.id }.toSet())
                                else selectable.forEach { if (it.id !in picked) picked += it.id }
                            }
                            .padding(12.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(shape)
                        .background(t.surface)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = t.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Поиск", color = t.muted, fontSize = 15.sp)
                        BasicTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(ui.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                FilterChip(
                    label = "Только без плейлиста",
                    on = onlyUnlisted,
                ) { onlyUnlisted = !onlyUnlisted }
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(
                        if (onlyUnlisted) "Все треки уже разложены по плейлистам" else "Ничего не найдено",
                        color = t.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(filtered, key = { it.id }, contentType = { "pick" }) { tr ->
                val already = tr.id in existing
                val checked = already || tr.id in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !already) { if (tr.id in picked) picked.remove(tr.id) else picked += tr.id },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(tr, Modifier.size(46.dp), if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp), size = 144)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr.title, color = if (already) t.muted else t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (already) "Уже в плейлисте" else tr.artist, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    CheckMark(checked, disabled = already)
                }
            }
        }

        val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(28.dp)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .height(56.dp)
                .clip(shape)
                .background(if (picked.isEmpty()) t.surface else t.primaryButton)
                .clickable(enabled = picked.isNotEmpty(), role = Role.Button) {
                    val ids = picked.toHashSet()
                    onAdd(tracks.filter { it.id in ids })
                    onBack()
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (picked.isEmpty()) "Отметь треки" else "Добавить ${tracksWord(picked.size)}",
                color = if (picked.isEmpty()) t.muted else t.onPrimaryButton,
                fontSize = 16.sp, fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}
