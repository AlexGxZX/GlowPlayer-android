package com.glow.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glow.player.data.AppStyle
import com.glow.player.data.GlassLevel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/*
 * Material Glass: структура — Material You, «хром» — жидкое стекло.
 * Стеклянные только мини-плеер, навигация, кнопки управления, очередь и меню —
 * карточки и фон остаются тональными, чтобы интерфейс не превращался в кашу.
 */

val Ui.mGlass: Boolean get() = style == AppStyle.MATERIAL_GLASS

/** Можно ли реально размывать фон под стеклом (Android 12+ и включено в настройках). */
val Ui.canBlur: Boolean
    get() = (style == AppStyle.GLASS || style == AppStyle.MATERIAL_GLASS) && glassBlur && android.os.Build.VERSION.SDK_INT >= 31

/** Параметры стекла для уровня интенсивности. */
data class GlassSpec(
    /** Плотность подложки 0…1: Subtle — почти непрозрачно. */
    val fill: Float,
    /** Насколько стекло окрашено цветом обложки. */
    val tint: Float,
    val blur: Dp,
    val border: Float,
    /** Сила верхнего блика. */
    val sheen: Float,
    /** Цветной диагональный блик — «преломление». */
    val refraction: Float,
)

fun GlassLevel.spec(): GlassSpec = when (this) {
    GlassLevel.SUBTLE -> GlassSpec(fill = 0.82f, tint = 0.16f, blur = 14.dp, border = 0.14f, sheen = 0.07f, refraction = 0f)
    GlassLevel.BALANCED -> GlassSpec(fill = 0.46f, tint = 0.26f, blur = 26.dp, border = 0.24f, sheen = 0.16f, refraction = 0.55f)
    GlassLevel.EXTREME -> GlassSpec(fill = 0.16f, tint = 0.34f, blur = 42.dp, border = 0.36f, sheen = 0.28f, refraction = 1f)
}

/**
 * Тонированное жидкое стекло. С [haze] и включённым размытием — настоящий blur того, что под панелью;
 * без него — плотнее, чтобы текст под стеклом не мешал читать.
 */
@Composable
fun Modifier.liquidGlass(shape: Shape, haze: HazeState? = null): Modifier {
    val ui = LocalUi.current
    val s = ui.glassLevel.spec()
    val tint = ui.glassTint
    val base = ui.t.bg
    val blurred = haze != null && ui.canBlur
    val clipped = this.clip(shape)
    val body = if (blurred) {
        clipped.hazeEffect(haze!!) {
            backgroundColor = base
            tints = listOf(
                HazeTint(lerp(base, tint, 0.25f).copy(alpha = s.fill.coerceAtLeast(0.08f))),
                HazeTint(tint.copy(alpha = s.tint * 0.55f)),
            )
            blurRadius = s.blur
            noiseFactor = 0.03f
        }
    } else {
        val a = (s.fill + 0.42f).coerceAtMost(0.95f)
        clipped.background(
            Brush.linearGradient(
                listOf(
                    lerp(base, tint, 0.20f + s.tint * 0.4f).copy(alpha = a),
                    lerp(base, tint, 0.08f + s.tint * 0.2f).copy(alpha = (a + 0.04f).coerceAtMost(0.97f)),
                ),
            ),
        )
    }
    return body
        .drawBehind {
            // Блик сверху — свет падает на стекло.
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = s.sheen), 0.5f to Color.Transparent))
            if (s.refraction > 0f) {
                drawRect(
                    Brush.linearGradient(
                        0.25f to Color.Transparent,
                        0.5f to lerp(tint, Color.White, 0.4f).copy(alpha = 0.16f * s.refraction),
                        0.75f to Color.Transparent,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height),
                    ),
                )
            }
        }
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = (s.border * 1.7f).coerceAtMost(0.7f)),
                    tint.copy(alpha = s.border),
                    Color.White.copy(alpha = s.border * 0.35f),
                ),
            ),
            shape,
        )
}

