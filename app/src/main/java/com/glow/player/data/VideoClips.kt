package com.glow.player.data

import com.glow.player.playback.VideoItem

/** 2.4: клип к треку по имени файла — те же правила, что `findClip` в pure.js на ПК. */
object VideoClips {
    private val brackets = Regex("[(\\[].*?[)\\]]")
    private val noise = Regex("(^|[^\\p{L}\\p{N}])(official|video|music|clip|lyrics?|hd|hq|4k|клип|официальный)(?=$|[^\\p{L}\\p{N}])")
    private val other = Regex("[^\\p{L}\\p{N}]+")

    fun norm(x: String): String = x.lowercase().replace('ё', 'е')
        .replace(brackets, " ").replace(noise, "$1 ").replace(other, " ").trim()

    /** В имени видео есть название трека и исполнитель (или только название целиком). */
    fun find(title: String, artist: String, list: List<VideoItem>): VideoItem? {
        val t = norm(title)
        val a = norm(artist)
        if (t.length < 2) return null
        var best: VideoItem? = null
        var bestScore = 0
        for (v in list) {
            val n = " ${norm(v.name.substringBeforeLast('.').ifBlank { v.title })} "
            if (" $t " !in n) continue
            val score = if (a.isNotEmpty() && " $a " in n) 2 else if (n.trim() == t) 1 else 0
            if (score > bestScore) { best = v; bestScore = score }
        }
        return best
    }
}
