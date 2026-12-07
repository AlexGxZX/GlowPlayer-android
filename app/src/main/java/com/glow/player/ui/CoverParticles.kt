package com.glow.player.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/**
 * Партиклы вокруг обложки для экранов, где своего слоя не было (минимал, MD3, ночные).
 * Выводятся только если в настройках включены частицы; реагируют на бит, как в AuraPlayer.
 */
@Composable
internal fun BoxScope.CoverParticles(playing: Boolean, color: Color) {
    val ui = LocalUi.current
    val engine = rememberBeatEngine(true, playing, if (ui.particles) ui.particleIntensity else 0f, ui.particleSyncMs)
    if (!ui.particles) return
    engine.originFraction = Offset(0.5f, 0.5f)
    engine.spawnRadiusFraction = 0.4f
    ParticleLayer(engine, color, ui.style, Modifier.matchParentSize())
}
