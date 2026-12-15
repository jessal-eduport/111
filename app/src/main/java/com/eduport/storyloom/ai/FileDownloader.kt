package com.eduport.storyloom.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * StoryLoom's own downloader (no Android DownloadManager, which some phones such as Xiaomi/Poco
 * block with "Waiting for network"). Keeps going in the background through [DownloadService],
 * resumes from where it stopped (HTTP Range), retries by itself when the network drops, and
 * reports speed and time left.
 */
object FileDownloader {

    sealed class Status {
        data class Running(
            val done: Long, val total: Long, val bytesPerSec: Long,
            /** Retrying after a network problem. */
            val waiting: String? = null,
        ) : Status()
        data class Failed(val reason: String) : Status()
        data object Finished : Status()
    }

    private class Task(val id: String, val title: String, val url: String, val dest: File, val job: Job) {
        @Volatile var status: Status = Status.Running(0, -1, 0)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = ConcurrentHashMap<String, Task>()
    private val finishedOrFailed = ConcurrentHashMap<String, Status>()

    fun partFile(dest: File) = File(dest.parentFile, dest.name + ".part")

    /** Starts (or resumes) downloading [url] into [dest]. Safe to call again while running. */
    fun start(context: Context, id: String, title: String, url: String, dest: File) {
        if (tasks[id]?.job?.isActive == true) return
        finishedOrFailed.remove(id)
        dest.parentFile?.mkdirs()
        lateinit var task: Task
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { run(task) }
        task = Task(id, title, url, dest, job)
        tasks[id] = task
        job.start()
        DownloadService.ensureRunning(context.applicationContext)
    }

    fun cancel(id: String, deletePart: Boolean = true) {
        val t = tasks.remove(id) ?: return
        t.job.cancel()
        if (deletePart) partFile(t.dest).delete()
    }

    /** Current status of [id], or null when nothing is running and nothing happened since. */
    fun status(id: String): Status? = tasks[id]?.status ?: finishedOrFailed[id]

    fun clearStatus(id: String) { finishedOrFailed.remove(id) }

    fun isRunning(id: String) = tasks[id]?.job?.isActive == true

    internal fun activeSummary(): Pair<String, Status.Running?>? {
        val t = tasks.values.firstOrNull { it.job.isActive } ?: return null
        return t.title to (t.status as? Status.Running)
    }

    internal fun anyActive() = tasks.values.any { it.job.isActive }

    private suspend fun run(t: Task) = NetUse.during("Downloading ${t.title}") { runInner(t) }

    private suspend fun runInner(t: Task) {
        val part = partFile(t.dest)
        var attempt = 0
        var lastError = ""
        while (coroutineContext.isActive) {
            try {
                downloadOnce(t, part)
                t.dest.delete()
                if (!part.renameTo(t.dest)) throw IOException("Couldn't save the file")
                t.status = Status.Finished
                break
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.net.MalformedURLException) {
                t.status = Status.Failed("This model has no download link. Import the file again.")
                break
            } catch (e: FatalDownloadError) {
                t.status = Status.Failed(e.message ?: "Download failed")
                break
            } catch (e: Exception) {
                attempt++
                lastError = e.message ?: e.javaClass.simpleName
                if (attempt > 40) { t.status = Status.Failed("Download keeps failing: $lastError"); break }
                val wait = minOf(60, 3 * attempt)
                val cur = t.status as? Status.Running
                for (s in wait downTo 1) {
                    t.status = Status.Running(cur?.done ?: part.length(), cur?.total ?: -1, 0,
                        "No internet or connection lost. Trying again in $s s…")
                    delay(1000)
                }
            }
        }
        tasks.remove(t.id)
        finishedOrFailed[t.id] = t.status
    }

    private class FatalDownloadError(msg: String) : Exception(msg)

