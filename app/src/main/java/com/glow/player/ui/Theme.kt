package com.glow.player.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.glow.player.data.AppStyle
import com.glow.player.data.Backdrop
import com.glow.player.data.CoverMotion
import com.glow.player.data.CoverStyle
import com.glow.player.data.ProgressStyle

/** Набор «токенов» визуального стиля. Новый стиль = новый набор значений. */
@Immutable
data class Tokens(
    val bg: Color,
    val text: Color,
    val muted: Color,
    val surface: Color,
    val surfaceStrong: Color,
    val line: Color,
    val defaultAccent: Color,
    val isLight: Boolean = false,
    /** Насколько сильно стиль использует свечение от обложки (0 — совсем нет). */
    val glowFactor: Float = 1f,
    val radius: Dp = 20.dp,
    val coverRadius: Dp = 28.dp,
    val primaryButton: Color = Color(0xFFF4F4F6),
    val onPrimaryButton: Color = Color(0xFF0B0B0F),
) {
    val cardShape: Shape get() = if (radius == 0.dp) RectangleShape else RoundedCornerShape(radius)

    /** Квадратный ли стиль (Swiss). Immersive с прямой обложкой при этом скруглён. */
    val square: Boolean get() = radius == 0.dp
    val coverShape: Shape get() = if (coverRadius == 0.dp) RectangleShape else RoundedCornerShape(coverRadius)
}

