package com.glow.player.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.glow.player.R

/** Иконка приложения: в манифесте у каждой свой ярлык, включён ровно один. */
data class AppIcon(val key: String, val title: String, val background: Int, val foreground: Int)

object AppIcons {
    val all = listOf(
        AppIcon("aura", "Aura", R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground),
        AppIcon("sunset", "Sunset", R.drawable.ic_launcher_sunset_background, R.drawable.ic_launcher_sunset_foreground),
        AppIcon("gold", "Gold", R.drawable.ic_launcher_gold_background, R.drawable.ic_launcher_gold_foreground),
        AppIcon("light", "Clean", R.drawable.ic_launcher_light_background, R.drawable.ic_launcher_light_foreground),
        AppIcon("swiss", "Swiss", R.drawable.ic_launcher_swiss_background, R.drawable.ic_launcher_swiss_foreground),
        AppIcon("frost", "Frost", R.drawable.ic_launcher_frost_background, R.drawable.ic_launcher_frost_foreground),
        AppIcon("prism", "Prism", R.drawable.ic_launcher_prism_background, R.drawable.ic_launcher_prism_foreground),
        AppIcon("moss", "Moss", R.drawable.ic_launcher_moss_background, R.drawable.ic_launcher_moss_foreground),
        AppIcon("pulse", "Pulse", R.drawable.ic_launcher_pulse_background, R.drawable.ic_launcher_pulse_foreground),
        AppIcon("capsule", "Capsule", R.drawable.ic_launcher_capsule_background, R.drawable.ic_launcher_capsule_foreground),
        AppIcon("neon", "Neon", R.drawable.ic_launcher_neon_background, R.drawable.ic_launcher_neon_foreground),
        AppIcon("vinyl", "Vinyl", R.drawable.ic_launcher_vinyl_background, R.drawable.ic_launcher_vinyl_foreground),
    )

    private fun component(context: Context, key: String) =
        ComponentName(context.packageName, "com.glow.player.Icon" + key.replaceFirstChar { it.uppercase() })

    /** Какая иконка сейчас включена. */
    fun current(context: Context): String {
        val pm = context.packageManager
        return all.firstOrNull { icon ->
            when (pm.getComponentEnabledSetting(component(context, icon.key))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon.key == "aura"
                else -> false
            }
        }?.key ?: "aura"
    }

    /** Сначала включаем новую, потом выключаем остальные — чтобы ярлык не пропадал. */
    fun apply(context: Context, key: String) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(component(context, key), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it.key != key }.forEach {
            pm.setComponentEnabledSetting(component(context, it.key), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
