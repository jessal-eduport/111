package com.eduport.storyloom.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

/** What this phone can handle, and the settings that suit it best. */
data class PhoneReport(
    val ramGb: Double,
    val cores: Int,
    val fastCores: Int,
    val freeGb: Double,
    val chip: String,
    val bestModelId: String,
    val bestModelName: String,
    val context: Int,
    val threads: Int,
    val notes: List<String>,
) {
    /** True when a model of [sizeMb] fits comfortably in memory on this phone. */
    fun fits(sizeMb: Int): Boolean = sizeMb <= 0 || sizeMb / 1024.0 <= ramGb * 0.42
}

object PhoneCheck {

    fun run(context: Context): PhoneReport {
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        // Phones report a little less than the box says (12 GB shows as ~11.2), so round up.
        val ramGb = Math.ceil(mi.totalMem / 1_073_741_824.0 - 0.15)
        val cores = Runtime.getRuntime().availableProcessors()
        val maxFreqs = (0 until cores).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }
        val top = maxFreqs.maxOrNull() ?: 0L
        // "Fast" cores: within 80% of the fastest core's speed (the big / prime cores).
        val fast = if (maxFreqs.isEmpty()) cores / 2 else maxFreqs.count { it >= top * 0.8 }.coerceAtLeast(1)
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val freeGb = StatFs(dir.path).availableBytes / 1_073_741_824.0
        val chip = if (Build.VERSION.SDK_INT >= 31) listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
            .filter { it.isNotBlank() && it != Build.UNKNOWN }.joinToString(" ") else Build.HARDWARE

        val (modelId, modelName, ctx) = when {
            ramGb >= 11 -> Triple("gemma3-4b-qat", "Gemma 3 4B", 4096)
            ramGb >= 7 -> Triple("gemma3-4b-qat", "Gemma 3 4B", 4096)
            ramGb >= 5 -> Triple("gemma3-1b-qat", "Gemma 3 1B", 4096)
            else -> Triple("gemma3-1b-qat", "Gemma 3 1B", 2048)
        }
        // Use the fast cores, but never more than 6, and at least 2.
        val threads = (if (fast in 2..6) fast else if (fast > 6) 6 else 4).coerceIn(2, 6)

        val notes = buildList {
            add(when {
                ramGb >= 11 -> "Plenty of memory: 4B models run well. Memory 4096 is fastest; 8192 is possible for very long stories."
                ramGb >= 7 -> "Good memory: 4B models run well at memory 4096."
                else -> "Limited memory: use the small 1B model for smooth speed."
            })
            add("$fast fast processor cores: using $threads threads is usually fastest.")
            if (freeGb < 6) add("Only %.1f GB free storage. Free up space before downloading big models (2–4 GB each).".format(freeGb))
            else add("%.0f GB free storage: enough for several models.".format(freeGb))
            if (ramGb >= 11) add("Picture AI (3.7 GB) fits too. Pictures take about 1–3 minutes each.")
            else if (ramGb < 8) add("Picture AI may be slow or run out of memory on this phone.")
        }
        return PhoneReport(ramGb, cores, fast, freeGb, chip, modelId, modelName, ctx, threads, notes)
    }
}