fun tokensFor(style: AppStyle, accent: Color): Tokens = minimalTokens(style, accent) ?: md3Tokens(style, accent) ?: nightTokens(style, accent) ?: when (style) {
    AppStyle.AURA -> Tokens(
        bg = Color(0xFF0B0B0F),
        text = Color(0xFFF4F4F6),
        muted = Color(0xFF9A9AA6),
        surface = Color(0x0FFFFFFF),
        surfaceStrong = Color(0xEB1C1C24),
        line = Color(0x12FFFFFF),
        defaultAccent = Color(0xFF7C5CFF),
    )
    AppStyle.DYNAMIC -> {
        // Весь интерфейс окрашивается в цвет обложки.
        val base = lerp(Color(0xFF07070A), accent, 0.30f)
        Tokens(
            bg = base,
            text = Color(0xFFFFFFFF),
            muted = lerp(accent, Color.White, 0.65f).copy(alpha = 0.85f),
            surface = Color.White.copy(alpha = 0.08f),
            surfaceStrong = lerp(base, Color.Black, 0.35f).copy(alpha = 0.95f),
            line = Color.White.copy(alpha = 0.10f),
            defaultAccent = Color(0xFFFF7A59),
            glowFactor = 0.8f,
            radius = 24.dp,
            coverRadius = 32.dp,
            primaryButton = Color.White,
            onPrimaryButton = lerp(base, Color.Black, 0.4f),
        )
    }
    AppStyle.PREMIUM -> Tokens(
        bg = Color(0xFF050505),
        text = Color(0xFFF5F1E8),
        muted = Color(0xFF9C968A),
        surface = Color(0xFF121211),
        surfaceStrong = Color(0xF2161614),
        // Тонкие золотые разделители.
        line = Color(0x33E2B857),
        defaultAccent = Color(0xFFE2B857),
        glowFactor = 0.45f,
        radius = 18.dp,
        coverRadius = 18.dp,
        primaryButton = Color(0xFFE2B857),
        onPrimaryButton = Color(0xFF16120A),
    )
    AppStyle.LIGHT -> Tokens(
        bg = Color(0xFFF6F6F3),
        text = Color(0xFF16161A),
        muted = Color(0xFF6B6B73),
        surface = Color(0xFFFFFFFF),
        surfaceStrong = Color(0xF7FFFFFF),
        line = Color(0xFFE6E6E1),
        defaultAccent = Color(0xFF3F6BFF),
        isLight = true,
        glowFactor = 0.35f,
        radius = 22.dp,
        coverRadius = 26.dp,
        primaryButton = Color(0xFF16161A),
        onPrimaryButton = Color(0xFFFFFFFF),
    )
    AppStyle.SWISS -> Tokens(
        bg = Color(0xFF0E0E0E),
        text = Color(0xFFF2F0EB),
        muted = Color(0xFFA3A19B),
        surface = Color(0xFF1C1C1B),
        surfaceStrong = Color(0xFF1C1C1B),
        line = Color(0xFF2A2A28),
        defaultAccent = Color(0xFFFF4A1C),
        glowFactor = 0f,
        radius = 0.dp,
        coverRadius = 0.dp,
    )
    AppStyle.HOLO -> Tokens(
        bg = Color(0xFF08070F),
        text = Color(0xFFFFFFFF),
        muted = Color(0xBFFFFFFF),
        surface = Color(0x14FFFFFF),
        surfaceStrong = Color(0xF0141226),
        line = Color(0x33FFFFFF),
        defaultAccent = Color(0xFFA8C0FF),
        glowFactor = 0.8f,
        radius = 28.dp,
        coverRadius = 32.dp,
        primaryButton = Color(0xFF110F22),
        onPrimaryButton = Color.White,
    )
    AppStyle.ORGANIC -> Tokens(
        bg = Color(0xFF13160F),
        text = Color(0xFFEFE7D6),
        muted = Color(0xFFA9A492),
        surface = Color(0x12EFE7D6),
        surfaceStrong = Color(0xF21C2016),
        line = Color(0x1FEFE7D6),
        defaultAccent = Color(0xFF8FAA78),
        glowFactor = 0.5f,
        radius = 26.dp,
        coverRadius = 40.dp,
        primaryButton = Color(0xFFE8DCC4),
        onPrimaryButton = Color(0xFF1D2116),
    )
    AppStyle.IMMERSIVE -> {
        val base = lerp(Color(0xFF080606), accent, 0.18f)
        Tokens(
            bg = base,
            text = Color.White,
            muted = Color.White.copy(alpha = 0.72f),
            surface = Color.White.copy(alpha = 0.08f),
            surfaceStrong = lerp(base, Color.Black, 0.3f).copy(alpha = 0.95f),
            line = Color.White.copy(alpha = 0.10f),
            defaultAccent = Color(0xFFE0703A),
            glowFactor = 0.4f,
            radius = 22.dp,
            coverRadius = 0.dp,
            primaryButton = Color.White,
            onPrimaryButton = lerp(base, Color.Black, 0.3f),
        )
    }
    AppStyle.MATERIAL_GLASS -> {
        // Material You: тональные поверхности, слегка окрашенные цветом обложки.
        val v = accent.vivid()
        val base = lerp(Color(0xFF111015), v, 0.07f)
        Tokens(
            bg = base,
            text = lerp(Color(0xFFF6F2FA), v, 0.05f),
            muted = lerp(Color(0xFFB8B3C2), v, 0.22f),
            surface = lerp(Color(0xFF1D1B22), v, 0.12f),
            surfaceStrong = lerp(Color(0xFF27242D), v, 0.16f),
            line = v.copy(alpha = 0.16f),
            defaultAccent = Color(0xFF9A82FF),
            glowFactor = 0.65f,
            radius = 24.dp,
            coverRadius = 32.dp,
            primaryButton = lerp(v, Color.White, 0.62f),
            onPrimaryButton = lerp(v, Color.Black, 0.82f),
        )
    }
    AppStyle.GLASS -> Tokens(
        bg = Color(0xFF07070B),
        text = Color(0xFFFFFFFF),
        muted = Color(0xC7FFFFFF),
        surface = Color(0x1AFFFFFF),
        surfaceStrong = Color(0x29FFFFFF),
        line = Color(0x38FFFFFF),
        defaultAccent = Color(0xFF5B7CFF),
        glowFactor = 0f,
        radius = 28.dp,
        coverRadius = 30.dp,
        primaryButton = Color(0x47FFFFFF),
        onPrimaryButton = Color.White,
    )
    else -> tokensFor(AppStyle.AURA, accent)
}

