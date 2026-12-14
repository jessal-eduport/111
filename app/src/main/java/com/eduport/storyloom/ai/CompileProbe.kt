package com.eduport.storyloom.ai

import io.aatricks.llmedge.SmolLM
import io.aatricks.llmedge.Whisper

/** Build-time check that the GGUF and Whisper APIs used by StoryLoom 2 exist. Not called at runtime. */
@Suppress("unused", "DEPRECATION")
internal object CompileProbe {
    suspend fun probe(path: String) {
        val llm = SmolLM(useVulkan = false)
        llm.load(path, SmolLM.InferenceParams(contextSize = 4096L, numThreads = 4, temperature = 0.8f))
        llm.addSystemPrompt("x"); llm.addUserMessage("x"); llm.addAssistantMessage("x")
        llm.getResponseAsFlow("x").collect { }
        llm.stopCompletion(); llm.clearMessages(); llm.getResponseGenerationSpeed(); llm.close()
        val w = Whisper.load(path, useGpu = false)
        w.transcribe(FloatArray(16000), Whisper.TranscribeParams(language = "en")).joinToString { it.text }
        w.close()
    }
}
