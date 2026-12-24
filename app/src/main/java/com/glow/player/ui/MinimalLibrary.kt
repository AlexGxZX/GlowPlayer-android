package com.glow.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.Track

/** Строка трека в медиатеке — своя у каждого минималистичного стиля. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MinimalTrackRow(
    track: Track,
    number: Int,
    current: Boolean,
    onLongClick: (() -> Unit)?,
    checked: Boolean?,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val t = ui.t
    val click = Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick)
    val hl = if (ui.traits.accent == AccentRule.NONE) t.text else ui.accentText
    val num = number.toString().padStart(3, '0')
    val right: @Composable () -> Unit = {
        if (checked != null) CheckMark(checked)
    }

    when (ui.style) {
        // Таблица: моноширинные номера, время справа, линия-разделитель.
        AppStyle.DOT_MATRIX -> {
            val mono = FontFamily.Monospace
            val numColor = when (ui.style) {
                AppStyle.DOT_MATRIX -> if (current) Color(0xFFFF3B30) else t.muted
                else -> t.muted
            }
            Column {
                Row(click.fillMaxWidth().height(56.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (current) "▶  " else num, color = numColor, fontSize = 12.sp, fontFamily = mono, modifier = Modifier.width(44.dp))
                    if (false) Box(Modifier.width(1.dp).height(56.dp).background(t.line))
                    Column(Modifier.weight(1f).padding(start = if (false) 10.dp else 0.dp)) {
                        val upper = ui.style == AppStyle.DOT_MATRIX || false
                        Text(
                            if (upper) track.title.uppercase() else track.title,
                            color = if (current) hl else t.text, fontSize = 15.sp, fontFamily = if (false) null else mono,
                            fontWeight = if (false) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(track.artist, color = t.muted, fontSize = 11.sp, fontFamily = mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (false && track.mime.isNotBlank()) {
                        Text(
                            track.mime.substringAfter('/').replace("mpeg", "mp3").replace("x-", "").uppercase(),
                            color = t.muted, fontSize = 9.sp, fontFamily = mono,
                            modifier = Modifier.border(1.dp, t.line, RoundedCornerShape(2.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (checked != null) right() else Text(formatTime(track.durationMs), color = t.muted, fontSize = 12.sp, fontFamily = mono)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
            }
        }

        // Brutalist: каждая строка — плита в толстой рамке.
        AppStyle.BRUTALIST -> Row(
            click.fillMaxWidth().padding(vertical = 4.dp).height(60.dp)
                .background(if (current) Color.White else Color.Black)
                .border(3.dp, Color.White)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (current) Color.Black else Color.White
            Column(Modifier.weight(1f)) {
                Text(track.title.uppercase(), color = fg, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist.uppercase(), color = fg.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1)
            }
            if (checked != null) right() else Text(formatTime(track.durationMs), color = fg, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }

        // Modular: каждая строка — отдельная плитка.
        AppStyle.MODULAR -> {
            val shape = RoundedCornerShape(if (false) 18.dp else 12.dp)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .then(if (false) Modifier.shadow(6.dp, shape, ambientColor = Color(0x99000000), spotColor = Color(0x99000000)) else Modifier)
                    .clip(shape).background(if (current) t.surfaceStrong else t.surface)
                    .then(click).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(track, Modifier.size(44.dp), RoundedCornerShape(if (false) 12.dp else 8.dp), size = 144)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = if (current) hl else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, pixelLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = t.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (checked != null) right() else Text(formatTime(track.durationMs), color = t.muted, fontSize = 12.sp)
            }
        }

        // Gallery: крупная обложка, подпись как в каталоге.
        AppStyle.GALLERY -> Row(
            click.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val museum = false
            Box(
                if (museum) Modifier.shadow(6.dp, RectangleShape).background(Color.White).padding(5.dp) else Modifier,
            ) { CoverArt(track, Modifier.size(if (museum) 58.dp else 72.dp), RectangleShape, size = 192) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title, color = if (current) hl else t.text, fontSize = 15.sp,
                    fontFamily = if (museum) FontFamily.Serif else null,
                    fontStyle = if (museum) FontStyle.Italic else FontStyle.Normal,
                    fontWeight = if (museum) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(track.artist, track.year.takeIf { it > 0 }?.toString()).joinToString(", "),
                    color = t.muted, fontSize = 12.sp, fontFamily = if (museum) FontFamily.Serif else null, maxLines = 1,
                )
            }
            right()
        }

        // Остальные: спокойная строка, у Champagne — засечки.
        else -> {
            val serif = ui.style == AppStyle.CHAMPAGNE
            val coverShape = when (ui.style) {
                AppStyle.NORDIC -> RoundedCornerShape(14.dp)
                AppStyle.CHAMPAGNE -> CircleShape
                else -> RoundedCornerShape(6.dp)
            }
            Row(
                click.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(track, Modifier.size(46.dp), coverShape, size = 144)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title, color = if (current) hl else t.text, fontSize = 15.sp,
                        fontFamily = if (serif) FontFamily.Serif else null,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(track.artist, color = t.muted, fontSize = 12.sp, fontFamily = if (serif) FontFamily.Serif else null, fontStyle = if (serif) FontStyle.Italic else FontStyle.Normal, maxLines = 1)
                }
                if (checked != null) right() else Text(formatTime(track.durationMs), color = t.muted, fontSize = 12.sp)
            }
        }
    }
}
