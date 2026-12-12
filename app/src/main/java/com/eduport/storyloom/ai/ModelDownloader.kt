package com.eduport.storyloom.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.eduport.storyloom.data.Prefs
import java.io.File

/**
 * Downloads the story model with Android's DownloadManager: it survives the app being closed,
 * resumes after network drops and shows a notification.
 */
class ModelDownloader(private val context: Context, private val prefs: Prefs) {

    sealed class State {
        data object Missing : State()
        data class Downloading(val progress: Float, val downloadedMb: Long, val totalMb: Long) : State()
        data object Ready : State()
        data class Failed(val reason: String) : State()
    }

    private val dm = context.getSystemService(DownloadManager::class.java)
    private val modelDir: File get() = File(context.getExternalFilesDir(null), "models").apply { mkdirs() }
    val modelFile: File get() = File(modelDir, "story-model.litertlm")
    private val partFile: File get() = File(modelDir, "story-model.part")

    fun start() {
        cancel()
        partFile.delete()
        val req = DownloadManager.Request(Uri.parse(prefs.modelUrl))
            .setTitle("StoryLoom story model")
            .setDescription("Downloading the offline AI (about 2.6 GB)")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(partFile))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        prefs.downloadId = dm.enqueue(req)
    }

    fun cancel() {
        val id = prefs.downloadId
        if (id >= 0) runCatching { dm.remove(id) }
        prefs.downloadId = -1
    }

    /** Call regularly (e.g. once a second) to get the current state. */
    fun poll(): State {
        if (modelFile.exists() && modelFile.length() > 100_000_000L) return State.Ready
        val id = prefs.downloadId
        if (id < 0) return State.Missing
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return State.Missing
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    if (partFile.exists()) partFile.renameTo(modelFile)
                    prefs.downloadId = -1
                    if (modelFile.exists()) State.Ready else State.Failed("Downloaded file not found")
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    prefs.downloadId = -1
                    State.Failed("Download failed (code $reason). Check internet and storage space, then retry.")
                }
                else -> State.Downloading(
                    progress = if (total > 0) done.toFloat() / total else 0f,
                    downloadedMb = done / 1_048_576,
                    totalMb = if (total > 0) total / 1_048_576 else 0,
                )
            }
        }
        return State.Missing
    }

    /** Import a model file the user already has (e.g. copied over USB). */
    fun importFrom(uri: Uri, onProgress: (Float) -> Unit) {
        val total = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        context.contentResolver.openInputStream(uri)!!.use { input ->
            partFile.outputStream().use { out ->
                val buf = ByteArray(1 shl 20)
                var copied = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    copied += n
                    if (total > 0) onProgress(copied.toFloat() / total)
                }
            }
        }
        modelFile.delete()
        partFile.renameTo(modelFile)
    }

    fun deleteModel() {
        cancel()
        modelFile.delete()
        partFile.delete()
    }
}
