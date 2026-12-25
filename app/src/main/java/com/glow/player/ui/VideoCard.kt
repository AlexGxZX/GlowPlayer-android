package com.glow.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 2.4: кадр-открытка (фишка 11) — та же вёрстка, что на ПК: размытый фон, кадр в рамке стиля, подпись. */
internal class PostcardLook(val light: Boolean, val square: Boolean, val neon: Boolean, val border: Boolean, val accent: Int, val bold: Typeface, val plain: Typeface)

/** Кадр, снятый с экрана видео, и подпись к нему. */
internal class Postcard(val frame: Bitmap, val title: String, val line: String)

internal object VideoCards {
    private const val W = 1600
    private const val PAD = 80f

    fun render(card: Postcard, look: PostcardLook): Bitmap {
        val iw = W - PAD * 2
        val ih = iw * card.frame.height / card.frame.width
        val h = (PAD + ih + 200).toInt()
        val out = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        // Размытие уменьшением: программный Canvas другого до Android 12 не умеет.
        val tiny = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(card.frame, 96, 54, true), 14, 8, true)
        val soft = Bitmap.createScaledBitmap(tiny, 100, 100 * h / W, true)
        c.drawBitmap(soft, null, RectF(-120f, -120f, W + 120f, h + 120f), smooth)
        c.drawColor(if (look.light) 0x9EFFFFFF.toInt() else 0x8006060A.toInt())

        val r = RectF(PAD, PAD, PAD + iw, PAD + ih)
        val round = if (look.square) 0f else 30f
        val accent = look.accent or (0xFF shl 24)
        c.drawRoundRect(r, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            setShadowLayer(if (look.neon) 110f else 70f, 0f, 0f, accent)
        })
        c.save()
        c.clipPath(android.graphics.Path().apply { addRoundRect(r, round, round, android.graphics.Path.Direction.CW) })
        c.drawBitmap(card.frame, null, r, smooth)
        c.restore()
        if (look.neon || look.border) c.drawRoundRect(r, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (look.border) 6f else 4f
            color = accent
        })

        val ink = if (look.light) 0xFF14141A.toInt() else android.graphics.Color.WHITE
        fun paint(size: Float, face: Typeface, alpha: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; typeface = face; color = ink; this.alpha = (alpha * 255).toInt()
        }
        fun draw(text: String, y: Float, p: TextPaint, width: Float) =
            c.drawText(TextUtils.ellipsize(text, p, width, TextUtils.TruncateAt.END).toString(), PAD, y, p)
        val brand = paint(40f, look.bold, 0.8f).apply { textAlign = Paint.Align.RIGHT }
        val brandWidth = brand.measureText("Glow")
        draw(card.title, PAD + ih + 100, paint(56f, look.bold, 1f), iw)
        draw(card.line, PAD + ih + 152, paint(34f, look.plain, 0.72f), iw - brandWidth - 40)
        c.drawText("Glow", PAD + iw, PAD + ih + 152, brand)
        return out
    }

    fun share(context: Context, bmp: Bitmap, title: String) = StoryCards.share(context, bmp, title)
    fun save(context: Context, bmp: Bitmap) = StoryCards.save(context, bmp)
}

@Composable
internal fun postcardLook(): PostcardLook {
    val ui = LocalUi.current
    val family = LocalTextStyle.current.fontFamily
    val resolver = LocalFontFamilyResolver.current
    val bold = remember(family) { runCatching { resolver.resolve(family, FontWeight.Bold).value as Typeface }.getOrDefault(Typeface.DEFAULT_BOLD) }
    val plain = remember(family) { runCatching { resolver.resolve(family, FontWeight.Normal).value as Typeface }.getOrDefault(Typeface.DEFAULT) }
    val skin = videoSkin()
    return remember(ui.style, ui.accent, bold) {
        PostcardLook(ui.t.isLight, ui.t.square, ui.t.glowFactor >= 1f && !ui.t.isLight, skin.border != null, ui.accent.toArgb(), bold, plain)
    }
}

@Composable
internal fun PostcardDialog(card: Postcard, onDismiss: () -> Unit) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val look = postcardLook()
    var message by remember { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, card, look) { value = withContext(Dispatchers.Default) { VideoCards.render(card, look) } }
    BackHandler { onDismiss() }
    Column(
        Modifier.fillMaxSize().background(Color(0xF50A0A10))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .statusBarsPadding().navigationBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Открытка из кадра", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundIconButton(Icons.Rounded.Close, "Закрыть", onDismiss, tint = Color.White)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            val b = bitmap
            if (b == null) CircularProgressIndicator(color = ui.accent)
            else Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        message?.let {
            Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CardButton("Поделиться", ui.accent, Modifier.weight(1f)) {
                bitmap?.let { if (!VideoCards.share(context, it, card.title)) message = "Не получилось поделиться" }
            }
            if (Build.VERSION.SDK_INT >= 29) CardButton("В галерею", Color.White.copy(alpha = 0.12f), Modifier.weight(1f)) {
                val b = bitmap ?: return@CardButton
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { VideoCards.save(context, b) }
                    message = if (ok) "Сохранено в Pictures/Glow" else "Не получилось сохранить"
                }
            }
        }
    }
}

@Composable
private fun CardButton(text: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(if (LocalUi.current.t.square) 0.dp else 26.dp)).background(color).clickable(onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}
