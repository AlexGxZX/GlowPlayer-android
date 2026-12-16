package com.glow.player.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.glow.player.data.Artwork
import com.glow.player.data.NovaWeather
import com.glow.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Вид карточки «Сейчас играет» для сторис (2.3). */
enum class StoryLook(val title: String) { GLOW("Свечение"), VINYL("Винил"), POSTER("Постер") }

/**
 * 2.3: карточки «Сейчас играет» 1080×1920 для сторис (Instagram, Telegram, VK, WhatsApp).
 * Рисуются кодом в цвет обложки/акцента, без вшитых картинок. Погода — из NovaPrism, если он делится ею с Glow.
 */
object StoryCards {
    const val W = 1080
    const val H = 1920

    suspend fun render(context: Context, track: Track, look: StoryLook, accent: Int, weather: String?, progress: Float): Bitmap {
        val cover = runCatching { Artwork.load(context, track, 1024) }.getOrNull()
        return withContext(Dispatchers.Default) {
            val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            when (look) {
                StoryLook.GLOW -> drawGlow(c, track, cover, accent, weather, progress)
                StoryLook.VINYL -> drawVinyl(c, track, cover, accent, weather, progress)
                StoryLook.POSTER -> drawPoster(c, track, cover, accent, weather)
            }
            out
        }
    }

    // ---------------------------------------------------------------- виды