@Immutable
data class Ui(
    val style: AppStyle,
    val t: Tokens,
    val accent: Color,
    /** Акцент, подогнанный для читаемости на фоне стиля. */
    val accentText: Color,
    val glow: Float,
    val animations: Boolean,
    val particles: Boolean = true,
    val particleShape: com.glow.player.data.ParticleShape = com.glow.player.data.ParticleShape.AUTO,
    val particleIntensity: Float = 0.7f,
    val particleSyncMs: Int = 180,
    val layout: PlayerLayout = PlayerLayout(),
    val glassBlur: Boolean = true,
    /** Плавающая панель навигации внизу медиатеки вместо вкладок сверху. */
    val bottomNav: Boolean = true,
    /** Вкладки нижней панели по порядку (имена LibTab). */
    val navTabs: List<String> = com.glow.player.data.DEFAULT_NAV,
    val oneHand: Boolean = false,
    val coverGestures: Boolean = true,
    /** Энергосбережение сейчас активно. */
    val saving: Boolean = false,
    /** Двухпанельный режим (планшет или телефон боком): медиатека слева, плеер справа. */
    val twoPane: Boolean = false,
    val glassLevel: com.glow.player.data.GlassLevel = com.glow.player.data.GlassLevel.BALANCED,
    /** Оттенок стекла: в Material Glass — цвет обложки, в Glass — белый. */
    val glassTint: Color = Color.White,
    /** Цвета по ролям. В Dynamic Art берутся из обложки, в других стилях — из акцента. */
    val palette: UiPalette = UiPalette.from(accent),
    /** Особенности минималистичных стилей: шрифт, линии, сетка, приборы и т.д. */
    val traits: StyleTraits = traitsFor(style),
    /** Ночные стили: нарисованная сцена вместо обложки. */
    val nightScene: Boolean = false,
    /** Облака, звёзды и созвездие у играющего трека прямо сейчас. */
    val liveNight: Boolean = false,
    /** Свой фон (уже загруженный), затемнение и размытие. */
    val background: androidx.compose.ui.graphics.ImageBitmap? = null,
    val bgDim: Float = 0.45f,
    val bgBlur: Float = 0f,
    /** 1.5: кастомизация (конструктор плеера, плотность списка, эффекты…). */
    val look: com.glow.player.data.Look = com.glow.player.data.Look(),
    val playerBackground: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** 1.9: режим «Глубина» — карточки и обложки с тенью, наклон плеера, пространственные переходы. */
    val depth: Boolean = false,
)

@Immutable
data class UiPalette(
    val progress: Color,
    val particles: Color,
    /** 3–4 оттенка для фона и визуализатора. */
    val visual: List<Color>,
) {
    companion object {
        fun from(accent: Color) = UiPalette(
            progress = accent,
            particles = accent,
            visual = listOf(accent, accent.shiftHue(35f), accent.shiftHue(-40f), accent.shiftHue(160f).copy(alpha = 0.8f)),
        )
    }
}

/** Настройки экрана плеера из «конструктора». */
@Immutable
data class PlayerLayout(
    val cover: CoverStyle = CoverStyle.SQUARE,
    val coverScale: Float = 1f,
    val progress: ProgressStyle = ProgressStyle.LINE,
    val motion: CoverMotion = CoverMotion.BEAT,
    val backdrop: Backdrop = Backdrop.GLOW,
    val minimal: Boolean = false,
    val showAlbum: Boolean = true,
    val showFavorite: Boolean = true,
    val showShuffleRepeat: Boolean = true,
    val showQueue: Boolean = true,
)

val LocalUi = compositionLocalOf {
    val t = tokensFor(AppStyle.AURA, Color(0xFF7C5CFF))
    Ui(AppStyle.AURA, t, t.defaultAccent, t.defaultAccent, 0.75f, true)
}

/** Делает акцент читаемым: на тёмном фоне — светлее, на светлом — темнее. */
fun Color.readableOn(light: Boolean): Color {
    val l = luminance()
    return if (light) {
        if (l > 0.35f) lerp(this, Color.Black, 0.45f) else this
    } else {
        if (l < 0.25f) lerp(this, Color.White, 0.4f) else this
    }
}

