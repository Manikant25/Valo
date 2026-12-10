package com.manikant.valo.spikes.llmbench

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val soc: String,
    val android: String,
    val sdk: Int,
    val totalRamMb: Long,
) {
    companion object {
        fun read(context: Context): DeviceInfo {
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            return DeviceInfo(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE,
                android = Build.VERSION.RELEASE,
                sdk = Build.VERSION.SDK_INT,
                totalRamMb = memory.totalMem / BYTES_PER_MB,
            )
        }
    }
}

/** One labelled `Debug.MemoryInfo` reading, in MB. Graphics is where GPU buffers show up. */
@Serializable
data class MemorySnapshot(
    val label: String,
    val totalPssMb: Double,
    val nativeHeapMb: Double,
    val graphicsMb: Double,
    val javaHeapMb: Double,
    val codeMb: Double,
    val rssMb: Double,
)

@Serializable
data class MemoryReport(
    /** Highest resident set size seen while polling every [MemoryProbe.POLL_MS] ms. */
    val peakRssMb: Double,
    /** Highest proportional set size seen (polled less often: reading it walks every mapping). */
    val peakPssMb: Double,
    val peakPssAnonMb: Double,
    val peakPssFileMb: Double,
    /** The kernel's own high-water mark of RSS for this process (VmHWM), which polling can't miss. */
    val vmHwmMb: Double,
    val snapshots: List<MemorySnapshot>,
)

/**
 * Samples this process's memory in the background. Model weights are memory-mapped, so they count
 * in RSS/PSS as file-backed pages; `pssFile` vs `pssAnon` shows how much is weights vs buffers.
 */
class MemoryProbe(private val scope: CoroutineScope) {
    private var job: Job? = null
    private var peakRss = 0.0
    private var peakPss = 0.0
    private var peakPssAnon = 0.0
    private var peakPssFile = 0.0
    private val snapshots = mutableListOf<MemorySnapshot>()

    fun start() {
        job = scope.launch(Dispatchers.Default) {
            var tick = 0
            while (isActive) {
                procStatusKb("VmRSS")?.let { recordRss(it / KB_PER_MB) }
                if (tick % PSS_EVERY_N_POLLS == 0) readRollup()
                tick++
                delay(POLL_MS)
            }
        }
    }

    @Synchronized
    private fun recordRss(mb: Double) {
        peakRss = maxOf(peakRss, mb)
    }

    @Synchronized
    fun snapshot(label: String) {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        fun stat(name: String) = (info.getMemoryStat(name)?.toDoubleOrNull() ?: 0.0) / KB_PER_MB
        snapshots += MemorySnapshot(
            label = label,
            totalPssMb = info.totalPss / KB_PER_MB,
            nativeHeapMb = stat("summary.native-heap"),
            graphicsMb = stat("summary.graphics"),
            javaHeapMb = stat("summary.java-heap"),
            codeMb = stat("summary.code"),
            rssMb = (procStatusKb("VmRSS") ?: 0.0) / KB_PER_MB,
        )
        peakPss = maxOf(peakPss, info.totalPss / KB_PER_MB)
    }

    @Synchronized
    fun stop(): MemoryReport {
        job?.cancel()
        readRollup()
        return MemoryReport(
            peakRssMb = peakRss,
            peakPssMb = peakPss,
            peakPssAnonMb = peakPssAnon,
            peakPssFileMb = peakPssFile,
            vmHwmMb = (procStatusKb("VmHWM") ?: 0.0) / KB_PER_MB,
            snapshots = snapshots.toList(),
        )
    }

    @Synchronized
    private fun readRollup() {
        val values = readKbFields(File("/proc/self/smaps_rollup"))
        values["Pss"]?.let { peakPss = maxOf(peakPss, it / KB_PER_MB) }
        values["Pss_Anon"]?.let { peakPssAnon = maxOf(peakPssAnon, it / KB_PER_MB) }
        values["Pss_File"]?.let { peakPssFile = maxOf(peakPssFile, it / KB_PER_MB) }
    }

    private fun procStatusKb(field: String): Double? = readKbFields(File("/proc/self/status"))[field]

    private fun readKbFields(file: File): Map<String, Double> = runCatching {
        file.readLines().mapNotNull { line ->
            val parts = line.split(':', limit = 2)
            val kb = parts.getOrNull(1)?.trim()?.removeSuffix("kB")?.trim()?.toDoubleOrNull()
            if (kb == null) null else parts[0].trim() to kb
        }.toMap()
    }.getOrDefault(emptyMap())

    companion object {
        const val POLL_MS = 250L
        private const val PSS_EVERY_N_POLLS = 4
        private const val KB_PER_MB = 1024.0
    }
}

/** Battery and CPU counters at one moment. */
@Serializable
data class BatterySample(
    val levelPct: Int,
    /** Remaining charge in µAh, from the fuel gauge. */
    val chargeCounterUah: Long,
    val currentNowUa: Long,
    val temperatureC: Double,
    val voltageMv: Int,
    /** 0 when the system thinks the phone is unplugged (also after `dumpsys battery unplug`). */
    val plugged: Int,
    val processCpuMs: Long,
    val elapsedMs: Long,
) {
    companion object {
        fun read(context: Context): BatterySample {
            val manager = context.getSystemService(BatteryManager::class.java)
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            return BatterySample(
                levelPct = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                chargeCounterUah = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER),
                currentNowUa = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
                temperatureC = (sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / TENTHS,
                voltageMv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0,
                plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0,
                processCpuMs = Process.getElapsedCpuTime(),
                elapsedMs = android.os.SystemClock.elapsedRealtime(),
            )
        }

        private const val TENTHS = 10.0
    }
}

private const val BYTES_PER_MB = 1024L * 1024L
