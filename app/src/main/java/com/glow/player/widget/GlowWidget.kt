package com.glow.player.widget

import kotlinx.coroutines.flow.first
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.glow.player.MainActivity
import com.glow.player.R
import com.glow.player.data.Artwork
import com.glow.player.data.Track
import com.glow.player.playback.NowPlaying
import com.glow.player.playback.NowPlayingInfo
import com.glow.player.playback.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext

/** Виджет на главный экран: обложка, свечение её цвета, название и кнопки. */
class GlowWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(DpSize(180.dp, 70.dp), DpSize(260.dp, 90.dp), DpSize(320.dp, 120.dp))
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val np = NowPlaying.state.value
        val cover = np?.let {
            Artwork.load(
                context,
                Track(it.trackId, it.uri, it.title, it.artist, "", 0L, 0L, 0L, ""),
                256,
            )
        }
        val accent = cover?.let { Artwork.accent(it, np.trackId) } ?: 0xFF7C5CFF.toInt()
        // Вид виджета из настроек: тон, прозрачность, скругление.
        val look = runCatching { com.glow.player.data.SettingsRepository(context).settings.first().look }.getOrNull()
            ?: com.glow.player.data.Look()
        val glow = glowBackground(accent, look)
        provideContent { Content(np, cover, glow, look.widgetRadius) }
    }

    @Composable
    private fun Content(np: NowPlayingInfo?, cover: Bitmap?, glow: Bitmap, radius: Int = 24) {
        val white = ColorProvider(Color.White)
        val soft = ColorProvider(Color(0xB3FFFFFF))
        Box(
            GlanceModifier
                .fillMaxSize()
                .cornerRadius(radius.coerceIn(0, 40).dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Image(ImageProvider(glow), contentDescription = null, modifier = GlanceModifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Row(
                GlanceModifier.fillMaxSize().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (cover != null) {
                    Image(
                        ImageProvider(cover),
                        contentDescription = null,
                        modifier = GlanceModifier.size(56.dp).cornerRadius(14.dp),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Image(
                        ImageProvider(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = GlanceModifier.size(56.dp),
                    )
                }
                Spacer(GlanceModifier.width(12.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(
                        np?.title?.ifBlank { null } ?: "Glow",
                        maxLines = 1,
                        style = TextStyle(color = white, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        np?.artist?.ifBlank { null } ?: "Нажми, чтобы открыть",
                        maxLines = 1,
                        style = TextStyle(color = soft, fontSize = 12.sp),
                    )
                }
                if (np != null) {
                    Image(
                        ImageProvider(R.drawable.ic_w_prev),
                        contentDescription = "Предыдущий",
                        modifier = GlanceModifier.size(40.dp).padding(8.dp).clickable(actionRunCallback<PrevAction>()),
                    )
                    Image(
                        ImageProvider(if (np.isPlaying) R.drawable.ic_w_pause else R.drawable.ic_w_play),
                        contentDescription = if (np.isPlaying) "Пауза" else "Играть",
                        modifier = GlanceModifier.size(44.dp).padding(6.dp).clickable(actionRunCallback<ToggleAction>()),
                    )
                    Image(
                        ImageProvider(R.drawable.ic_w_next),
                        contentDescription = "Следующий",
                        modifier = GlanceModifier.size(40.dp).padding(8.dp).clickable(actionRunCallback<NextAction>()),
                    )
                }
            }
        }
    }

    /** Тёмный фон с мягким пятном света цвета обложки. */
    private fun glowBackground(accent: Int, look: com.glow.player.data.Look): Bitmap {
        val w = 640
        val h = 240
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val alpha = (look.widgetAlpha.coerceIn(0.2f, 1f) * 255).toInt()
        val base = when (look.widgetTint) {
            com.glow.player.data.WidgetTint.LIGHT -> 0x3A3A44
            com.glow.player.data.WidgetTint.ACCENT -> androidx.core.graphics.ColorUtils.blendARGB(accent, 0xFF000000.toInt(), 0.55f) and 0x00FFFFFF
            com.glow.player.data.WidgetTint.DARK -> 0x0B0B0F
        }
        canvas.drawColor((alpha shl 24) or base)
        val transparent = accent and 0x00FFFFFF
        val strong = (accent and 0x00FFFFFF) or (0x99 shl 24)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(110f, h / 2f, 300f, strong, transparent, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        return bmp
    }

    companion object {
        suspend fun refresh(context: Context) {
            GlowWidget().updateAll(context)
            runCatching { CoverWidget().updateAll(context) }
        }
    }
}

class GlowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlowWidget()
}

private suspend fun withController(context: Context, block: suspend (MediaController) -> Unit) = withContext(Dispatchers.Main) {
    val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
    val controller = MediaController.Builder(context, token).buildAsync().await()
    try {
        block(controller)
    } finally {
        controller.release()
    }
}

class ToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withController(context) { c ->
            if (c.isPlaying) c.pause() else {
                c.prepare()
                c.play()
            }
            // Glow был выгружен: ждём, пока служба поднимет сохранённую очередь, иначе она закроется вместе с нами.
            if (c.mediaItemCount == 0) kotlinx.coroutines.withTimeoutOrNull(8_000) { while (!c.isPlaying) kotlinx.coroutines.delay(100) }
        }
    }
}

class NextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withController(context) { it.seekToNext() }
    }
}

class PrevAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        withController(context) { it.seekToPrevious() }
    }
}
