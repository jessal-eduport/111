package com.eduport.storyloom.ai

import android.content.Context
import android.graphics.Bitmap
import io.aatricks.llmedge.DiffusionWorkerMode
import io.aatricks.llmedge.ImageRuntimeConfig
import io.aatricks.llmedge.LLMEdge
import io.aatricks.llmedge.LLMEdgeConfig
import io.aatricks.llmedge.image.Flux2Klein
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

    val modelsReady: Boolean get() = readyMarker.exists()

    /** Downloads the three picture-model files (~3.7 GB total). [onProgress] gets 0..1. */
    suspend fun download(onProgress: (Float, String) -> Unit) = withContext(Dispatchers.IO) {
        val specs = modelSpecs
        specs.forEachIndexed { i, spec ->
            val label = "Picture model ${i + 1} of ${specs.size}"
            onProgress(i.toFloat() / specs.size, label)
            edge.models.prefetch(spec) { ev ->
                val total = ev.totalBytes ?: 0L
                val part = if (total > 0) ev.downloadedBytes.toFloat() / total else 0f
                onProgress((i + part) / specs.size, label)
            }
        }
        readyMarker.writeText("ok")
        onProgress(1f, "Done")
    }

    /**
     * Generates one picture in the given mood/style (worked out from the story itself, e.g. dark
     * horror vs warm romance) and saves it as a JPEG. Returns the file path.
     */
    suspend fun illustrate(prompt: String, style: String, storyId: String): String = withContext(Dispatchers.IO) {
        val request = Flux2Klein.bonsaiImageRequest(
            prompt = "$prompt. Style: $style, detailed illustration",
            width = 512,
            height = 512,
            steps = 4,
        )
        val bitmap: Bitmap = edge.image.generate(request)
        val dir = File(context.filesDir, "images/$storyId").apply { mkdirs() }
        val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        file.absolutePath
    }

    fun close() {
        runCatching { edge.close() }
    }
}
