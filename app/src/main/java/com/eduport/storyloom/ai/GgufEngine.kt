package com.eduport.storyloom.ai

import com.eduport.storyloom.data.ChatMessage
import io.aatricks.llmedge.SmolLM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs any GGUF model with llama.cpp (via llmedge's SmolLM). CPU only; context size and thread
 * count come from Settings (defaults 4096 and 4, which kept PocketPal fast on the Poco X6).
 */
@Suppress("DEPRECATION")
class GgufEngine : ChatEngine {

    private var llm: SmolLM? = null
    private var loadedPath: String? = null
    private var conversationKey: String? = null
    private val lock = Mutex()

    override val isLoaded: Boolean get() = llm != null
    override var backendName: String = "-"
        private set

    suspend fun load(file: File, contextSize: Int, threads: Int, temperature: Float) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (llm != null && loadedPath == file.absolutePath) return@withLock
            runCatching { llm?.close() }
            val m = SmolLM(useVulkan = false)
            m.load(
                file.absolutePath,
                SmolLM.InferenceParams(
                    contextSize = contextSize.toLong(),
                    numThreads = threads,
                    temperature = temperature,
                ),
            )
            llm = m
            loadedPath = file.absolutePath
            conversationKey = null
            backendName = "CPU · $threads threads · ctx $contextSize"
        }
    }

    override fun stream(
        key: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userText: String,
        temperature: Float,
    ): Flow<String> = flow {
        val m = lock.withLock {
            val m = llm ?: error("Model not loaded")
            if (conversationKey != key) {
                m.clearMessages()
                m.addSystemPrompt(systemInstruction)
                history.filter { !it.blocked && it.text.isNotBlank() }.takeLast(6).forEach {
                    if (it.fromUser) m.addUserMessage(it.text) else m.addAssistantMessage(it.text)
                }
                conversationKey = key
            }
            m
        }
        val sb = StringBuilder()
        m.getResponseAsFlow(userText).collect { piece ->
            sb.append(piece)
            emit(sb.toString())
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun oneShot(prompt: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val m = llm ?: error("Model not loaded")
            // Run in a clean conversation, then make the next story message rebuild its context.
            m.clearMessages()
            conversationKey = null
            val sb = StringBuilder()
            m.getResponseAsFlow(prompt).collect { sb.append(it) }
            m.clearMessages()
            sb.toString()
        }
    }

    override fun cancel() {
        runCatching { llm?.stopCompletion() }
    }

    override fun resetConversation() {
        conversationKey = null
    }

    override fun close() {
        runCatching { llm?.close() }
        llm = null
        loadedPath = null
        conversationKey = null
    }
}
