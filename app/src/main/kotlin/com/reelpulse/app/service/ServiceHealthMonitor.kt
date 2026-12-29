package com.reelpulse.app.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

data class BatteryHealthStatus(
    val isIgnoringBatteryOptimizations: Boolean,
    val isAggressiveOem: Boolean,
    val oemLabel: String,
) {
    val needsAttention: Boolean
        get() = !isIgnoringBatteryOptimizations
}

/**
 * Checks whether the OS allows ReelPulse to stay exempt from aggressive battery killing
 * (notably OnePlus OxygenOS, OPPO ColorOS, Realme UI, Xiaomi MIUI/HyperOS, etc.), which
 * commonly terminates AccessibilityServices on screen-off or background transitions.
 */
object ServiceHealthMonitor {

    private val AGGRESSIVE_OEM_TOKENS = listOf(
        "oneplus" to "OnePlus / OxygenOS",
        "oppo" to "OPPO / ColorOS",
        "realme" to "Realme UI",
        "coloros" to "ColorOS",
        "xiaomi" to "Xiaomi / HyperOS",
        "redmi" to "Xiaomi / HyperOS",
        "poco" to "Xiaomi / HyperOS",
        "vivo" to "Vivo / FuntouchOS",
        "iqoo" to "iQOO / FuntouchOS",
        "huawei" to "Huawei / EMUI",
        "honor" to "Honor / MagicOS",
        "samsung" to "Samsung / One UI",
    )

    fun evaluate(context: Context): BatteryHealthStatus {
        val pm = context.getSystemService(PowerManager::class.java)
        val ignoring = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        val (isAggressive, label) = detectOem(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
        )
        return BatteryHealthStatus(
            isIgnoringBatteryOptimizations = ignoring,
            isAggressiveOem = isAggressive,
            oemLabel = label,
        )
    }

    fun detectOem(
        manufacturer: String,
        brand: String,
        display: String,
    ): Pair<Boolean, String> {
        val combined = "$manufacturer $brand $display".lowercase()
        val match = AGGRESSIVE_OEM_TOKENS.firstOrNull { (token, _) -> combined.contains(token) }
        return if (match != null) {
            true to match.second
        } else {
            val clean = manufacturer.ifBlank { brand.ifBlank { "Android" } }
            false to clean
        }
    }

    fun openBatteryOptimizationSettings(context: Context): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun openAppBatteryDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun launchBatterySettingsSafely(context: Context) {
        runCatching {
            context.startActivity(openBatteryOptimizationSettings(context))
        }.onFailure {
            runCatching {
                context.startActivity(openAppBatteryDetails(context))
            }
        }
    }
}
