package com.eduport.storyloom.ai

import android.content.Context
import android.os.StatFs
import com.eduport.storyloom.data.ModelInfo
import com.eduport.storyloom.data.Prefs
import java.io.File

/**
 * Downloads GGUF models (one file each) with StoryLoom's own [FileDownloader]: keeps going in the
 * background, resumes after network drops and shows speed and time left. Several models can be stored.
 */
class GgufDownloader(private val context: Context, private val prefs: Prefs) {

    private val dir: File get() = File(context.getExternalFilesDir(null), "models/gguf").apply { mkdirs() }

    fun file(m: ModelInfo) = File(dir, "${m.id}.gguf")
    private fun part(m: ModelInfo) = FileDownloader.partFile(file(m))
    private fun id(m: ModelInfo) = "gguf-${m.id}"

    fun isReady(m: ModelInfo) = file(m).let { it.exists() && it.length() > 50_000_000L } && !FileDownloader.isRunning(id(m))

    /** Returns an error message, or null when the download started. */
    fun start(m: ModelInfo): String? {
        val freeMb = StatFs(dir.path).availableBytes / 1_048_576
        val needMb = m.sizeMb + 500
        if (m.sizeMb > 0 && freeMb < needMb) {
            return "Not enough storage: ${m.name} needs about ${"%.1f".format(needMb / 1024.0)} GB free, you have ${"%.1f".format(freeMb / 1024.0)} GB."
        }
        FileDownloader.start(context, id(m), m.name, m.url, file(m))
        prefs.setDownloadIdFor(m.id, 1)
        return null
    }

    fun cancel(m: ModelInfo) {
        FileDownloader.cancel(id(m))
        FileDownloader.clearStatus(id(m))
        prefs.setDownloadIdFor(m.id, -1)
    }

    fun poll(m: ModelInfo): ModelDownloader.State {
        if (isReady(m)) return ModelDownloader.State.Ready
        var st = FileDownloader.status(id(m))
        // App was closed mid-download (and the user didn't cancel): carry on from where it stopped.
        if (st == null && prefs.downloadIdFor(m.id) > 0 && part(m).exists()) { start(m); st = FileDownloader.status(id(m)) }
        if (st == FileDownloader.Status.Finished) {
            FileDownloader.clearStatus(id(m))
            prefs.setDownloadIdFor(m.id, -1)
            return if (file(m).length() < 50_000_000L) {
                file(m).delete()
                ModelDownloader.State.Failed("That link did not give a model file. Check the link.")
            } else ModelDownloader.State.Ready
        }
        if (st is FileDownloader.Status.Failed) prefs.setDownloadIdFor(m.id, -1)
        return ModelDownloader.toState(st, m.sizeMb * 1_048_576L)
    }

    fun delete(m: ModelInfo) {
        cancel(m)
        file(m).delete()
        part(m).delete()
    }
}
