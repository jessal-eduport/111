package com.eduport.storyloom.ai

import android.content.Context
import android.graphics.Bitmap
import io.aatricks.llmedge.DiffusionWorkerMode
import io.aatricks.llmedge.ImageRuntimeConfig
import io.aatricks.llmedge.LLMEdge
import io.aatricks.llmedge.LLMEdgeConfig
import io.aatricks.llmedge.image.Flux2Klein
import io.aatricks.llmedge.model.ModelSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Offline picture generation (FLUX.2 Klein 4B via stable-diffusion.cpp, through the llmedge
 * library). Runs in a separate process so a GPU driver problem can't crash the app.
 */
class Illustrator(private val context: Context, scope: CoroutineScope) {

    private val edge: LLMEdge = LLMEdge.create(
        context = context.applicationContext,
        scope = scope,
        config = LLMEdgeConfig(
            image = ImageRuntimeConfig(workerMode = DiffusionWorkerMode.ISOLATED_PROCESS),
        ),
    )

    private val modelSpecs get() = listOf(Flux2Klein.bonsaiDiffusionModel, Flux2Klein.textEncoder, Flux2Klein.vae)

    private val readyMarker = File(context.filesDir, "illustration_models.ready")
    /** Where each downloaded file is on the phone (one path per line), so drawing never needs the internet. */
    private val pathsFile = File(context.filesDir, "illustration_models.paths")

    val modelsReady: Boolean get() = readyMarker.exists()

    private val fileNames get() = modelSpecs.map { (it as ModelSpec.HuggingFace).filename!!.substringAfterLast('/') }
    /** Smallest believable size of each file (a cut-off download is smaller). */
    private val minBytes = listOf(300L shl 20, 500L shl 20, 50L shl 20)

    private fun ok(f: File?, i: Int) = f != null && f.isFile && f.length() >= minBytes[i]

    /** Finds the three files on the phone: saved paths first, then a search of the app's folders. */
    fun localFiles(): List<File?> {
        val saved = runCatching { pathsFile.readLines().map { File(it.trim()) } }.getOrNull().orEmpty()
        val roots = listOfNotNull(context.filesDir, context.getExternalFilesDir(null), context.cacheDir, context.externalCacheDir)
        val names = fileNames
        return names.indices.map { i ->
            saved.getOrNull(i)?.takeIf { ok(it, i) }
                ?: roots.asSequence().flatMap { r -> r.walkTopDown().maxDepth(8).filter { it.isFile && it.name == names[i] } }
                    .filter { ok(it, i) }.maxByOrNull { it.length() }
        }
    }

    private fun savePaths(files: List<File?>) {
        if (files.all { it != null }) pathsFile.writeText(files.joinToString("\n") { it!!.absolutePath })
    }

    /** null = all good, otherwise what is wrong (in simple words). */
    fun checkFiles(): String? {
        val files = localFiles()
        val missing = files.indices.filter { !ok(files[it], it) }
        if (missing.isEmpty()) { savePaths(files); readyMarker.writeText("ok"); return null }
        return "Picture file " + missing.joinToString(", ") { "${it + 1}" } + " of 3 is missing or broken"
    }

    /** Deletes the picture files so they can be downloaded again from the start. */
    fun deleteAll() {
        localFiles().forEach { it?.delete() }
        val roots = listOfNotNull(context.filesDir, context.getExternalFilesDir(null), context.cacheDir, context.externalCacheDir)
        val names = fileNames
        roots.forEach { r -> r.walkTopDown().maxDepth(8).filter { f -> f.isFile && names.any { n -> f.name.startsWith(n) } }.forEach { it.delete() } }
        readyMarker.delete(); pathsFile.delete()
    }

    /**
     * Downloads the three picture-model files (~3.7 GB total). [onProgress] gets 0..1 and a label
     * with speed and time left. Retries by itself when the connection times out or drops.
     */
    suspend fun download(onProgress: (Float, String) -> Unit) = withContext(Dispatchers.IO) {
        NetUse.start("Downloading the picture AI")
        try { downloadInner(onProgress) } finally { NetUse.end("Downloading the picture AI") }
    }