    private suspend fun downloadOnce(t: Task, part: File) {
        var have = if (part.exists()) part.length() else 0L
        val conn = (URL(t.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "StoryLoom/2 (Android)")
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            when {
                code == 416 -> { // already complete
                    return
                }
                code == 404 || code == 401 || code == 403 ->
                    throw FatalDownloadError("The link doesn't work (error $code). Check the model link.")
                code !in 200..299 -> throw IOException("Server error $code")
            }
            if (code == 200 && have > 0) { have = 0; part.delete() } // server ignored Range: start again
            val len = conn.getHeaderFieldLong("Content-Length", -1L)
            val total = if (len > 0) have + len else -1L
            if (code == 200 && len in 1..2_000_000 && t.url.contains("huggingface")) {
                // Tiny answer instead of a model file: an error page.
                throw FatalDownloadError("That link did not give a model file.")
            }
            RandomAccessFile(part, "rw").use { out ->
                out.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = have
                    var windowStart = System.nanoTime(); var windowBytes = 0L; var speed = 0L
                    t.status = Status.Running(done, total, 0)
                    while (coroutineContext.isActive) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n; windowBytes += n
                        val el = System.nanoTime() - windowStart
                        if (el >= 1_000_000_000L) {
                            val now = windowBytes * 1_000_000_000L / el
                            speed = if (speed == 0L) now else (speed * 2 + now) / 3 // smooth it
                            windowStart = System.nanoTime(); windowBytes = 0
                        }
                        t.status = Status.Running(done, total, speed)
                    }
                    if (total > 0 && done < total) throw IOException("Connection closed early")
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Text helpers for the UI ----------

    fun mb(bytes: Long) = if (bytes >= 1_073_741_824L) "%.2f GB".format(bytes / 1_073_741_824.0) else "${bytes / 1_048_576} MB"

    fun speed(bps: Long) = when {
        bps <= 0 -> "…"
        bps >= 1_048_576 -> "%.1f MB/s".format(bps / 1_048_576.0)
        else -> "${bps / 1024} KB/s"
    }

    fun timeLeft(done: Long, total: Long, bps: Long): String {
        if (total <= 0 || bps <= 0) return "working out time left…"
        val s = (total - done) / bps
        return when {
            s >= 3600 -> "${s / 3600} h ${(s % 3600) / 60} min left"
            s >= 60 -> "${s / 60} min ${s % 60} s left"
            else -> "$s s left"
        }
    }
}

/** Keeps the app alive (with a progress notification) while downloads run in the background. */
class DownloadService : Service() {

    private var loop: Job? = null
    @Volatile private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val n = notification("Starting download…", 0, true)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
        } catch (e: Exception) {
            // e.g. Android 15's daily limit for background downloads: downloads still run while the app is open.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = CoroutineScope(Dispatchers.Default).launch {
            val nm = getSystemService(NotificationManager::class.java)
            while (isActive) {
                val a = FileDownloader.activeSummary()
                if (a == null && !FileDownloader.anyActive()) { stopSelf(lastStartId); break }
                if (a != null) {
                    val r = a.second
                    val text = when {
                        r == null -> "Starting…"
                        r.waiting != null -> r.waiting
                        else -> "${FileDownloader.mb(r.done)}" + (if (r.total > 0) " of ${FileDownloader.mb(r.total)}" else "") +
                            " • ${FileDownloader.speed(r.bytesPerSec)} • ${FileDownloader.timeLeft(r.done, r.total, r.bytesPerSec)}"
                    }
                    val pct = if (r != null && r.total > 0) (r.done * 100 / r.total).toInt() else 0
                    nm.notify(ID, notification("${a.first}: $text", pct, r == null || r.total <= 0))
                }
                delay(1000)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15 limit for background data sync: stop politely; the download resumes next time.
        stopSelf()
    }

    override fun onDestroy() {
        loop?.cancel()
        super.onDestroy()
    }

    private fun notification(text: String, pct: Int, indeterminate: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE)
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("StoryLoom download")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setProgress(100, pct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 4242

        fun ensureRunning(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            }
        }
    }
}
