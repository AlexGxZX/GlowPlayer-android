package com.glow.player.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.glow.player.IntentBus
import com.glow.player.MainActivity
import com.glow.player.R
import com.glow.player.data.Artwork
import com.glow.player.data.LibraryStore
import com.glow.player.data.Playlist
import com.glow.player.data.Track
import com.glow.player.playback.NowPlaying
import com.glow.player.playback.NowPlayingInfo

/** Виджет-обложка: большая обложка, название и кнопка play/pause поверх неё. */
class CoverWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val np = NowPlaying.state.value
        val cover = np?.let {
            Artwork.load(context, Track(it.trackId, it.uri, it.title, it.artist, "", 0L, 0L, 0L, ""), 512)
        }
        provideContent { Content(context, np, cover) }
    }

    @Composable
    private fun Content(context: Context, np: NowPlayingInfo?, cover: Bitmap?) {
        val open = Intent(context, MainActivity::class.java)
            .putExtra(IntentBus.EXTRA_OPEN_PLAYER, true)
            .setData(Uri.parse("glow://player"))
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(Color(0xFF0B0B0F)).clickable(actionStartActivity(open)),
            contentAlignment = Alignment.BottomStart,
        ) {
            if (cover != null) {
                Image(ImageProvider(cover), contentDescription = null, modifier = GlanceModifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Image(ImageProvider(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = GlanceModifier.fillMaxSize())
            }
            Row(
                GlanceModifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(np?.title?.ifBlank { null } ?: "Glow", maxLines = 1, style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    Text(np?.artist.orEmpty(), maxLines = 1, style = TextStyle(color = ColorProvider(Color(0xB3FFFFFF)), fontSize = 11.sp))
                }
                if (np != null) {
                    Image(
                        ImageProvider(if (np.isPlaying) R.drawable.ic_w_pause else R.drawable.ic_w_play),
                        contentDescription = if (np.isPlaying) "Пауза" else "Играть",
                        modifier = GlanceModifier.size(40.dp).padding(6.dp).clickable(actionRunCallback<ToggleAction>()),
                    )
                }
            }
        }
    }
}

class CoverWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CoverWidget()
}

/** Быстрый запуск плейлистов: нажал — плейлист заиграл. */
class PlaylistsWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(DpSize(180.dp, 110.dp), DpSize(260.dp, 180.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = LibraryStore(context)
        store.load()
        val lists = store.playlists.value.take(6)
        provideContent { Content(context, lists) }
    }

    @Composable
    private fun Content(context: Context, lists: List<Playlist>) {
        val tints = listOf(0xFF7C5CFF, 0xFFFF6B3D, 0xFF2EC4B6, 0xFFFFC43D, 0xFFE0324D, 0xFF8FB4FF)
        Column(
            GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(Color(0xFF0E0D12)).padding(12.dp),
        ) {
            Text("Плейлисты", style = TextStyle(color = ColorProvider(Color(0xB3FFFFFF)), fontSize = 12.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(6.dp))
            if (lists.isEmpty()) {
                Text(
                    "Создай плейлист в Glow — он появится здесь",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp),
                    modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>()),
                )
            }
            lists.forEachIndexed { i, p ->
                val intent = Intent(context, MainActivity::class.java)
                    .putExtra(IntentBus.EXTRA_PLAYLIST, p.id)
                    .setData(Uri.parse("glow://playlist/${p.id}"))
                Row(
                    GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(actionStartActivity(intent)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(GlanceModifier.size(26.dp).cornerRadius(8.dp).background(Color(tints[i % tints.size])), contentAlignment = Alignment.Center) {
                        Image(ImageProvider(R.drawable.ic_w_play), contentDescription = null, modifier = GlanceModifier.size(16.dp))
                    }
                    Spacer(GlanceModifier.width(10.dp))
                    Text(p.name, maxLines = 1, style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                }
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) {
            PlaylistsWidget().updateAll(context)
        }
    }
}

class PlaylistsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlaylistsWidget()
}