    private fun drawGlow(c: Canvas, t: Track, cover: Bitmap?, accent: Int, weather: String?, progress: Float) {
        // Фон — сильно размытая обложка (уменьшить и растянуть), сверху затемнение.
        if (cover != null) {
            val tiny = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(cover, 48, 48, true), 9, 16, true)
            c.drawBitmap(Bitmap.createScaledBitmap(tiny, W, H, true), 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, H.toFloat(), mix(accent, 0xFF000000.toInt(), 0.35f), 0xFF0B0B12.toInt(), Shader.TileMode.CLAMP) })
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(0x55000000, 0x33000000, 0xCC000000.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        })
        // Свечение за обложкой.
        val cx = W / 2f
        val cy = 820f
        c.drawCircle(cx, cy, 620f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, 620f, intArrayOf(withAlpha(accent, 0.75f), withAlpha(accent, 0.25f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        label(c, "СЕЙЧАС ИГРАЕТ", 300f)
        val r = RectF(cx - 400f, cy - 400f, cx + 400f, cy + 400f)
        c.drawRoundRect(r, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF000000.toInt()
            setShadowLayer(70f, 0f, 24f, withAlpha(accent, 0.8f))
        })
        drawCover(c, cover, r, 56f, accent)
        texts(c, t, 1330f, center = true)
        if (progress > 0f) progressBar(c, 1580f, progress, accent)
        footer(c, weather, accent)
    }

    private fun drawVinyl(c: Canvas, t: Track, cover: Bitmap?, accent: Int, weather: String?, progress: Float) {
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, H.toFloat(), mix(accent, 0xFF000000.toInt(), 0.55f), 0xFF07070A.toInt(), Shader.TileMode.CLAMP)
        })
        val cx = W / 2f
        val cy = 820f
        val rr = 440f
        c.drawCircle(cx, cy, rr + 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, rr + 160f, intArrayOf(withAlpha(accent, 0.55f), 0), null, Shader.TileMode.CLAMP)
        })
        c.drawCircle(cx, cy, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0C0C0E.toInt() })
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x14FFFFFF
        }
        var g = 200f
        while (g < rr - 8f) {
            c.drawCircle(cx, cy, g, groove)
            g += 11f
        }
        // Блик на пластинке.
        c.drawArc(RectF(cx - rr + 30, cy - rr + 30, cx + rr - 30, cy + rr - 30), 200f, 50f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 60f
            color = 0x10FFFFFF
        })
        drawCover(c, cover, RectF(cx - 180f, cy - 180f, cx + 180f, cy + 180f), 180f, accent)
        c.drawCircle(cx, cy, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF07070A.toInt() })
        label(c, "СЕЙЧАС ИГРАЕТ", 260f)
        texts(c, t, 1400f, center = true)
        if (progress > 0f) progressBar(c, 1630f, progress, accent)
        footer(c, weather, accent)
    }

    private fun drawPoster(c: Canvas, t: Track, cover: Bitmap?, accent: Int, weather: String?) {
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), mix(accent, 0xFFFFFFFF.toInt(), 0.1f), mix(accent, 0xFF000000.toInt(), 0.6f), Shader.TileMode.CLAMP)
        })
        drawCover(c, cover, RectF(80f, 140f, W - 80f, W - 80f + 60f), 24f, accent)
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 104f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val upper = t.title.uppercase()
        val layout = StaticLayout.Builder.obtain(upper, 0, upper.length, title, W - 160)
            .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 0.92f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        c.save()
        c.translate(80f, 1140f)
        layout.draw(c)
        c.restore()
        val y = 1140f + layout.height + 70f
        line(c, t.artist.ifBlank { "Неизвестный исполнитель" }, 80f, y, 54f, 0xE6FFFFFF.toInt(), bold = false, center = false)
        if (t.album.isNotBlank()) line(c, t.album, 80f, y + 70f, 40f, 0x99FFFFFF.toInt(), bold = false, center = false)
        footer(c, weather, accent)
    }

    // ---------------------------------------------------------------- детали

    private fun drawCover(c: Canvas, cover: Bitmap?, r: RectF, radius: Float, accent: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (cover != null) {
            val scaled = Bitmap.createScaledBitmap(cover, r.width().roundToInt().coerceAtLeast(1), r.height().roundToInt().coerceAtLeast(1), true)
            p.shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setTranslate(r.left, r.top) })
            }
        } else {
            p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, accent, mix(accent, 0xFF000000.toInt(), 0.6f), Shader.TileMode.CLAMP)
        }
        val path = Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }
        c.drawPath(path, p)
        if (cover == null) {
            val note = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xCCFFFFFF.toInt()
                textSize = r.height() * 0.35f
                textAlign = Paint.Align.CENTER
            }
            c.drawText("♪", r.centerX(), r.centerY() + note.textSize * 0.35f, note)
        }
    }

    private fun label(c: Canvas, text: String, y: Float) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB3FFFFFF.toInt()
            textSize = 34f
            letterSpacing = 0.35f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText(com.glow.player.ui.I18n.tr(text), W / 2f, y, p)
    }

    private fun texts(c: Canvas, t: Track, y: Float, center: Boolean) {
        val x = if (center) W / 2f else 80f
        line(c, t.title, x, y, 72f, 0xFFFFFFFF.toInt(), bold = true, center = center)
        line(c, t.artist.ifBlank { "Неизвестный исполнитель" }, x, y + 80f, 46f, 0xD9FFFFFF.toInt(), bold = false, center = center)
        if (t.album.isNotBlank()) line(c, t.album, x, y + 140f, 36f, 0x80FFFFFF.toInt(), bold = false, center = center)
    }

    private fun line(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, center: Boolean) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val shown = TextUtils.ellipsize(text, p, W - 160f, TextUtils.TruncateAt.END).toString()
        c.drawText(shown, x, y, p)
    }

    private fun progressBar(c: Canvas, y: Float, progress: Float, accent: Int) {
        val l = 140f
        val r = W - 140f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
            color = 0x40FFFFFF
        }
        c.drawLine(l, y, r, y, p)
        val x = l + (r - l) * progress.coerceIn(0f, 1f)
        p.color = mix(accent, 0xFFFFFFFF.toInt(), 0.25f)
        p.setShadowLayer(18f, 0f, 0f, accent)
        c.drawLine(l, y, x, y, p)
        c.drawCircle(x, y, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
    }

    private fun footer(c: Canvas, weather: String?, accent: Int) {
        if (!weather.isNullOrBlank()) {
            val w = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xCCFFFFFF.toInt()
                textSize = 38f
                textAlign = Paint.Align.CENTER
            }
            c.drawText(TextUtils.ellipsize(weather, w, W - 160f, TextUtils.TruncateAt.END).toString(), W / 2f, 1730f, w)
        }
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            textSize = 40f
            letterSpacing = 0.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val text = "GLOW"
        val tw = p.measureText(text)
        val x = (W - tw) / 2f + 18f
        c.drawCircle(x - 34f, 1832f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            setShadowLayer(20f, 0f, 0f, accent)
        })
        c.drawText(text, x, 1846f, p)
    }

    private fun withAlpha(color: Int, a: Float): Int = ((a * 255).roundToInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) * (1 - k) + (b shr s and 0xFF) * k).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    // ---------------------------------------------------------------- поделиться и сохранить

    fun share(context: Context, bmp: Bitmap, title: String): Boolean = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "glow_story.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    }.getOrDefault(false)

    /** В галерею, папка Pictures/Glow (Android 10+; на старых — только «Поделиться»). */
    fun save(context: Context, bmp: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Glow_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Glow")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
            true
        }.getOrDefault(false)
    }

    /** Строка погоды для карточки: «Ташкент · −3° · Снег». */
    suspend fun weatherLine(context: Context): String? {
        if (!NovaWeather.installed(context)) return null
        val w = NovaWeather.current(context) ?: return null
        val temp = w.temperature?.let { v ->
            val r = v.roundToInt()
            if (r < 0) "−${-r}°" else "+$r°".replace("+0°", "0°")
        }
        return listOfNotNull(w.city.takeIf { it.isNotBlank() }, temp, com.glow.player.ui.I18n.tr(NovaWeather.label(w.condition))).joinToString(" · ")
    }
}

