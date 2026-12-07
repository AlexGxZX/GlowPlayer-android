package com.glow.player.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/**
 * 1.14: держит играющий трек в поле зрения списка.
 * Первый показ экрана — как раньше, с начала. При возврате на экран (из плеера и т.п.)
 * и при смене трека список подкручивается к играющему треку, если его не видно.
 * [ids] — id треков в порядке списка; ключи строк списка должны быть этими id (Long).
 * [base] — индекс первой строки-трека в LazyColumn, если известен; иначе считается по видимым строкам.
 */
@Composable
fun KeepCurrentInView(state: LazyListState, ids: List<Long>, currentId: Long?, enabled: Boolean = true, base: Int? = null) {
    var seen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(currentId, ids, enabled) {
        if (!enabled || currentId == null) return@LaunchedEffect
        val pos = ids.indexOf(currentId)
        if (pos < 0) return@LaunchedEffect
        snapshotFlow { state.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        if (!seen) { seen = true; return@LaunchedEffect }
        val info = state.layoutInfo
        val start = base ?: run {
            val anchor = info.visibleItemsInfo.firstOrNull { v -> (v.key as? Long)?.let { ids.indexOf(it) >= 0 } == true }
                ?: return@LaunchedEffect
            anchor.index - ids.indexOf(anchor.key as Long)
        }
        val target = start + pos
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        val end = info.viewportEndOffset - info.afterContentPadding
        if (item != null && item.offset >= info.viewportStartOffset && item.offset + item.size <= end) return@LaunchedEffect
        state.scrollToItem(maxOf(target - 2, 0))
    }
}