/** Панели и меню: Material You + лёгкое стекло. В остальных стилях — как было. */
@Composable
fun Modifier.panelSurface(shape: Shape): Modifier {
    val ui = LocalUi.current
    val t = ui.t
    val base = this.depthLayer(shape, 2)
    return when {
        ui.mGlass -> {
            val tint = ui.glassTint
            val extreme = ui.glassLevel == GlassLevel.EXTREME
            base.clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerp(t.surfaceStrong, tint, 0.14f).copy(alpha = if (extreme) 0.90f else 0.97f),
                            t.surfaceStrong.copy(alpha = if (extreme) 0.93f else 0.98f),
                        ),
                    ),
                )
                .drawBehind {
                    drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.3f to Color.Transparent))
                }
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), tint.copy(alpha = 0.12f))), shape)
        }
        ui.style == AppStyle.GLASS -> base.clip(shape).background(Color(0xF21A1A24)).border(1.dp, t.line, shape)
        else -> base.clip(shape).background(t.surfaceStrong.copy(alpha = 1f)).border(1.dp, t.line, shape)
    }
}

/** Небольшая стеклянная круглая кнопка. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = LocalUi.current.t.text,
) {
    var hint by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .tourSpot(spotOf(description))
            .pressable(bounded = false, onLongClick = { hint = true }, onClick = onClick)
            .liquidGlass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize))
        HintBubble(description, hint) { hint = false }
    }
}

/** Объёмная стеклянная кнопка воспроизведения: градиент, блик сверху, отражение снизу, светлый ободок. */
@Composable
fun GlassOrbButton(
    onClick: () -> Unit,
    pulse: () -> Float,
    modifier: Modifier = Modifier,
    size: Dp = 82.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val ui = LocalUi.current
    val tint = ui.glassTint
    val s = ui.glassLevel.spec()
    Box(
        modifier
            .size(size)
            .pressable(bounded = false, haptic = true, onClick = onClick)
            .graphicsLayer {
                val p = pulse()
                scaleX = 1f + 0.05f * p
                scaleY = 1f + 0.05f * p
            }
            .shadow(if (ui.glow > 0.05f) 22.dp else 8.dp, CircleShape, ambientColor = tint, spotColor = tint)
            .clip(CircleShape)
            .drawBehind {
                val w = this.size.width
                val h = this.size.height
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            lerp(tint, Color.White, 0.45f).copy(alpha = 0.95f),
                            tint.copy(alpha = 0.80f),
                            lerp(tint, Color.Black, 0.55f).copy(alpha = 0.92f),
                        ),
                        center = Offset(w * 0.36f, h * 0.30f),
                        radius = w * 0.95f,
                    ),
                )
                // Отражение снизу — свет проходит сквозь стекло.
                drawCircle(
                    Brush.radialGradient(
                        listOf(lerp(tint, Color.White, 0.6f).copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(w * 0.5f, h * 1.02f),
                        radius = w * 0.45f,
                    ),
                )
                // Блик сверху.
                drawOval(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.40f + s.sheen), Color.White.copy(alpha = 0f)),
                        startY = h * 0.06f,
                        endY = h * 0.46f,
                    ),
                    topLeft = Offset(w * 0.20f, h * 0.06f),
                    size = Size(w * 0.60f, h * 0.36f),
                )
                drawCircle(
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.08f), tint.copy(alpha = 0.5f))),
                    radius = w / 2f - 1.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Плавающая панель навигации по медиатеке — в оформлении каждой темы:
 * стеклянная капсула (Glass, Material Glass), строгая полоса (Swiss), белая с тенью (Light),
 * с золотом (Premium), с переливом (Holo) и т.д.
 */
