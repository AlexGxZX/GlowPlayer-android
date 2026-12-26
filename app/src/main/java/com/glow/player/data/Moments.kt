package com.glow.player.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Glow X: сохранённая петля. Время — мс от начала трека; название и исполнитель остаются, даже если файл пропал. */
@Immutable
data class Moment(
    val id: String, val trackId: Long, val title: String, val artist: String,
    val from: Double, val to: Double, val name: String, val addedAt: Long,
) {
    val lengthMs: Double get() = to - from
    fun same(track: Long, span: LoopSpan) = trackId == track && kotlin.math.abs(from - span.from) < 30 && kotlin.math.abs(to - span.to) < 30
}

/** «Моменты»: новые сверху. Файл лежит рядом с плейлистами и попадает в резервную копию вместе с ними. */
class MomentStore(context: Context) {
    private val file = File(context.filesDir, "moments.json")
    private val _list = MutableStateFlow<List<Moment>>(emptyList())
    val list: StateFlow<List<Moment>> = _list
    private val saver = Saver(file) { encode(_list.value) }

    suspend fun load() = withContext(Dispatchers.IO) {
        val old = SafeFile.read(file, ::decode).orEmpty()
        // Что успели сохранить, пока файл читался, не теряем.
        change { now -> now + old }
        saver.ready.complete(Unit)
    }

    fun add(m: Moment) = change { listOf(m) + it }
    fun rename(id: String, name: String) = change { l -> l.map { if (it.id == id) it.copy(name = name) else it } }
    fun delete(id: String) = change { l -> l.filterNot { it.id == id } }
    fun forget(tracks: Set<Long>) = change { l -> l.filterNot { it.trackId in tracks } }
    fun remap(old: Long, new: Long) = change { l -> l.map { if (it.trackId == old) it.copy(trackId = new) else it } }

    private fun change(f: (List<Moment>) -> List<Moment>) {
        synchronized(this) {
            val next = f(_list.value)
            if (next == _list.value) return
            _list.value = next
        }
        saver.request()
    }

    companion object {
        fun encode(list: List<Moment>): String = JSONArray().apply {
            list.forEach { m ->
                put(
                    JSONObject().put("id", m.id).put("track", m.trackId).put("title", m.title).put("artist", m.artist)
                        .put("from", m.from).put("to", m.to).put("name", m.name).put("added", m.addedAt),
                )
            }
        }.toString()

        fun decode(text: String): List<Moment> {
            val arr = JSONArray(text)
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Moment(
                    o.getString("id"), o.getLong("track"), o.optString("title"), o.optString("artist"),
                    o.getDouble("from"), o.getDouble("to"), o.optString("name"), o.optLong("added"),
                )
            }.filter { it.to > it.from }
        }
    }
}
