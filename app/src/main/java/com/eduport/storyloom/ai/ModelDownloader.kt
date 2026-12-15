package com.eduport.storyloom.ai

import android.content.Context
import android.net.Uri
import com.eduport.storyloom.data.Prefs
import java.io.File

/**
 * Downloads the built-in story model with StoryLoom's own [FileDownloader]: keeps going in the
 * background, resumes after network drops, and shows speed and time left.
 */
class ModelDownloader(private val context: Context, private val prefs: Prefs) {

    sealed class State {
        data object Missing : State()
        data class Downloading(
            val progress: Float, val downloadedMb: Long, val totalMb: Long,
            /** "1.20 GB of 2.60 GB • 5.2 MB/s • 4 min 10 s left", or a "trying again" message. */
            val detail: String = "",
        ) : State()
        data object Ready : State()
        data class Failed(val reason: String) : State()
    }

    private val modelDir: File get() = File(context.getExternalFilesDir(null), "models").apply { mkdirs() }
    val modelFile: File get() = File(modelDir, "story-model.litertlm")
    private val partFile: File get() = FileDownloader.partFile(modelFile)
    private val importFile: File get() = File(modelDir, "story-model.import")

    fun start() {
        FileDownloader.start(context, ID, "Story AI", prefs.modelUrl, modelFile)
    }

    fun cancel() {
        FileDownloader.cancel(ID)
        FileDownloader.clearStatus(ID)
    }

    /** Call regularly (e.g. once a second) to get the current state. */
    fun poll(): State {
        if (modelFile.exists() && modelFile.length() > 100_000_000L && !FileDownloader.isRunning(ID)) return State.Ready
        val st = FileDownloader.status(ID)
        // App was closed mid-download: carry on from where it stopped.
        if (st == null && partFile.exists() && partFile.length() > 0) { start(); return toState(FileDownloader.status(ID), 0) }
        return toState(st, 2600L * 1_048_576)
    }

    fun deleteModel() {
        cancel()
        modelFile.delete()
        partFile.delete()
    }

    companion object {
        private const val ID = "builtin"

        /** Turns a downloader status into the UI state. [expected] is the approximate size, used before the server says. */
        fun toState(st: FileDownloader.Status?, expected: Long): State = when (st) {
            null -> State.Missing
            is FileDownloader.Status.Failed -> State.Failed(st.reason)
            FileDownloader.Status.Finished -> State.Ready
            is FileDownloader.Status.Running -> {
                val total = if (st.total > 0) st.total else expected
                State.Downloading(
                    progress = if (total > 0) (st.done.toFloat() / total).coerceIn(0f, 1f) else 0f,
                    downloadedMb = st.done / 1_048_576,
                    totalMb = total / 1_048_576,
                    detail = st.waiting ?: (FileDownloader.mb(st.done) + (if (total > 0) " of ${FileDownloader.mb(total)}" else "") +
                        " • ${FileDownloader.speed(st.bytesPerSec)} • ${FileDownloader.timeLeft(st.done, total, st.bytesPerSec)}"),
                )
            }
        }
    }

    /** Import a model file the user already has (e.g. copied over USB). */
    fun importFrom(uri: Uri, onProgress: (Float) -> Unit) {
        val total = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        context.contentResolver.openInputStream(uri)!!.use { input ->
            importFile.outputStream().use { out ->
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
        importFile.renameTo(modelFile)
    }

}