/** Цвет из обложки бывает почти серым или почти чёрным — приводим к «светящемуся». */
fun Color.vivid(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.45f)
    hsv[2] = hsv[2].coerceAtLeast(0.70f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

fun Color.shiftHue(degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    // Фильм длиннее часа — с часами: 2:05:10, а не 125:10.
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun tracksWord(n: Int): String {
    val mod10 = n % 10
    val mod100 = n % 100
    val word = when {
        mod10 == 1 && mod100 != 11 -> "трек"
        mod10 in 2..4 && mod100 !in 12..14 -> "трека"
        else -> "треков"
    }
    return "$n $word"
}


/** Нейтральный (серый/белый/чёрный) цвет — такие кнопки при смене темы инвертируются. */
private fun Color.isNeutral(): Boolean {
    val mx = maxOf(red, green, blue)
    val mn = minOf(red, green, blue)
    return mx - mn < 0.12f
}

/**
 * Светлая или тёмная версия любого стиля. Форма, скругления и характер стиля сохраняются,
 * меняются фон, текст и поверхности; цветные кнопки (золото, акцент) остаются цветными.
 */
fun Tokens.themed(light: Boolean, accent: Color): Tokens {
    if (light == isLight) return this
    val translucent = surface.alpha < 0.9f
    val neutralBtn = primaryButton.isNeutral() || primaryButton.alpha < 0.6f
    return if (light) copy(
        bg = lerp(Color(0xFFF6F6F8), accent, 0.05f),
        text = Color(0xFF16161B),
        muted = Color(0xFF6A6A74),
        surface = if (translucent) Color.Black.copy(alpha = 0.05f) else lerp(Color.White, accent, 0.04f),
        surfaceStrong = if (translucent) Color.White.copy(alpha = 0.92f) else Color.White,
        line = Color(0x1F000000),
        isLight = true,
        glowFactor = glowFactor * 0.5f,
        primaryButton = if (neutralBtn) Color(0xFF16161B) else primaryButton,
        onPrimaryButton = if (neutralBtn) Color.White else onPrimaryButton,
    ) else copy(
        bg = lerp(Color(0xFF0E0E11), accent, 0.05f),
        text = Color(0xFFF2F2F5),
        muted = Color(0xFF9A9AA3),
        surface = if (translucent) Color.White.copy(alpha = 0.08f) else lerp(Color(0xFF1A1A1F), accent, 0.04f),
        surfaceStrong = lerp(Color(0xFF222228), accent, 0.05f),
        line = Color(0x1FFFFFFF),
        isLight = false,
        glowFactor = maxOf(glowFactor, 0.4f),
        primaryButton = if (neutralBtn) Color(0xFFF2F2F5) else primaryButton,
        onPrimaryButton = if (neutralBtn) Color(0xFF0E0E11) else onPrimaryButton,
    )
}


/** Своя тема поверх токенов стиля-основы. Нулевые цвета берутся из основы. */
fun Tokens.withTheme(th: com.glow.player.data.CustomTheme): Tokens {
    fun c(v: Int, d: Color) = if (v == 0) d else Color(v)
    val nb = c(th.bg, bg)
    val acc = if (th.accent != 0) Color(th.accent) else primaryButton
    return copy(
        bg = nb,
        surface = c(th.surface, surface),
        surfaceStrong = if (th.surface != 0) Color(th.surface).copy(alpha = 0.96f) else surfaceStrong,
        text = c(th.text, text),
        muted = c(th.muted, muted),
        line = c(th.line, line),
        isLight = if (th.bg != 0) nb.luminance() > 0.5f else isLight,
        radius = if (th.radius >= 0) th.radius.dp else radius,
        coverRadius = if (th.coverRadius >= 0) th.coverRadius.dp else coverRadius,
        primaryButton = acc,
        onPrimaryButton = if (acc.luminance() > 0.55f) Color(0xFF0B0B0F) else Color.White,
        defaultAccent = if (th.accent != 0) Color(th.accent) else defaultAccent,
        glowFactor = th.glow?.let { glowFactor.coerceAtLeast(0.35f) * it } ?: glowFactor,
    )
}