/** Окно «Карточка для сторис»: вид, погода, поделиться или сохранить. */
@Composable
fun StoryDialog(track: Track, progress: Float, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var look by remember { mutableStateOf(StoryLook.GLOW) }
    var withWeather by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    val weather by produceState<String?>(null) { value = StoryCards.weatherLine(context) }
    val accent = ui.accent.toArgb()
    val bitmap by produceState<Bitmap?>(null, look, withWeather, weather) {
        value = null
        value = StoryCards.render(context, track, look, accent, if (withWeather) weather else null, progress)
    }
    LaunchedEffect(message) {
        if (message != null) {
            kotlinx.coroutines.delay(2200)
            message = null
        }
    }
    androidx.activity.compose.BackHandler { onDismiss() }
    Box(
        Modifier.fillMaxSize().background(Color(0xF00A0A10))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Карточка для сторис", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RoundIconButton(Icons.Rounded.Close, "Закрыть", onDismiss, tint = Color.White)
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.weight(1f).aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF15151C)),
                contentAlignment = Alignment.Center,
            ) {
                val b = bitmap
                if (b == null) CircularProgressIndicator(color = ui.accent)
                else Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoryLook.entries.forEach { l ->
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (l == look) ui.accent else Color.White.copy(alpha = 0.1f))
                            .clickable { look = l }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text(l.title, color = Color.White, fontSize = 13.sp) }
                }
                if (weather != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (withWeather) ui.accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.1f))
                            .clickable { withWeather = !withWeather }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text("Погода", color = Color.White, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50)).background(ui.accent)
                        .clickable(enabled = bitmap != null) {
                            bitmap?.let { if (!StoryCards.share(context, it, track.title)) message = "Не получилось поделиться" }
                        }.padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Поделиться", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                if (Build.VERSION.SDK_INT >= 29) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))
                            .clickable(enabled = bitmap != null) {
                                val b = bitmap ?: return@clickable
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { StoryCards.save(context, b) }
                                    message = if (ok) "Сохранено в Pictures/Glow" else "Не получилось сохранить"
                                }
                            }.padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("В галерею", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
            }
            message?.let { Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
}