@Composable
fun FloatingNavBar(selected: LibTab, onSelect: (LibTab) -> Unit, haze: HazeState?, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val t = ui.t
    // Какие вкладки на панели и в каком порядке — настраивается; остальное в «Ещё».
    val main = ui.navTabs.mapNotNull { n -> LibTab.entries.firstOrNull { it.name == n } }.take(5).map { it to navIcon(it) }
    val extra = LibTab.entries.filter { tab -> main.none { it.first == tab } }
    var moreOpen by remember { mutableStateOf(false) }
    val swiss = ui.style == AppStyle.SWISS
    val shape: Shape = if (swiss || t.square) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(if (ui.style == AppStyle.ORGANIC) 34.dp else 32.dp)
    // 1.7: вид меню по характеру стиля (Character.kt). Капсула и Swiss — как раньше.
    val nav = characterFor(ui.style).nav
    val flush = swiss || nav == NavKind.BAR
    val container: Modifier = when {
        nav == NavKind.DOCK -> Modifier
            .clip(RoundedCornerShape(22.dp))
            // Подложка: иначе заголовки ленты просвечивают сквозь значки.
            .background(t.surfaceStrong.copy(alpha = 0.96f))
            .background(Brush.horizontalGradient(listOf(ui.accent.copy(alpha = 0.30f), t.surfaceStrong)))
            .border(1.dp, ui.accent.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
        nav == NavKind.LINE -> Modifier
            .background(t.surfaceStrong.copy(alpha = 0.92f))
            .drawBehind { drawRect(ui.accent, size = Size(size.width, 1.dp.toPx())) }
        nav == NavKind.UNDERLINE -> Modifier
            // Подложка нужна: без неё подписи вкладок налезают на контент.
            .background(t.surfaceStrong.copy(alpha = 0.92f))
            .drawBehind { drawRect(Brush.horizontalGradient(HOLO_COLORS), size = Size(size.width, 1.dp.toPx())) }
        nav == NavKind.BAR && !swiss -> Modifier
            .background(t.surfaceStrong)
            .drawBehind { drawRect(t.line, size = Size(size.width, 2.dp.toPx())) }
        else -> when (ui.style) {
        AppStyle.GLASS, AppStyle.MATERIAL_GLASS -> Modifier.liquidGlass(shape, haze)
        AppStyle.SWISS -> Modifier
            .background(t.surface)
            .drawBehind { drawRect(t.text, size = Size(size.width, 2.dp.toPx())) }
        AppStyle.LIGHT -> Modifier
            .shadow(18.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .clip(shape)
            .background(Color.White)
            .border(1.dp, t.line, shape)
        AppStyle.PREMIUM -> Modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF1A1916), Color(0xFF0E0E0D))))
            .border(1.dp, Brush.horizontalGradient(listOf(ui.accent.copy(alpha = 0.15f), ui.accent.copy(alpha = 0.6f), ui.accent.copy(alpha = 0.15f))), shape)
        AppStyle.HOLO -> Modifier
            .clip(shape)
            .background(t.surfaceStrong)
            .border(1.5.dp, Brush.sweepGradient(HOLO_COLORS + HOLO_COLORS.first()), shape)
        else -> if (ui.traits.minimal) Modifier
            .then(if (ui.traits.softShadows) Modifier.shadow(12.dp, shape, ambientColor = Color(0x80000000), spotColor = Color(0x80000000)) else Modifier)
            .clip(shape)
            .background(t.surfaceStrong.copy(alpha = 0.98f))
            .border(ui.traits.border.coerceIn(1.dp, 2.dp), t.line, shape)
        else Modifier
            .shadow(if (ui.glow > 0.05f) 16.dp else 6.dp, shape, ambientColor = ui.accent, spotColor = ui.accent)
            .clip(shape)
            .background(t.surfaceStrong.copy(alpha = 0.97f))
            .border(1.dp, t.line, shape)
        }
    }
    // Пиксельный шрифт: ширина вкладки по длине подписи, чтобы соседние не слипались.
    val pixel = pixelUi()
    fun slot(label: String, plain: Float): Float = if (pixel) I18n.tr(shortTab(label)).length + 1.2f else plain
    val moreLabel = if (selected in extra) selected.label else "Ещё"
    Row(
        modifier
            .padding(horizontal = if (flush) 0.dp else 20.dp)
            .fillMaxWidth()
            .height(64.dp)
            .tourSpot("tabs")
            .then(container)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        main.forEach { (tab, icon) ->
            NavItem(tab.label, icon, tab == selected, Modifier.weight(slot(tab.label, 1f))) { onSelect(tab) }
        }
        Box(Modifier.weight(slot(moreLabel, 0.8f))) {
            NavItem(
                moreLabel,
                Icons.Rounded.MoreHoriz,
                selected in extra,
                Modifier.fillMaxWidth(),
            ) { moreOpen = true }
            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                extra.forEach { tab ->
                    DropdownMenuItem(
                        text = { Text(tab.label, fontWeight = if (tab == selected) FontWeight.ExtraBold else FontWeight.Normal) },
                        onClick = {
                            onSelect(tab)
                            moreOpen = false
                        },
                    )
                }
            }
        }
    }
}

