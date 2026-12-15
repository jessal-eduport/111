package com.eduport.storyloom.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.eduport.storyloom.data.ModelInfo
import com.eduport.storyloom.data.Prefs
import java.io.File

/**
 * Downloads GGUF models (one file each) with Android's DownloadManager, which keeps going when
 * the app is closed and resumes after network drops. Several models can be stored at once.
 */
class GgufDownloader(private val context: Context, private val prefs: Prefs) {

    private val dm = context.getSystemService(DownloadManager::class.java)
    private val dir: File get() = File(context.getExternalFilesDir(null), "models/gguf").apply { mkdirs() }

    fun file(m: ModelInfo) = File(dir, "${m.id}.gguf")
    private fun part(m: ModelInfo) = File(dir, "${m.id}.part")

    fun isReady(m: ModelInfo) = file(m).let { it.exists() && it.length() > 50_000_000L }

    /** Returns an error message, or null when the download started. */
    fun start(m: ModelInfo): String? {
        cancel(m)
        part(m).delete()
        val freeMb = StatFs(dir.path).availableBytes / 1_048_576
        val needMb = m.sizeMb + 500
        if (m.sizeMb > 0 && freeMb < needMb) {
            return "Not enough storage: ${m.name} needs about ${"%.1f".format(needMb / 1024.0)} GB free, you have ${"%.1f".format(freeMb / 1024.0)} GB."
        }
        val req = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("StoryLoom: ${m.name}")
            .setDescription("Downloading AI model")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(part(m)))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        prefs.setDownloadIdFor(m.id, dm.enqueue(req))
        return null
    }

    fun cancel(m: ModelInfo) {
        val id = prefs.downloadIdFor(m.id)
        if (id >= 0) runCatching { dm.remove(id) }
        prefs.setDownloadIdFor(m.id, -1)
    }

    fun poll(m: ModelInfo): ModelDownloader.State {
        if (isReady(m)) return ModelDownloader.State.Ready
        val id = prefs.downloadIdFor(m.id)
        if (id < 0) return ModelDownloader.State.Missing
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return ModelDownloader.State.Missing
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.setDownloadIdFor(m.id, -1)
                    val p = part(m)
                    // A finished download that is tiny is an error page (wrong link), not a model.
                    if (p.exists() && p.length() < 50_000_000L) {
                        p.delete()
                        ModelDownloader.State.Failed("That link did not give a model file. Check the link.")
                    } else {
                        if (p.exists()) p.renameTo(file(m))
                        if (isReady(m)) ModelDownloader.State.Ready else ModelDownloader.State.Failed("Downloaded file not found")
                    }
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    prefs.setDownloadIdFor(m.id, -1)
                    ModelDownloader.State.Failed("Download failed (code $reason). Check internet and storage, then retry.")
                }
                else -> ModelDownloader.State.Downloading(
                    progress = if (total > 0) done.toFloat() / total else 0f,
                    downloadedMb = done / 1_048_576,
                    totalMb = if (total > 0) total / 1_048_576 else m.sizeMb.toLong(),
                )
            }
        }
        return ModelDownloader.State.Missing
    }

    fun delete(m: ModelInfo) {
        cancel(m)
        file(m).delete()
        part(m).delete()
    }
}
