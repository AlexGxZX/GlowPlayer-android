package com.glow.player.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.glow.player.data.Haptics

/**
 * Glow X: вся вибрация приложения. Просим одно и то же, а телефон отвечает как умеет ([Power]).
 * Сила — по настройке «Вибрация на кнопках»; «Выкл» выключает всё. Системный запрет вибрации касаний тоже действует.
 */
object Buzz {
    enum class Power(val title: String, val about: String) {
        RICH("Точная", "Мотор умеет отдельные щелчки разной силы"),
        FORCE("С силой", "Сила меняется, но щелчки мягче"),
        PLAIN("Простая", "Только включить и выключить"),
        NONE("Нет", "Вибромотора нет"),
    }

    enum class Touch {
        /** Деление шкалы, доля такта. */
        TICK,
        /** Кнопка. */
        CLICK,
        /** Встало на место: петля, прыжок к припеву. */
        SNAP,
        /** Удержание, лайк. */
        THUD,
    }

    @Volatile var level = Haptics.LIGHT
    var power = Power.NONE
        private set
    private var motor: Vibrator? = null
    private var last = 0L

    fun init(context: Context) {
        if (motor != null) return
        val app = context.applicationContext
        val v = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)
        motor = v ?: return
        power = when {
            !v.hasVibrator() -> Power.NONE
            Build.VERSION.SDK_INT >= 30 && v.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK,
            ) -> Power.RICH
            v.hasAmplitudeControl() -> Power.FORCE
            else -> Power.PLAIN
        }
    }

    /** [k] — сила 0…1 внутри выбранного вида. */
    fun play(what: Touch, k: Float = 1f) {
        val v = motor ?: return
        if (level == Haptics.OFF || power == Power.NONE) return
        val now = SystemClock.uptimeMillis()
        // Частые деления сливаются в гул: пропускаем, пока мотор не остановился. Важное играет всегда.
        val gap = if (power == Power.RICH) 22L else 45L
        if (what == Touch.TICK && now - last < gap) return
        last = now
        val force = (k * if (level == Haptics.STRONG) 1f else 0.6f).coerceIn(0.05f, 1f)
        runCatching { send(v, effect(what, force)) }
    }

    private fun effect(what: Touch, k: Float): VibrationEffect {
        if (power == Power.RICH && Build.VERSION.SDK_INT >= 30) {
            val c = VibrationEffect.startComposition()
            when (what) {
                Touch.TICK -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, k)
                Touch.CLICK -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, k * 0.7f)
                Touch.SNAP -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, k * 0.6f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, k, 40)
                Touch.THUD -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, k)
            }
            return c.compose()
        }
        // Готовые отклики производитель подбирал под свой мотор.
        if (Build.VERSION.SDK_INT >= 29 && (power == Power.PLAIN || what == Touch.CLICK)) {
            return VibrationEffect.createPredefined(
                when (what) {
                    Touch.TICK -> VibrationEffect.EFFECT_TICK
                    Touch.CLICK -> if (level == Haptics.STRONG) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK
                    Touch.SNAP -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    Touch.THUD -> VibrationEffect.EFFECT_HEAVY_CLICK
                },
            )
        }
        val ms = when (what) { Touch.TICK -> 8L; Touch.CLICK -> 12L; Touch.SNAP -> 18L; Touch.THUD -> 28L }
        val amp = if (power == Power.FORCE) (k * 255).toInt().coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
        return VibrationEffect.createOneShot(ms, amp)
    }

    private fun send(v: Vibrator, e: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else @Suppress("DEPRECATION") v.vibrate(
            e, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build(),
        )
    }
}
