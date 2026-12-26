package com.glow.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.MainViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import com.glow.player.PlayerUi
import com.glow.player.SmartKind
import com.glow.player.data.Playlist
import com.glow.player.data.AlbumLayout
import com.glow.player.data.Mood
import com.glow.player.data.TrackDensity
import com.glow.player.data.TrackSort
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glow.player.data.AppStyle
import com.glow.player.data.Track

enum class LibTab(val label: String) {
    HOME("Главная"),
    TRACKS("Треки"),
    PLAYLISTS("Плейлисты"),
    FAVORITES("Избранное"),
    ALBUMS("Альбомы"),
    ARTISTS("Исполнители"),
    GENRES("Жанры"),
    FOLDERS("Папки"),
}

data class Group(val key: String, val title: String, val subtitle: String, val tracks: List<Track>)

@Composable
fun LibraryScreen(
    vm: MainViewModel,
    tracks: List<Track>,
    loading: Boolean,
    player: PlayerUi,
    favorites: Set<String>,
    playlists: List<Playlist>,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenSmart: (SmartKind) -> Unit,
    onCreatePlaylist: () -> Unit,
    onTrackMenu: (MenuTarget) -> Unit,
    albumLayout: AlbumLayout = AlbumLayout.GRID2,
    density: TrackDensity = TrackDensity.NORMAL,
    artistCircles: Boolean = true,
    moodCounts: Map<Mood, Int> = emptyMap(),
    analyzed: Int = 0,
    onOpenMood: (Mood) -> Unit = {},
    selection: SelectionState? = null,
    onPickPlaylistFor: (List<Track>) -> Unit = {},
    trackSort: TrackSort = TrackSort.ADDED,
    onSortChange: (TrackSort) -> Unit = {},
    playCounts: Map<Long, Int> = emptyMap(),
    lyricsIndex: Map<Long, String> = emptyMap(),
    history: List<com.glow.player.data.PlayEvent> = emptyList(),
    skips: Map<Long, Int> = emptyMap(),
    ratings: Map<Long, Int> = emptyMap(),
    onOpenCustomSmart: (String) -> Unit = {},
    onOpenSmartBuilder: () -> Unit = {},
    onOpenMoments: () -> Unit = {},
    onDeleteTracks: (List<Track>) -> Unit = {},
    /** 1.10: нажатие на альбом, исполнителя, жанр или папку открывает их экран. */
    onOpenGroup: (String) -> Unit = {},
    /** 1.14: экран правил Glow Flow (виджет на главной). */
    onOpenFlow: () -> Unit = {},
    onOpenYandex: () -> Unit = {},
    onOpenVideos: () -> Unit = {},
    onOpenVideo: () -> Unit = {},
) {
    val ui = LocalUi.current
    val t = ui.t
    // Долгое нажатие на альбом, исполнителя, жанр или папку открывает меню группы.
    var groupMenu by remember { mutableStateOf<Group?>(null) }
    var tab by rememberSaveable { mutableStateOf(LibTab.HOME) }
    var query by rememberSaveable { mutableStateOf("") }

    // Нормализованные строки для нечёткого поиска считаются один раз на медиатеку и в фоне.
    val normIndex by androidx.compose.runtime.produceState(emptyMap<Long, String>(), tracks) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            tracks.associate { it.id to com.glow.player.data.Fuzzy.norm("${it.title} ${it.artist} ${it.album}") }
        }
    }
    // Поиск — в фоне и с маленькой паузой после ввода: набор текста не подтормаживает.
    val filtered by androidx.compose.runtime.produceState(tracks, tracks, query, lyricsIndex, normIndex) {
        val q = query.trim()
        if (q.isEmpty()) { value = tracks; return@produceState }
        kotlinx.coroutines.delay(120)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val ql = q.lowercase()
            val nq = com.glow.player.data.Fuzzy.norm(q)
            tracks.filter {
                it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) ||
                    // Поиск по словам из песен, которые Glow уже видел.
                    (q.length >= 3 && lyricsIndex[it.id]?.contains(ql) == true) ||
                    // Нечёткий поиск: опечатки и транслит.
                    com.glow.player.data.Fuzzy.matchesNormalized(nq, normIndex[it.id] ?: com.glow.player.data.Fuzzy.norm("${it.title} ${it.artist} ${it.album}"))
            }
        }
    }
    // Фильтр «Без плейлиста»: только треки, которых нет ни в одном своём плейлисте.
    var onlyUnlisted by rememberSaveable { mutableStateOf(false) }
    val listedIds = remember(playlists) { playlists.flatMap { it.trackIds }.toHashSet() }
    // Счётчики и оценки влияют на список только при сортировке по ним — иначе не пересортировываем после каждого прослушивания.
    val sortPlays = if (trackSort == TrackSort.PLAYS || trackSort == TrackSort.RATING) playCounts else null
    val sortRatings = if (trackSort == TrackSort.RATING) ratings else null
    // 2.5: и лайк тоже — он нужен только в «Избранном». Большую медиатеку сортируем в фоне.
    val favTab = tab == LibTab.FAVORITES
    val big = filtered.size > 1500
    val list = rememberHeavy(
        "tracks", big && trackSort != TrackSort.ADDED, favTab, emptyList(),
        filtered, if (favTab) favorites else null, if (onlyUnlisted) listedIds else null, trackSort, sortPlays, sortRatings,
    ) {
        val base = if (favTab) filtered.filter { it.id.toString() in favorites } else filtered
        val f = if (onlyUnlisted) base.filter { it.id !in listedIds } else base
        when (trackSort) {
            TrackSort.ADDED -> f
            TrackSort.TITLE -> f.sortedByText { listOf(it.title) }
            TrackSort.ARTIST -> f.sortedByText { listOf(it.artist, it.album) }
            TrackSort.ALBUM -> f.sortedByText { listOf(it.album) }
            TrackSort.DURATION -> f.sortedByDescending { it.durationMs }
            TrackSort.PLAYS -> f.sortedByDescending { playCounts[it.id] ?: 0 }
            TrackSort.RATING -> f.sortedWith(compareByDescending<Track> { ratings[it.id] ?: 0 }.thenByDescending { playCounts[it.id] ?: 0 })
        }
    }
    val groups = rememberHeavy("groups", big, tab, emptyList<Group>(), filtered, tab) {
        when (tab) {
            // 1.11: альбомы с одним названием в одной папке склеиваются (Android иногда дробит файлы без тегов).
            LibTab.ALBUMS -> albumGroups(filtered).map { v -> val k = v.first().albumId
                // Альбом играет по номерам треков из тегов, а не по дате файлов.
                val ordered = v.sortedWith(compareBy({ it.trackNumber }, { it.title }))
                val year = v.firstOrNull { it.year > 0 }?.year
                // Сборник: у треков разные исполнители — показываем исполнителя альбома или «Разные исполнители».
                val who = v.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist
                    ?: if (v.map { it.artist }.distinct().size > 2) "Разные исполнители" else v.first().artist
                val discs = v.map { it.disc }.distinct().size
                Group(
                    "al$k", v.first().album.ifBlank { "Без альбома" },
                    listOfNotNull(who, year?.toString(), if (discs > 1) "$discs диска" else null, tracksWord(v.size)).joinToString(" · "),
                    ordered,
                )
            }.sortedBy { it.title.lowercase() }
            LibTab.ARTISTS -> filtered.groupBy { it.artist }.map { (k, v) ->
                Group("ar$k", k, tracksWord(v.size), v)
            }.sortedBy { it.title.lowercase() }
            LibTab.GENRES -> filtered.groupBy { it.genre.ifBlank { "Без жанра" } }.map { (k, v) ->
                Group("ge$k", k, tracksWord(v.size), v)
            }.sortedBy { it.title.lowercase() }
            LibTab.FOLDERS -> filtered.groupBy { it.folder }.map { (k, v) ->
                Group("fo$k", k, tracksWord(v.size) + " · " + durationWord(v.sumOf { it.durationMs }), v)
            }.sortedBy { it.title.lowercase() }
            else -> emptyList()
        }
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val currentId = player.current?.id
    val isPlaying = player.isPlaying
    // На «Главной» поиск сразу показывает треки.
    val homeFeed = tab == LibTab.HOME && query.isBlank()
    val isTrackTab = tab == LibTab.TRACKS || tab == LibTab.FAVORITES || (tab == LibTab.HOME && !homeFeed)
    val selecting = selection?.active == true && isTrackTab
    // 2.5: «Назад» сначала очищает поиск, потом возвращает на первую вкладку и только затем закрывает Glow.
    BackHandler(enabled = tab != LibTab.HOME) { tab = LibTab.HOME }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    if (selection != null) {
        BackHandler(enabled = selection.active) { selection.clear() }
        LaunchedEffect(isTrackTab) { if (!isTrackTab) selection.clear() }
    }

    // Настоящее размытие под стеклянным мини-плеером (Glass, Android 12+).
    val haze = remember { HazeState() }
    val blur = ui.canBlur
    val mg = ui.mGlass
    val nav = ui.bottomNav
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Тур просит нужную вкладку и начало списка.
    LaunchedEffect(Tour.tab) {
        val want = Tour.tab ?: return@LaunchedEffect
        query = ""
        tab = want
        // Сначала новый список должен появиться, иначе прокрутка достанется прежнему.
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        listState.scrollToItem(0)
    }
    // Стеклянная шапка появляется, когда крупный заголовок уехал за экран.
    val scrolled by remember { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    // 1.14: при возврате на экран и смене трека — показать играющий трек (не в плитке).
    val trackIds = remember(list, isTrackTab) { if (isTrackTab) list.map { it.id } else emptyList() }
    KeepCurrentInView(listState, trackIds, currentId, enabled = isTrackTab && !homeFeed && ui.look.rowKind != com.glow.player.data.RowKind.TILE)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (blur) Modifier.hazeSource(haze) else Modifier)) {
        if (ui.style == AppStyle.GLASS) GlassBackdrop(ui.accent)
        else AmbientBackdrop(ui.accent, ui.glow * 0.6f)

        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 20.dp, bottom = BottomInset + 40.dp + if (nav) GlassNavHeight else 0.dp),
        ) {
            item(key = "header", contentType = "header") {
                // Режим одной руки: шапка опускается в зону большого пальца.
                if (ui.oneHand) Spacer(Modifier.height((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.24f).dp))
                if (selecting && selection != null) {
                    val allIds = list.map { it.id }
                    SelectionTopBar(
                        count = selection.ids.size,
                        allSelected = allIds.isNotEmpty() && selection.ids.containsAll(allIds),
                        onSelectAll = {
                            if (selection.ids.containsAll(allIds)) selection.ids.clear()
                            else allIds.forEach { if (it !in selection.ids) selection.ids += it }
                        },
                        onCancel = { selection.clear() },
                    )
                } else {
                    // Ночные стили: кот на краю, луна или замок над заголовком.
                    if (ui.night) NightBanner(Modifier.fillMaxWidth().height(96.dp))
                    LibraryHeader(tab, tracks.size, onOpenSettings, onOpenStats)
                }
            }
            item(key = "search", contentType = "search") {
                Spacer(Modifier.height(16.dp))
                Box(Modifier.tourSpot("search")) { SearchField(query) { query = it } }
                // История поиска: запрос запоминается, когда пользователь остановился на нём.
                val searchSt by vm.settings.collectAsStateWithLifecycle()
                LaunchedEffect(query) {
                    val q = query.trim()
                    if (q.length >= 2) { kotlinx.coroutines.delay(1800); vm.rememberSearch(q) }
                }
                if (query.isBlank() && searchSt.searchHistory.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        searchSt.searchHistory.forEach { h -> FilterChip(h, false) { query = h } }
                        Text(
                            "Очистить", color = t.muted, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { vm.clearSearchHistory() }.padding(8.dp),
                        )
                    }
                }
            }
            // В Material Glass вкладки живут в плавающей стеклянной капсуле внизу.
            if (!nav) item(key = "tabs", contentType = "tabs") {
                Spacer(Modifier.height(14.dp))
                Box(Modifier.tourSpot("tabs")) { Tabs(tab) { tab = it } }
            }
            if (isTrackTab) item(key = "filters", contentType = "filters") {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        label = if (onlyUnlisted) "Без плейлиста · ${list.size}" else "Без плейлиста",
                        on = onlyUnlisted,
                    ) { onlyUnlisted = !onlyUnlisted }
                    var sortOpen by remember { mutableStateOf(false) }
                    Box {
                        FilterChip(label = "↕ " + I18n.tr(trackSort.title), on = trackSort != TrackSort.ADDED) { sortOpen = true }
                        androidx.compose.material3.DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            TrackSort.entries.forEach { s2 ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(s2.title, fontWeight = if (s2 == trackSort) FontWeight.ExtraBold else FontWeight.Normal) },
                                    onClick = {
                                        onSortChange(s2)
                                        sortOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (tab != LibTab.PLAYLISTS && !homeFeed) item(key = "actions", contentType = "actions") {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FitText(
                        if (isTrackTab) tracksWord(list.size) else "${groups.size}",
                        color = t.muted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        short = "${if (isTrackTab) list.size else groups.size}",
                        // Счётчик уступает место кнопкам, а не наоборот.
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isTrackTab && selection != null && !selecting) {
                            Text(
                                if (ui.style == AppStyle.SWISS) "ВЫБРАТЬ" else "Выбрать",
                                color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable(role = Role.Button) { selection.start() }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                            )
                        }
                        ShuffleButton { vm.shuffleAll(if (tab == LibTab.FAVORITES) list else filtered) }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            if (tracks.isEmpty() && loading) {
                item(key = "skeleton") { SkeletonRows() }
            } else if (tracks.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (loading) "Ищу музыку на устройстве…" else "Музыка не найдена. Положи файлы в папку Music и нажми «Пересканировать» в настройках.",
                        color = t.muted,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(vertical = 32.dp),
                    )
                }
            }

            when {
                homeFeed -> item(key = "home", contentType = "home") {
                    HomeFeed(
                        vm = vm, player = player, tracks = tracks, history = history, skips = skips,
                        moodCounts = moodCounts, analyzed = analyzed, onOpenMood = onOpenMood,
                        onOpenPlayer = onOpenPlayer, onOpenStats = onOpenStats, onOpenFlow = onOpenFlow, onOpenYandex = onOpenYandex, onOpenVideos = onOpenVideos, onOpenVideo = onOpenVideo, onOpenSmart = onOpenSmart,
                    )
                }
                // Плитка: по две крупные обложки в ряд.
                isTrackTab && ui.look.rowKind == com.glow.player.data.RowKind.TILE && !selecting ->
                    itemsIndexed(list.chunked(2), key = { _, pair -> "tile" + pair.first().id }, contentType = { _, _ -> "tile" }) { ri, pair ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEachIndexed { k, tr ->
                                TrackTile(tr, tr.id == currentId, isPlaying, Modifier.weight(1f), { onTrackMenu(MenuTarget(tr)) }) { vm.play(list, ri * 2 + k) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                isTrackTab -> itemsIndexed(list, key = { _, tr -> tr.id }, contentType = { _, _ -> "track" }) { i, tr ->
                    Box(Modifier.tourSpot(if (i == 0) "track" else null)) { TrackRow(
                        track = tr,
                        number = i + 1,
                        current = tr.id == currentId,
                        playing = isPlaying,
                        onLongClick = { if (selecting) selection?.toggle(tr.id) else onTrackMenu(MenuTarget(tr)) },
                        density = density,
                        checked = if (selecting) selection?.ids?.contains(tr.id) == true else null,
                    ) { if (selecting) selection?.toggle(tr.id) else vm.play(list, i) } }
                }
                tab == LibTab.PLAYLISTS -> {
                    item(key = "mood-title", contentType = "title") { SectionTitle("По настроению") }
                    if (analyzed == 0) {
                        item(key = "mood-hint", contentType = "hint") {
                            Text(
                                "Плеер ещё не послушал твою музыку. Включи зарядку — анализ пойдёт сам, или нажми «Анализировать сейчас» в настройках.",
                                color = ui.t.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    } else {
                        item(key = "moods", contentType = "moods") { MoodGrid(moodCounts, onOpenMood) }
                    }
                    item(key = "moments", contentType = "group") {
                        val moments by vm.moments.collectAsStateWithLifecycle()
                        Row(Modifier.fillMaxWidth().height(70.dp).clickable(onClick = onOpenMoments), verticalAlignment = Alignment.CenterVertically) {
                            TileIcon(Icons.Rounded.Repeat, filled = true)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Моменты", color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (moments.isEmpty()) "Любимые места песен: удержи обложку плеера" else "Сохранённых мест: ${moments.size}",
                                    color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    item(key = "smart-title", contentType = "title") { SectionTitle("Умные подборки") }
                    items(SmartKind.entries, key = { "smart-${it.name}" }, contentType = { "group" }) { kind ->
                        SmartRow(kind) { onOpenSmart(kind) }
                    }
                    item(key = "custom-smart", contentType = "group") {
                        val smarts by vm.customSmarts.collectAsStateWithLifecycle()
                        Column {
                            smarts.forEach { sm ->
                                Row(Modifier.fillMaxWidth().height(70.dp).clickable { onOpenCustomSmart(sm.id) }, verticalAlignment = Alignment.CenterVertically) {
                                    TileIcon(Icons.Rounded.AutoAwesome, filled = false)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(sm.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Свои правила · ${sm.rules.size}", color = t.muted, fontSize = 13.sp)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth().height(56.dp).clickable(onClick = onOpenSmartBuilder), verticalAlignment = Alignment.CenterVertically) {
                                TileIcon(Icons.Rounded.Add, filled = false)
                                Spacer(Modifier.width(14.dp))
                                Text("Умный плейлист по своим правилам", color = ui.accentText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    item(key = "mine-title", contentType = "title") { SectionTitle("Мои плейлисты") }
                    item(key = "new", contentType = "group") { NewPlaylistRow(onCreatePlaylist) }
                    items(playlists, key = { "pl-${it.id}" }, contentType = { "group" }) { p ->
                        val first = remember(p.trackIds.firstOrNull(), tracks) { p.trackIds.firstOrNull()?.let { id -> tracks.firstOrNull { it.id == id } } }
                        val ms = remember(p.trackIds, tracks) { val byId = tracks.associateBy { it.id }; p.trackIds.sumOf { byId[it]?.durationMs ?: 0L } }
                        PlaylistRow(p, first, vm, ms) { onOpenPlaylist(p.id) }
                    }
                }
                tab == LibTab.ALBUMS && albumLayout != AlbumLayout.LIST -> {
                    val cols = if (albumLayout == AlbumLayout.GRID3) 3 else 2
                    items(groups.chunked(cols), key = { row -> row.first().key }, contentType = { "albumRow" }) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { g -> AlbumCard(g, Modifier.weight(1f), small = cols == 3, onLongClick = { groupMenu = g }) { onOpenGroup(g.key) } }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                tab == LibTab.ARTISTS && artistCircles -> {
                    items(groups.chunked(3), key = { row -> row.first().key }, contentType = { "artistRow" }) { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { g -> ArtistCircle(g, Modifier.weight(1f), onLongClick = { groupMenu = g }) { onOpenGroup(g.key) } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                else -> items(groups, key = { it.key }, contentType = { "group" }) { g ->
                    GroupRow(g, onLongClick = { groupMenu = g }) { onOpenGroup(g.key) }
                }
            }
        }

        }

        // 1.11: буквы справа для быстрой прокрутки, когда список идёт по алфавиту.
        val railKeys: List<String>? = when {
            selecting || query.isNotBlank() -> null
            isTrackTab && trackSort == TrackSort.TITLE -> list.map { it.title }
            isTrackTab && trackSort == TrackSort.ARTIST -> list.map { it.artist }
            isTrackTab && trackSort == TrackSort.ALBUM -> list.map { it.album }
            tab == LibTab.ALBUMS || tab == LibTab.ARTISTS || tab == LibTab.GENRES || tab == LibTab.FOLDERS -> groups.map { it.title }
            else -> null
        }
        if (railKeys != null && railKeys.size > 30) {
            val perRow = when {
                isTrackTab && ui.look.rowKind == com.glow.player.data.RowKind.TILE -> 2
                tab == LibTab.ALBUMS && albumLayout != AlbumLayout.LIST -> if (albumLayout == AlbumLayout.GRID3) 3 else 2
                tab == LibTab.ARTISTS && artistCircles -> 3
                else -> 1
            }
            AlphabetRail(
                railKeys, perRow, listState,
                Modifier.align(Alignment.CenterEnd).padding(end = 2.dp, top = top + 140.dp, bottom = BottomInset + 30.dp + if (nav) GlassNavHeight else 0.dp),
            )
        }

        if (mg || ui.style == AppStyle.GLASS) {
            androidx.compose.animation.AnimatedVisibility(
                visible = scrolled && !selecting,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)) +
                    androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260)) { -it / 2 },
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp), if (blur) haze else null)
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tab.label, color = t.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    Text(
                        "Наверх",
                        color = ui.accentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { scope.launch { listState.animateScrollToItem(0) } }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (selecting && selection != null) {
            val chosen = remember(selection.ids.toList(), tracks) {
                val ids = selection.ids.toHashSet()
                tracks.filter { it.id in ids }
            }
            var batchTags by remember { mutableStateOf(false) }
            BatchTagPanel(vm, chosen, batchTags) { batchTags = false }
            SelectionActions(
                onTags = { batchTags = true },
                onDelete = { onDeleteTracks(chosen) },
                count = chosen.size,
                onAddToPlaylist = { onPickPlaylistFor(chosen) },
                onPlayNext = { vm.playNext(chosen); selection.clear() },
                onAddToQueue = { vm.addToQueue(chosen); selection.clear() },
                onFavorite = { vm.addFavorites(chosen); selection.clear() },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            )
        } else if (nav) {
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp)) {
                if (player.current != null && !ui.twoPane) {
                    MiniPlayer(
                        player = player,
                        vm = vm,
                        haze = if (blur) haze else null,
                        onOpen = onOpenPlayer,
                        onToggle = vm::togglePlay,
                        onNext = vm::next,
                        modifier = Modifier,
                    )
                }
                FloatingNavBar(tab, { tab = it }, if (blur) haze else null)
            }
        } else if (player.current != null && !ui.twoPane) {
            MiniPlayer(
                player = player,
                vm = vm,
                haze = if (blur) haze else null,
                onOpen = onOpenPlayer,
                onToggle = vm::togglePlay,
                onNext = vm::next,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }

        // Меню группы: альбом, исполнитель, жанр или папка.
        val gHolder = remember { arrayOfNulls<Group>(1) }
        if (groupMenu != null) gHolder[0] = groupMenu
        val g = groupMenu ?: gHolder[0]
        BottomPanel(visible = groupMenu != null, onDismiss = { groupMenu = null }) {
            if (g == null) return@BottomPanel
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(g.title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(g.subtitle, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(t.line))
            MenuItem(Icons.Rounded.PlayArrow, "Слушать") { vm.play(g.tracks, 0); groupMenu = null }
            MenuItem(Icons.Rounded.Shuffle, "Перемешать") { vm.play(g.tracks.shuffled(), 0); groupMenu = null }
            MenuItem(Icons.Rounded.SkipNext, "Играть следующими") { vm.playNext(g.tracks); groupMenu = null }
            MenuItem(Icons.Rounded.QueueMusic, "В конец очереди") { vm.addToQueue(g.tracks); groupMenu = null }
            MenuItem(Icons.Rounded.PlaylistAdd, "Добавить в плейлист") { groupMenu = null; onPickPlaylistFor(g.tracks) }
            val files = g.tracks.filter { !it.isCue }
            if (files.isNotEmpty()) {
                MenuItem(Icons.Rounded.Delete, "Удалить с телефона", tracksWord(files.size), danger = true) { groupMenu = null; onDeleteTracks(files) }
            }
        }
    }
}

@Composable
private fun LibraryHeader(tab: LibTab, count: Int, onSettings: () -> Unit, onStats: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    if (ui.style == AppStyle.SWISS) {
        Column {
            Box(Modifier.fillMaxWidth().height(2.dp).background(t.text))
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("МЕДИАТЕКА", color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "СТАТИСТИКА",
                    color = t.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onStats)
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                )
                Text(
                    "НАСТРОЙКИ",
                    color = t.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier
                        .tourSpot("settings")
                        .clickable(role = Role.Button, onClick = onSettings)
                        .padding(vertical = 12.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                FitText(
                    I18n.tr(tab.label).uppercase(),
                    color = t.text,
                    fontSize = if (tab.label.length > 7) 54.sp else 80.sp,
                    lineHeight = 76.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-3).sp,
                    min = 0.4f,
                    modifier = Modifier.weight(1f),
                )
                Text("$count", color = ui.accent, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
            }
        }
    } else if (ui.mGlass) {
        // Material You: крупный выразительный заголовок, размер подстраивается под ширину экрана.
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 400
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Медиатека · ${tracksWord(count)}", color = ui.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    tab.label,
                    color = t.text,
                    fontSize = if (wide) 48.sp else 42.sp,
                    lineHeight = if (wide) 52.sp else 46.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-1.5).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RoundIconButton(Icons.Rounded.BarChart, "Статистика", onStats, background = t.surface, iconSize = 20.dp, size = 48.dp)
            Spacer(Modifier.width(8.dp))
            RoundIconButton(Icons.Rounded.Settings, "Настройки", onSettings, background = t.surface, iconSize = 20.dp, size = 48.dp)
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val tr = ui.traits
                Text(
                    if (tr.upper) "МЕДИАТЕКА" else "Медиатека",
                    color = t.text,
                    fontSize = if (tr.editorial) 42.sp else if (tr.credits) 22.sp else 30.sp,
                    fontWeight = if (tr.minimal) tr.titleWeight else FontWeight.ExtraBold,
                    letterSpacing = if (tr.letterSpacing != 0f) tr.letterSpacing.sp else (-0.5).sp,
                    // 1.7: шрифт заголовка берётся из характера стиля (см. Character.kt).
                    fontFamily = null,
                )
                Text("${tracksWord(count)} на устройстве", color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            RoundIconButton(
                icon = Icons.Rounded.BarChart,
                description = "Статистика",
                onClick = onStats,
                background = t.surface,
                glassy = ui.style == AppStyle.GLASS,
                iconSize = 20.dp,
            )
            Spacer(Modifier.width(8.dp))
            RoundIconButton(
                icon = Icons.Rounded.Settings,
                description = "Настройки",
                onClick = onSettings,
                background = t.surface,
                glassy = ui.style == AppStyle.GLASS,
                iconSize = 20.dp,
            )
        }
    }
}

@Composable
internal fun SearchField(value: String, placeholder: String = "Трек, исполнитель, альбом", onChange: (String) -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val noRipple = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val ui = LocalUi.current
    val t = ui.t
    val swiss = ui.style == AppStyle.SWISS
    val shape = if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(if (ui.style == AppStyle.GLASS) 25.dp else 16.dp)
    val container = when (ui.style) {
        AppStyle.SWISS -> Modifier
        AppStyle.GLASS -> Modifier.glass(shape, 0.12f)
        AppStyle.LIGHT -> Modifier.clip(shape).background(t.surface).border(1.dp, t.line, shape)
        else -> Modifier.clip(shape).background(t.surface)
    }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .then(container)
                // Нажимается вся строка, а не только узкая полоска с текстом.
                .clickable(noRipple, indication = null) { runCatching { focus.requestFocus() } }
                .padding(start = if (swiss) 0.dp else 16.dp, end = if (swiss || value.isNotEmpty()) 0.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (swiss) {
                Text("ПОИСК", color = t.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            } else {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = t.muted, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = t.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    singleLine = true,
                    textStyle = TextStyle(color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(ui.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (value.isNotEmpty()) RoundIconButton(Icons.Rounded.Close, "Очистить", { onChange("") }, tint = t.muted, iconSize = 20.dp, size = 48.dp)
        }
        if (swiss) Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
    }
}

@Composable
private fun Tabs(selected: LibTab, onSelect: (LibTab) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(if (ui.style == AppStyle.SWISS) 16.dp else 8.dp),
    ) {
        LibTab.entries.forEach { tab ->
            val on = tab == selected
            if (ui.style == AppStyle.SWISS) {
                Text(
                    tab.label.uppercase(),
                    color = if (on) t.text else t.muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (on) TextDecoration.Underline else null,
                    modifier = Modifier
                        .clickable(role = Role.Tab) { onSelect(tab) }
                        .padding(vertical = 12.dp),
                )
            } else {
                val shape = RoundedCornerShape(18.dp)
                val bg = when {
                    on && ui.style == AppStyle.PREMIUM -> ui.accent
                    on -> t.primaryButton.copy(alpha = 1f).let { if (ui.style == AppStyle.GLASS) Color.White.copy(alpha = 0.9f) else it }
                    else -> t.surface
                }
                val fg = when {
                    on && ui.style == AppStyle.GLASS -> Color(0xFF0B0B0F)
                    on -> t.onPrimaryButton
                    else -> t.muted
                }
                Box(
                    Modifier
                        .height(36.dp)
                        .clip(shape)
                        .background(bg)
                        .then(if (!on && ui.style == AppStyle.LIGHT) Modifier.border(1.dp, t.line, shape) else Modifier)
                        .clickable(role = Role.Tab) { onSelect(tab) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tab.label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ShuffleButton(onClick: () -> Unit) {
    val ui = LocalUi.current
    val swiss = ui.style == AppStyle.SWISS
    Row(
        Modifier
            .height(36.dp)
            .clip(if (swiss) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp))
            .background(if (swiss) ui.accent else ui.accent.copy(alpha = 0.18f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fg = if (swiss) Color(0xFF0E0E0E) else ui.accentText
        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Text(if (swiss) "МИКС" else "Перемешать", color = fg, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    number: Int,
    current: Boolean,
    playing: Boolean,
    onLongClick: (() -> Unit)? = null,
    density: TrackDensity = TrackDensity.NORMAL,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val rowH = when (density) {
        TrackDensity.COMPACT -> 52.dp
        TrackDensity.NORMAL -> 66.dp
        TrackDensity.LARGE -> 84.dp
    }
    val coverSize = when (density) {
        TrackDensity.COMPACT -> 38.dp
        TrackDensity.NORMAL -> 48.dp
        TrackDensity.LARGE -> 66.dp
    }
    if (ui.night) {
        NightTrackRow(track, current, playing, onLongClick, checked, onClick)
        return
    }
    if (ui.traits.minimal) {
        MinimalTrackRow(track, number, current, onLongClick, checked, onClick)
        return
    }
    if (ui.style == AppStyle.SWISS) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .background(if (current) t.text else Color.Transparent)
                    .trackPress(track, onLongClick, checked != null, onClick)
                    .padding(horizontal = if (current) 8.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    number.toString().padStart(3, '0'),
                    color = if (current) ui.accent else t.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(40.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = if (current) t.bg else t.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artist.uppercase(),
                        color = if (current) t.bg.copy(alpha = 0.7f) else t.muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (checked != null) CheckMark(checked)
                else Text(formatTime(track.durationMs), color = if (current) t.bg else t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        }
        return
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(rowH)
            .clip(RoundedCornerShape(14.dp))
            .trackPress(track, onLongClick, checked != null, onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (ui.look.rowKind) {
            com.glow.player.data.RowKind.NUMBER -> Text(
                number.toString(), color = if (current) ui.accentText else t.muted, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(coverSize), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            com.glow.player.data.RowKind.PLAIN -> Spacer(Modifier.width(2.dp))
            else -> CoverArt(
                track, Modifier.size(coverSize),
                RoundedCornerShape(if (ui.style == AppStyle.GLASS) 14.dp else if (density == TrackDensity.LARGE) 16.dp else 12.dp),
                size = if (density == TrackDensity.LARGE) 200 else 144,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (current) ui.accentText else t.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                pixelLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(track.artist, color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        when {
            checked != null -> CheckMark(checked)
            current -> PlayingMark(ui.accentText, playing, Modifier.width(18.dp))
            else -> Text(formatTime(track.durationMs), color = t.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun GroupRow(group: Group, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(
        Modifier
            .fillMaxWidth()
            .height(70.dp)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(group.tracks.first(), Modifier.size(52.dp), if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp), size = 144)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (ui.style == AppStyle.SWISS) group.title.uppercase() else group.title,
                color = t.text,
                fontSize = 16.sp,
                fontWeight = if (ui.style == AppStyle.SWISS) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                pixelLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(group.subtitle, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.PlayArrow, contentDescription = "Слушать", tint = t.muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun MiniPlayer(
    player: PlayerUi,
    vm: MainViewModel,
    haze: HazeState?,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier,
) {
    val ui = LocalUi.current
    val t = ui.t
    val track = player.current ?: return
    // Позицию читаем только здесь — каждые 400 мс перерисовывается лишь мини-плеер, а не весь список.
    val position by vm.position.collectAsStateWithLifecycle()
    val progress = position.fraction
    val density = LocalDensity.current
    val engine = rememberBeatEngine(ui.particles, player.isPlaying, ui.particleIntensity, ui.particleSyncMs, capacity = 60, upward = true)

    if (ui.style == AppStyle.SWISS) {
        Box(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .tourSpot("mini")
                .background(ui.accent)
                .clickable(onClick = onOpen)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(track.title.uppercase(), color = Color(0xFF0E0E0E), fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${track.artist.uppercase()} · ${formatTime(position.positionMs)}",
                    color = Color(0xFF0E0E0E),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Text(
                if (player.isPlaying) "ПАУЗА" else "ИГРАТЬ",
                color = Color(0xFF0E0E0E),
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(vertical = 14.dp, horizontal = 4.dp),
            )
        }
        if (ui.particles) {
            engine.originFraction = Offset(0.86f, 0.5f)
            engine.spawnRadiusFraction = 0.3f
            ParticleLayer(engine, Color(0xFF0E0E0E), ui.style, Modifier.matchParentSize())
        }
        }
        return
    }

    val glass = ui.style == AppStyle.GLASS
    val mg = ui.mGlass
    val shape = RoundedCornerShape(if (glass) 34.dp else if (mg) 28.dp else 20.dp)
    Box(modifier.padding(horizontal = if (mg) 20.dp else 12.dp, vertical = if (mg) 8.dp else 12.dp)) {
        if (ui.glow > 0.01f) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp)
                    .size(140.dp, 60.dp)
                    .background(
                        Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f * ui.glow), Color.Transparent)),
                    )
            )
        }
        val container = if (mg) Modifier.liquidGlass(shape, haze)
        else if (glass && haze != null) Modifier
            .clip(shape)
            .hazeEffect(haze) {
                backgroundColor = Color(0xFF07070B)
                tints = listOf(HazeTint(Color.White.copy(alpha = 0.14f)))
                blurRadius = ui.glassLevel.spec().blur
                noiseFactor = 0.04f
            }
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
        else if (glass) Modifier.glass(shape, 0.16f) else Modifier
            .clip(if (t.square) androidx.compose.ui.graphics.RectangleShape else shape)
            .background(if (ui.style == AppStyle.BRUTALIST) Color.Black else t.surfaceStrong)
            .border(
                if (ui.traits.minimal) ui.traits.border.coerceAtLeast(1.dp) else 1.dp,
                if (ui.style == AppStyle.BRUTALIST) Color.White else t.line,
                if (t.square) androidx.compose.ui.graphics.RectangleShape else shape,
            )
        Box(
            Modifier
                .fillMaxWidth()
                .height(66.dp)
                .tourSpot("mini")
                .then(container)
                .clickable(onClick = onOpen),
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(track, Modifier.size(46.dp), if (glass) CircleShape else RoundedCornerShape(if (mg) 14.dp else 12.dp), size = 144)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIconButton(
                    icon = if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    description = if (player.isPlaying) "Пауза" else "Играть",
                    onClick = onToggle,
                    iconSize = 28.dp,
                )
                RoundIconButton(icon = Icons.Rounded.SkipNext, description = "Следующий трек", onClick = onNext, iconSize = 26.dp)
            }
            if (!glass) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = if (mg) 22.dp else 16.dp)
                        .padding(bottom = if (mg) 1.dp else 0.dp)
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (mg) lerp(ui.glassTint, Color.White, 0.3f) else ui.accentText)
                )
            }
        }
        if (ui.particles) {
            val originX = with(density) { 33.dp.toPx() }
            engine.origin = { size -> Offset(originX, size.height / 2f) }
            engine.spawnRadiusFraction = 0.42f
            ParticleLayer(engine, if (glass) ui.accent.vivid() else if (mg) ui.glassTint else ui.accent, ui.style, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val ui = LocalUi.current
    Text(
        if (ui.style == AppStyle.SWISS) text.uppercase() else text,
        color = ui.t.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun TileIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, filled: Boolean) {
    val ui = LocalUi.current
    val shape = if (ui.t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp)
    Box(
        Modifier
            .size(52.dp)
            .clip(shape)
            .background(
                if (filled) Brush.linearGradient(listOf(ui.accent.vivid(), ui.accent.shiftHue(40f).copy(alpha = 0.6f)))
                else Brush.linearGradient(listOf(ui.t.surface, ui.t.surface))
            )
            .then(if (filled) Modifier else Modifier.border(1.dp, ui.t.line, shape)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (filled) Color.White else ui.t.text, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun SmartRow(kind: SmartKind, onClick: () -> Unit) {
    val t = LocalUi.current.t
    Row(Modifier.fillMaxWidth().height(70.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        TileIcon(Icons.Rounded.AutoAwesome, filled = true)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(kind.title, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(kind.subtitle, color = t.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NewPlaylistRow(onClick: () -> Unit) {
    val ui = LocalUi.current
    Row(Modifier.fillMaxWidth().height(70.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        TileIcon(Icons.Rounded.Add, filled = false)
        Spacer(Modifier.width(14.dp))
        Text("Новый плейлист", color = ui.accentText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, first: Track?, vm: com.glow.player.MainViewModel, totalMs: Long = 0L, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Row(Modifier.fillMaxWidth().height(70.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        PlaylistCover(vm, playlist.id, first, Modifier.size(52.dp), if (t.radius == 0.dp) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp), size = 144)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (ui.style == AppStyle.SWISS) playlist.name.uppercase() else playlist.name,
                color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(tracksWord(playlist.trackIds.size) + if (totalMs > 0) " · " + durationWord(totalMs) else "", color = t.muted, fontSize = 13.sp)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AlbumCard(group: Group, modifier: Modifier, small: Boolean, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(if (small) 14.dp else 20.dp)
    val card = when (ui.style) {
        AppStyle.GLASS -> Modifier.glass(shape, 0.10f)
        AppStyle.HOLO -> Modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(HOLO_COLORS[0].copy(alpha = 0.10f), HOLO_COLORS[2].copy(alpha = 0.08f))))
            .border(1.dp, Brush.sweepGradient(HOLO_COLORS + HOLO_COLORS.first()), shape)
        AppStyle.SWISS -> Modifier
        // Clean Light: мягкая тень вместо рамки.
        AppStyle.LIGHT -> Modifier
            .shadow(10.dp, shape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(shape)
            .background(Color.White)
        AppStyle.PREMIUM -> Modifier.clip(shape).background(t.surface).border(1.dp, t.line, shape)
        // Gallery и Museum: обложка сама по себе, без контейнера — как пластинка или картина.
        AppStyle.GALLERY -> Modifier
        else -> if (ui.traits.border > 0.dp) Modifier.clip(shape).background(t.surface).border(ui.traits.border, t.line, shape)
        else if (ui.traits.softShadows) Modifier.shadow(8.dp, shape, ambientColor = Color(0x66000000), spotColor = Color(0x66000000)).clip(shape).background(t.surface)
        else Modifier.clip(shape).background(t.surface)
    }
    val bare = ui.style == AppStyle.SWISS || ui.style == AppStyle.GALLERY
    Column(
        modifier
            .then(card)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(if (bare) 0.dp else 6.dp),
    ) {
        CoverArt(
            group.tracks.first(),
            Modifier.fillMaxWidth().aspectRatio(1f),
            if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(if (small) 10.dp else 14.dp),
            size = if (small) 256 else 384,
        )
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Text(
                if (ui.style == AppStyle.SWISS || ui.traits.upper) group.title.uppercase() else group.title,
                color = t.text, fontSize = if (small) 13.sp else 14.sp,
                fontWeight = if (ui.style == AppStyle.SWISS) FontWeight.Black else if (ui.traits.minimal) ui.traits.titleWeight else FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(group.subtitle, color = t.muted, fontSize = if (small) 11.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ArtistCircle(group: Group, modifier: Modifier, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Column(modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (ui.style == AppStyle.HOLO) {
                Box(Modifier.matchParentSize().clip(CircleShape).background(Brush.sweepGradient(HOLO_COLORS + HOLO_COLORS.first())))
            }
            CoverArt(
                group.tracks.first(),
                Modifier.matchParentSize().padding(if (ui.style == AppStyle.HOLO) 3.dp else 0.dp),
                if (t.square) RoundedCornerShape(0.dp) else CircleShape,
                size = 256,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(group.title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
        Text(group.subtitle, color = t.muted, fontSize = 11.sp, maxLines = 1)
    }
}

/** Плитки настроений 2×3: каждая окрашена в свой оттенок палитры. */
@Composable
internal fun MoodGrid(counts: Map<Mood, Int>, onOpen: (Mood) -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val tints = mapOf(
        Mood.ENERGETIC to Color(0xFFFF6B3D),
        Mood.AGGRESSIVE to Color(0xFFE0324D),
        Mood.BRIGHT to Color(0xFFFFC43D),
        Mood.RELAXED to Color(0xFF2EC4B6),
        Mood.CALM to Color(0xFF8FB4FF),
        Mood.DARK to Color(0xFF7C5CFF),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        Mood.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m ->
                    val c = tints.getValue(m)
                    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp)
                    val n = counts[m] ?: 0
                    Column(
                        Modifier
                            .weight(1f)
                            .height(84.dp)
                            .clip(shape)
                            .background(Brush.linearGradient(listOf(c.copy(alpha = 0.55f), c.copy(alpha = 0.12f))))
                            .clickable(enabled = n > 0) { onOpen(m) }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FitText(
                            if (ui.style == AppStyle.SWISS) m.title.uppercase() else m.title,
                            color = if (t.isLight) Color(0xFF16161A) else Color.White,
                            // Пиксельный: один размер на всех плитках, чтобы самое длинное слово вошло целиком.
                            fontSize = if (pixelUi()) 9.sp else 16.sp, fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            if (n > 0) tracksWord(n) else "пока пусто",
                            color = (if (t.isLight) Color(0xFF16161A) else Color.White).copy(alpha = 0.75f),
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/** Переключаемый фильтр-«чип». */
@Composable
fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val shape = if (t.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)
    Row(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (on) ui.accent.copy(alpha = 0.2f) else Color.Transparent)
            .border(1.dp, if (on) ui.accent else t.line, shape)
            .clickable(role = Role.Switch, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = ui.accentText, modifier = Modifier.size(16.dp))
        Text(
            if (ui.style == AppStyle.SWISS) label.uppercase() else label,
            color = if (on) ui.accentText else t.text,
            fontSize = 13.sp, fontWeight = FontWeight.Bold,
        )
    }
}


/** Плитка трека: крупная обложка, название и исполнитель. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackTile(track: Track, current: Boolean, playing: Boolean, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    Column(modifier.clip(RoundedCornerShape(t.radius)).trackPress(track, onLongClick, false, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverArt(track, Modifier.fillMaxSize(), RoundedCornerShape(t.coverRadius.coerceAtMost(22.dp)), size = 320)
            if (current) Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(10.dp)).background(t.bg.copy(alpha = 0.7f)).padding(6.dp),
            ) { PlayingMark(ui.accentText, playing, Modifier.width(18.dp)) }
        }
        Text(track.title, color = if (current) ui.accentText else t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(track.artist, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Сортировка без учёта регистра: строчные варианты считаем один раз на трек, а не в каждом сравнении. При равенстве — по номеру трека. */
private fun List<Track>.sortedByText(keys: (Track) -> List<String>): List<Track> {
    val rows = map { t -> keys(t).map { it.lowercase() } to t }
    return rows.sortedWith { (ka, a), (kb, b) ->
        for (i in ka.indices) {
            val c = ka[i].compareTo(kb[i])
            if (c != 0) return@sortedWith c
        }
        a.trackNumber.compareTo(b.trackNumber)
    }.map { it.second }
}
