package com.eduport.storyloom.ai

import com.eduport.storyloom.data.ChatMessage
import io.aatricks.llmedge.text.runtime.SmolLM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs any GGUF model with llama.cpp (via llmedge's SmolLM), CPU only.
 *
 * Uses SmolLM exactly the way llmedge's own tested text path does: native chat memory OFF
 * (storeChats = false), the conversation rendered into one prompt each turn, messages and KV
 * cache cleared before and after every reply, one call at a time. Flash attention is off because
 * it can crash with Gemma 3 (head size 256) on phone CPUs, and threads are capped at 4.
 */
class GgufEngine : ChatEngine {

    private var llm: SmolLM? = null
    private var loadedPath: String? = null
    private var ctx = 4096
    private val lock = Mutex()

    override val isLoaded: Boolean get() = llm != null
    override var backendName: String = "-"
        private set

    suspend fun load(file: File, contextSize: Int, threads: Int, temperature: Float) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (llm != null && loadedPath == file.absolutePath) return@withLock
            runCatching { llm?.close() }
            llm = null
            val t = threads.coerceIn(2, 4)
            val m = SmolLM(useVulkan = false)
            m.load(
                file.absolutePath,
                SmolLM.InferenceParams(
                    contextSize = contextSize.toLong(),
                    numThreads = t,
                    temperature = temperature.coerceIn(0.1f, 1.5f),
                    storeChats = false,
                    useFlashAttn = false,
                ),
            )
            llm = m
            ctx = contextSize
            loadedPath = file.absolutePath
            backendName = "CPU · $t threads · memory $contextSize"
        }
    }

    /**
     * One prompt containing the recent conversation and the new message. The history is cut to
     * fit the model's memory (about 3 characters per token), leaving room for the instructions
     * and the reply, so long stories never overflow it.
     */
    private fun render(history: List<ChatMessage>, userText: String, systemChars: Int): String {
        // About 3 characters per token in English; scripts like Malayalam use ~1.
        val sample = userText + history.lastOrNull()?.text.orEmpty().take(500)
        val perToken = if (sample.count { it.code < 128 } >= sample.length * 0.7) 3 else 1
        var budget = (ctx * perToken - systemChars - userText.length - 1200 * perToken).coerceAtLeast(600)
        val recent = ArrayList<ChatMessage>()
        for (m in history.filter { !it.blocked && !it.chapter && it.text.isNotBlank() }.asReversed()) {
            if (recent.size >= 6) break
            val len = minOf(m.text.length, 3000)
            if (len > budget) break
            recent.add(0, m.copy(text = m.text.take(3000))); budget -= len
        }
        if (recent.isEmpty()) return userText
        return buildString {
            append("Earlier in this conversation:\n\n")
            recent.forEach { m -> append(if (m.fromUser) "USER: " else "YOU: ").append(m.text).append("\n\n") }
            append("Now the user says:\n").append(userText)
        }
    }

    private suspend fun runTurn(system: String?, prompt: String, onChunk: suspend (String) -> Unit) {
        lock.withLock {
            val m = llm ?: error("Model not loaded")
            m.clearMessages()
            m.clearKvCache()
            system?.takeIf { it.isNotBlank() }?.let(m::addSystemPrompt)
            try {
                m.getResponseAsFlow(prompt).collect { piece -> if (piece != "[EOG]") onChunk(piece) }
            } finally {
                runCatching { m.clearKvCache() }
            }
        }
    }

    override fun stream(
        key: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userText: String,
        temperature: Float,
    ): Flow<String> = flow {
        val sb = StringBuilder()
        runTurn(systemInstruction, render(history, userText, systemInstruction.length)) { piece ->
            sb.append(piece)
            emit(sb.toString())
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun oneShot(prompt: String): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        runTurn(null, prompt) { sb.append(it) }
        sb.toString()
    }

    override fun cancel() {
        runCatching { llm?.stopCompletion() }
    }

    override fun resetConversation() { /* nothing kept between turns */ }

    override fun close() {
        runCatching { llm?.close() }
        llm = null
        loadedPath = null
    }
}
