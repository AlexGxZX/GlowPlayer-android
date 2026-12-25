package com.glow.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class HeavySlot(val keys: Array<out Any?>, val kind: Any?, val value: Any)

/** Последний результат переживает уход с экрана: при возврате список сразу на месте и прокрутка не сбивается. */
private val slots = HashMap<String, HeavySlot>()

/**
 * 2.5: тяжёлый расчёт списка (сортировка, группировка). Небольшой ([big] = false) считается сразу, как в remember,
 * большой — в фоне, а до готовности виден прошлый результат того же вида [kind] или [empty].
 */
@Composable
fun <T : Any> rememberHeavy(slot: String, big: Boolean, kind: Any?, empty: T, vararg keys: Any?, compute: () -> T): T {
    val done = remember { mutableIntStateOf(0) }
    fun ready(): Boolean {
        val old = slots[slot]?.keys ?: return false
        return old.size == keys.size && old.indices.all { old[it] === keys[it] || old[it] == keys[it] }
    }
    if (!ready() && !big) slots[slot] = HeavySlot(keys, kind, compute())
    val fits = ready()
    if (!fits) {
        LaunchedEffect(*keys) {
            val v = withContext(Dispatchers.Default) { compute() }
            slots[slot] = HeavySlot(keys, kind, v)
            done.intValue++
        }
    }
    // Чтение счётчика — подписка: расчёт в фоне закончился, список надо показать.
    val s = if (done.intValue >= 0) slots[slot] else null
    @Suppress("UNCHECKED_CAST")
    return if (s != null && (fits || s.kind == kind)) s.value as T else empty
}
