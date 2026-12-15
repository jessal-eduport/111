package com.eduport.storyloom.ai

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File

/**
 * Notices when the app died while the AI was running (native crashes in the AI engines can't be
 * caught), so the next start can switch to safer settings and show what happened.
 */
object CrashGuard {

    private fun marker(c: Context) = File(c.filesDir, "ai_running.txt")
    private fun lastCrash(c: Context) = File(c.filesDir, "last_crash.txt")

    /** Called right before the AI engine loads or writes. [what] = "builtin|gpu" etc. */
    fun mark(c: Context, what: String) = runCatching { marker(c).writeText(what) }

    fun clear(c: Context) { runCatching { marker(c).delete() } }

    /** Saves Java crashes (the AI engines' native crashes are read from Android's exit info). */
    fun installHandler(c: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                lastCrash(c).writeText("App error: ${e.javaClass.simpleName}: ${e.message}\n" +
                    e.stackTrace.take(12).joinToString("\n") { "  at $it" })
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** Text of the last saved crash report, for Settings › About. */
    fun lastReport(c: Context): String = runCatching { lastCrash(c).readText() }.getOrDefault("")

    /**
     * At start: returns what the AI was doing when the app died last time (null if it ended
     * normally), and saves a short crash report.
     */
    fun checkOnStart(c: Context): String? {
        val m = marker(c)
        if (!m.exists()) return null
        val what = runCatching { m.readText() }.getOrDefault("unknown")
        m.delete()
        // Only real crashes count; swiping the app away or Android closing it in the background doesn't.
        val code = lastExitCode(c)
        if (code != null && code !in setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE)) return null
        val reason = exitReason(c)
        if (reason.isNotBlank()) runCatching { lastCrash(c).writeText("While the AI was running ($what):\n$reason") }
        return what
    }

    private fun lastExitCode(c: Context): Int? = runCatching {
        c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(c.packageName, 0, 3)
            .firstOrNull { it.processName == c.packageName }?.reason
    }.getOrNull()

    /** Short description of why the app's last run ended, from Android (Android 11+). */
    private fun exitReason(c: Context): String = runCatching {
        val am = c.getSystemService(ActivityManager::class.java)
        val info = am.getHistoricalProcessExitReasons(c.packageName, 0, 3)
            .firstOrNull { it.processName == c.packageName } ?: return ""
        val kind = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash in the AI engine"
            ApplicationExitInfo.REASON_CRASH -> "App crash"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Closed by Android: phone ran out of memory"
            ApplicationExitInfo.REASON_ANR -> "App stopped responding"
            ApplicationExitInfo.REASON_SIGNALED -> "Closed by a system signal"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Closed by Android: used too much CPU/memory"
            else -> "Closed (reason ${info.reason})"
        }
        val sb = StringBuilder(kind)
        info.description?.takeIf { it.isNotBlank() }?.let { sb.append(": ").append(it) }
        sb.append("\nMemory in use: ${info.pss / 1024} MB")
        if (info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT >= 31) {
            // The tombstone is binary; pull out the readable clues (signal, abort message, library names).
            val bytes = info.traceInputStream?.use { it.readBytes() } ?: ByteArray(0)
            val text = String(bytes, Charsets.ISO_8859_1)
            val clues = Regex("(SIG[A-Z]{2,6}|Abort message[^\\u0000]{0,200}|[A-Za-z0-9_+-]+\\.so|GGML_ASSERT[^\\u0000]{0,160}|ggml_[a-z_]+|llama_[a-z_]+|litert[a-z_]*)")
                .findAll(text).map { it.value.trim() }.filter { it.length > 3 }.distinct().take(14).toList()
            if (clues.isNotEmpty()) sb.append("\nDetails: ").append(clues.joinToString(", "))
        }
        sb.toString()
    }.getOrDefault("")
}