    private suspend fun downloadInner(onProgress: (Float, String) -> Unit) {
        val specs = modelSpecs
        val have = localFiles().toMutableList()
        specs.forEachIndexed { i, spec ->
            val name = "Picture model ${i + 1} of ${specs.size}"
            if (ok(have[i], i)) { onProgress((i + 1f) / specs.size, "$name • already on the phone ✓"); return@forEachIndexed }
            var attempt = 0
            while (true) {
                try {
                    onProgress(i.toFloat() / specs.size, "$name • starting…")
                    var t0 = System.nanoTime(); var b0 = -1L; var speed = 0L
                    have[i] = edge.models.prefetch(spec) { ev ->
                        val total = ev.totalBytes ?: 0L
                        val done = ev.downloadedBytes
                        val now = System.nanoTime()
                        if (b0 < 0) { b0 = done; t0 = now }
                        else if (now - t0 >= 1_000_000_000L) {
                            val s = (done - b0) * 1_000_000_000L / (now - t0)
                            speed = if (speed == 0L) s else (speed * 2 + s) / 3
                            b0 = done; t0 = now
                        }
                        val part = if (total > 0) done.toFloat() / total else 0f
                        onProgress((i + part) / specs.size,
                            "$name • ${FileDownloader.mb(done)}" + (if (total > 0) " of ${FileDownloader.mb(total)}" else "") +
                                " • ${FileDownloader.speed(speed)} • ${FileDownloader.timeLeft(done, total, speed)}")
                    }
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    attempt++
                    if (attempt > 15) throw Exception("Download keeps failing (${e.message}). Check the internet and try again.")
                    val wait = minOf(60, 5 * attempt)
                    for (s in wait downTo 1) {
                        onProgress(i.toFloat() / specs.size, "$name • connection problem, trying again in $s s…")
                        kotlinx.coroutines.delay(1000)
                    }
                }
            }
        }
        val found = localFiles().mapIndexed { i, f -> f ?: have[i] }
        val bad = found.indices.filter { !ok(found[it], it) }
        if (bad.isNotEmpty()) throw Exception("Picture file ${bad.first() + 1} of 3 did not download fully. Tap Download again.")
        savePaths(found)
        readyMarker.writeText("ok")
        onProgress(1f, "Done")
    }

    /**
     * Generates one picture in the given mood/style (worked out from the story itself, e.g. dark
     * horror vs warm romance) and saves it as a JPEG. Returns the file path.
     */
    suspend fun illustrate(
        prompt: String, style: String, storyId: String,
        onStep: (step: Int, total: Int) -> Unit = { _, _ -> },
        width: Int = 512, height: Int = 512,
    ): String = withContext(Dispatchers.IO) {
        // Use the files already on the phone, so drawing works fully offline (earlier versions
        // asked huggingface.co first and failed without internet).
        val files = localFiles()
        val bad = files.indices.filter { !ok(files[it], it) }
        if (bad.isNotEmpty()) throw IllegalStateException("The picture AI files are missing or broken. Open Settings › Pictures and tap Repair.")
        savePaths(files)
        val request = Flux2Klein.bonsaiImageRequest(
            prompt = "$prompt. Style: $style, detailed illustration",
            width = width,
            height = height,
            steps = 4,
        ).copy(
            model = ModelSpec.LocalFile(files[0]!!, Flux2Klein.bonsaiDiffusionModel.hints),
            textEncoder = ModelSpec.LocalFile(files[1]!!, Flux2Klein.textEncoder.hints),
            vae = ModelSpec.LocalFile(files[2]!!, Flux2Klein.vae.hints),
        )
        // Stream the drawing so each step can be shown on screen.
        var bitmap: Bitmap? = null
        edge.image.generateStream(request).collect { ev ->
            when (ev) {
                is io.aatricks.llmedge.image.GenerationStreamEvent.Progress -> onStep(ev.update.current, ev.update.total)
                is io.aatricks.llmedge.image.GenerationStreamEvent.Completed -> bitmap = ev.frames.firstOrNull()
            }
        }
        val bmp = bitmap ?: error("The picture AI returned no picture")
        val dir = File(context.filesDir, "images/$storyId").apply { mkdirs() }
        val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        file.absolutePath
    }

    /** Stops the picture being drawn right now. */
    fun cancel() {
        runCatching { edge.image.cancelGeneration() }
    }

    fun close() {
        runCatching { edge.close() }
    }
}
