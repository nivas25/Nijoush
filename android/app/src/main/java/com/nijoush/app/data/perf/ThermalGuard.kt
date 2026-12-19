package com.nijoush.app.data.perf

import android.content.Context
import android.os.Build
import android.os.PowerManager

data class ThermalSnapshot(
    val status: Int,
    val label: String,
    val shouldDeferHeavyWork: Boolean,
)

/**
 * Reads the OS thermal status. Severe and above pauses a new LiteRT-LM load.
 */
class ThermalGuard(private val context: Context) {
    fun snapshot(): ThermalSnapshot {
        val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            runCatching { power.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        return ThermalSnapshot(
            status = status,
            label = label(status),
            shouldDeferHeavyWork = status >= PowerManager.THERMAL_STATUS_SEVERE,
        )
    }

    companion object {
        fun label(status: Int): String = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "None"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Unknown"
        }
    }
}
