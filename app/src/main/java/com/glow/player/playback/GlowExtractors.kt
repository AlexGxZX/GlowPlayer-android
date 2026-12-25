package com.glow.player.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import java.io.InputStream

/**
 * Glow X: точная перемотка в MP3 с переменным битрейтом. Обычно плеер ищет место по таблице из ста точек и промахивается
 * на доли секунды: прыжок к припеву не попадает в такт, а «Рука» подхватывает не то место. Для таких файлов он теперь
 * считает кадры. Остальные файлы и потоки из сети открываются как раньше.
 */
@OptIn(UnstableApi::class)
class GlowExtractors(private val context: Context) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = DefaultExtractorsFactory().createExtractors()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
        val f = DefaultExtractorsFactory()
        val local = uri.scheme == "content" || uri.scheme == "file"
        if (local && runCatching { context.contentResolver.openInputStream(uri)?.use(::isVbrMp3) }.getOrNull() == true) {
            f.setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        }
        return f.createExtractors(uri, responseHeaders)
    }

    companion object {
        /** В первом кадре стоит метка «Xing»: у файлов с постоянным битрейтом на её месте «Info» или ничего. */
        fun isVbrMp3(s: InputStream): Boolean {
            var head = ByteArray(10)
            if (s.readFully(head) < 10) return false
            if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
                val size = (head[6].toInt() and 0x7f shl 21) or (head[7].toInt() and 0x7f shl 14) or (head[8].toInt() and 0x7f shl 7) or (head[9].toInt() and 0x7f)
                var left = size.toLong()
                while (left > 0) {
                    val k = s.skip(left)
                    if (k <= 0) { if (s.read() < 0) return false else left-- } else left -= k
                }
                head = ByteArray(0)
            }
            val b = ByteArray(2048)
            head.copyInto(b)
            val n = head.size + s.readFully(b, head.size)
            for (i in 0 until n - 48) {
                if (b[i] != 0xFF.toByte() || b[i + 1].toInt() and 0xE6 != 0xE2) continue // слой III
                val mpeg1 = b[i + 1].toInt() and 0x08 != 0
                val mono = b[i + 3].toInt() and 0xC0 == 0xC0
                val at = i + 4 + if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
                return at + 4 <= n && String(b, at, 4, Charsets.ISO_8859_1) == "Xing"
            }
            return false
        }

        private fun InputStream.readFully(b: ByteArray, from: Int = 0): Int {
            var n = from
            while (n < b.size) {
                val k = read(b, n, b.size - n)
                if (k < 0) break
                n += k
            }
            return n - from
        }
    }
}
