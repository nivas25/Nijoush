package com.nijoush.app.data.perf

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Debug
import android.os.Process
import com.nijoush.app.data.ai.agent.LiteRtLmEngineManager
import com.nijoush.app.data.local.reference.DrugReferenceDatabase
import com.nijoush.app.data.model.OfflineModelManager
import java.util.Locale

data class EdgePerformanceSnapshot(
    val rxSinceLaunch: String,
    val txSinceLaunch: String,
    val thermalLabel: String,
    val batteryTempC: String,
    val pss: String,
    val dbLatency: String,
    val llmLatency: String,
)

/**
 * Samples process counters while the Edge Performance sheet is open.
 * It keeps no listeners, so closing the sheet drops the only polling job.
 */
class EdgePerformanceMonitor(
    context: Context,
    private val drugReferenceDatabase: DrugReferenceDatabase,
    private val engineManager: LiteRtLmEngineManager,
) {
    private val appContext = context.applicationContext
    private val uid = Process.myUid()

    @Volatile
    private var baselineRx: Long = TrafficStats.getUidRxBytes(uid)

    @Volatile
    private var baselineTx: Long = TrafficStats.getUidTxBytes(uid)

    fun markBaseline() {
        baselineRx = TrafficStats.getUidRxBytes(uid)
        baselineTx = TrafficStats.getUidTxBytes(uid)
    }

    fun sample(): EdgePerformanceSnapshot {
        val thermal = ThermalGuard(appContext).snapshot()
        val pssKb = runCatching { Debug.getPss() }.getOrDefault(-1)
        val dbMs = drugReferenceDatabase.lastOpenLatencyMs
        val llmMs = engineManager.lastInferenceLatencyMs
        return EdgePerformanceSnapshot(
            rxSinceLaunch = OfflineModelManager.formatBytes(byteDelta(TrafficStats.getUidRxBytes(uid), baselineRx)),
            txSinceLaunch = OfflineModelManager.formatBytes(byteDelta(TrafficStats.getUidTxBytes(uid), baselineTx)),
            thermalLabel = thermal.label,
            batteryTempC = readBatteryC()?.let { String.format(Locale.US, "%.1f °C", it) } ?: "n/a",
            pss = if (pssKb < 0) "n/a" else String.format(Locale.US, "%.1f MB", pssKb / 1024.0),
            dbLatency = if (dbMs < 0L) "not yet" else "$dbMs ms",
            llmLatency = if (llmMs < 0L) "not yet" else "$llmMs ms",
        )
    }

    private fun byteDelta(now: Long, baseline: Long): Long {
        if (now < 0L || baseline < 0L) return -1L
        return (now - baseline).coerceAtLeast(0L)
    }

    private fun readBatteryC(): Float? {
        val sticky = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val tenths = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        if (tenths == Int.MIN_VALUE) return null
        return tenths / 10f
    }
}
