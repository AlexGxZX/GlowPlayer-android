package com.glow.player.data

/**
 * Нечёткий поиск: игнорирует регистр, «ё/е», знаки препинания, понимает
 * транслит (кино ↔ kino) и прощает одну-две опечатки.
 */
object Fuzzy {
    private val map = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh",
        'з' to "z", 'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o",
        'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c",
        'ч' to "ch", 'ш' to "sh", 'щ' to "sch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
    )

    /** Нормализует строку в латиницу без знаков. */
    fun norm(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s.lowercase()) {
            when {
                map.containsKey(ch) -> sb.append(map[ch])
                ch.isLetterOrDigit() -> sb.append(
                    when (ch) { 'x' -> "ks"; 'w' -> "v"; 'q' -> "k"; 'j' -> "i"; else -> ch.toString() }
                )
                else -> sb.append(' ')
            }
        }
        // Похожие сочетания латиницы сводим к одному виду.
        return sb.toString().replace("kh", "h").replace("ph", "f").replace("ck", "k")
            .replace("y", "i").replace(Regex("\\s+"), " ").trim()
    }

    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var best = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < best) best = cur[j]
            }
            if (best > limit) return limit + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Подходит ли [text] под запрос [query] (уже нормализованный через [norm]). */
    fun matches(normQuery: String, text: String): Boolean = matchesNormalized(normQuery, norm(text))

    /** То же, но текст уже нормализован (быстрее для всей медиатеки). */
    fun matchesNormalized(normQuery: String, n: String): Boolean {
        if (normQuery.isEmpty()) return true
        if (n.contains(normQuery)) return true
        val words = n.split(' ')
        // Каждое слово запроса должно найтись (с опечаткой) среди слов текста.
        return normQuery.split(' ').all { q ->
            val limit = when { q.length >= 7 -> 2; q.length >= 4 -> 1; else -> 0 }
            words.any { w ->
                w.startsWith(q) || (limit > 0 && (distance(q, w, limit) <= limit ||
                    (w.length > q.length && distance(q, w.take(q.length), limit) <= limit)))
            }
        }
    }
}