private fun navIcon(tab: LibTab): ImageVector = when (tab) {
    LibTab.HOME -> Icons.Rounded.Home
    LibTab.TRACKS -> Icons.Rounded.MusicNote
    LibTab.ALBUMS -> Icons.Rounded.Album
    LibTab.ARTISTS -> Icons.Rounded.Person
    LibTab.PLAYLISTS -> Icons.Rounded.QueueMusic
    LibTab.FAVORITES -> Icons.Rounded.Favorite
    LibTab.GENRES -> Icons.Rounded.Category
    LibTab.FOLDERS -> Icons.Rounded.Folder
}

/** Короткие подписи вкладок — когда полная не помещается. */
private fun shortTab(label: String): String = when (label) {
    LibTab.PLAYLISTS.label -> "Списки"
    LibTab.ARTISTS.label -> "Артисты"
    LibTab.FAVORITES.label -> "Любимое"
    else -> label
}

@Composable
private fun NavItem(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t = ui.t
    val swiss = ui.style == AppStyle.SWISS
    val nav = characterFor(ui.style).nav
    // Широкому пиксельному шрифту: короткие подписи и небольшое скругление, иначе край вкладки срезает буквы.
    val pixel = pixelUi()
    val pillTarget = when {
        nav == NavKind.UNDERLINE || nav == NavKind.LINE -> Color.Transparent
        nav == NavKind.DOCK && on -> ui.accent.copy(alpha = 0.35f)
        !on -> Color.Transparent
        ui.style == AppStyle.MATERIAL_GLASS -> lerp(ui.glassTint, Color.White, 0.25f).copy(alpha = 0.30f)
        ui.style == AppStyle.GLASS -> Color.White.copy(alpha = 0.22f)
        swiss -> ui.accent
        ui.style == AppStyle.LIGHT -> ui.accent.copy(alpha = 0.12f)
        ui.style == AppStyle.HOLO -> HOLO_COLORS[1].copy(alpha = 0.22f)
        else -> ui.accent.copy(alpha = 0.22f)
    }
    val fgTarget = when {
        nav == NavKind.LINE && on -> ui.accentText
        !on -> t.muted
        swiss -> Color(0xFF0E0E0E)
        ui.style == AppStyle.LIGHT || ui.style == AppStyle.PREMIUM -> ui.accentText
        else -> t.text
    }
    val pill by animateColorAsState(pillTarget, tween(if (ui.animations) 260 else 0), label = "navPill")
    val fg by animateColorAsState(fgTarget, tween(if (ui.animations) 260 else 0), label = "navFg")
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(
        modifier
            .fillMaxHeight()
            .padding(vertical = if (swiss) 0.dp else 6.dp)
            .clip(if (swiss) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(if (pixel) 10.dp else if (nav == NavKind.DOCK) 16.dp else 18.dp))
            .background(pill)
            .drawBehind {
                // Индикатор выбранной вкладки: градиентная черта (Holo) или точка (Premium, Immersive).
                if (on && nav == NavKind.UNDERLINE) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(HOLO_COLORS),
                        topLeft = Offset(size.width * 0.3f, size.height - 4.dp.toPx()),
                        size = Size(size.width * 0.4f, 3.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                    )
                }
                if (on && nav == NavKind.LINE) {
                    drawCircle(ui.accent, radius = 2.5.dp.toPx(), center = Offset(size.width / 2f, size.height - 3.dp.toPx()))
                }
            }
            .clickable(role = Role.Tab) {
                if (!on) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                onClick()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        // В доке подпись только у выбранной вкладки.
        if (on || nav != NavKind.DOCK) FitText(
            label.let { if (swiss) it.uppercase() else it },
            Modifier.padding(horizontal = 1.dp),
            color = fg,
            fontSize = if (swiss) 9.sp else 10.sp,
            fontWeight = if (on || swiss) FontWeight.Bold else FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            short = shortTab(label).let { if (swiss) it.uppercase() else it },
            min = 0.75f,
        )
    }
}

/** Высота плавающей навигации вместе с отступом — для нижних отступов списков. */
val GlassNavHeight = 76.dp
