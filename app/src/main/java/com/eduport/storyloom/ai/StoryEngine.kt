package com.eduport.storyloom.ai

import android.content.Context
import com.eduport.storyloom.data.ChatMessage
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wraps Google's LiteRT-LM on-device runtime. One Conversation per story chat, so the AI
 * remembers that story's history ("continue", "make it scarier", ...).
 */
class StoryEngine(private val context: Context) {

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var conversationKey: String? = null
    private val lock = Mutex()

    var backendName: String = "-"
        private set

    val isLoaded: Boolean get() = engine != null

    suspend fun load(modelFile: File, preferGpu: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (engine != null) return@withLock
            val attempts = if (preferGpu) listOf("GPU", "CPU") else listOf("CPU")
            var lastError: Throwable? = null
            for (b in attempts) {
                try {
                    val cfg = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = if (b == "GPU") Backend.GPU() else Backend.CPU(),
                        cacheDir = context.cacheDir.path,
                    )
                    val e = Engine(cfg)
                    e.initialize()
                    engine = e
                    backendName = b
                    return@withLock
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            throw IllegalStateException("Could not load the story model: ${lastError?.message}", lastError)
        }
    }

    /**
     * Streams the reply as the growing full text (not deltas).
     * [key] identifies the story + settings; when it changes, a fresh conversation is created
     * from the saved [history].
     */
    fun stream(
        key: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userText: String,
        temperature: Float,
    ): Flow<String> = flow {
        val conv = lock.withLock {
            val e = engine ?: error("Story model not loaded")
            if (conversationKey != key || conversation == null) {
                runCatching { conversation?.close() }
                val initial = history
                    .filter { !it.blocked && it.text.isNotBlank() }
                    .takeLast(12)
                    .map { if (it.fromUser) Message.user(it.text) else Message.model(it.text) }
                conversation = e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(systemInstruction),
                        initialMessages = initial,
                        samplerConfig = SamplerConfig(
                            topK = 40,
                            topP = 0.95,
                            temperature = temperature.toDouble(),
                        ),
                    )
                )
                conversationKey = key
            }
            conversation!!
        }
        var full = ""
        conv.sendMessageAsync(userText).collect { msg ->
            val chunk = msg.toString()
            // Handle both cumulative and delta style emissions.
            full = if (chunk.startsWith(full) && full.isNotEmpty()) chunk else full + chunk
            emit(full)
        }
    }

    /** One-off prompt in a throwaway conversation (used for illustration scene prompts). */
    suspend fun oneShot(prompt: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val e = engine ?: error("Story model not loaded")
            val c = e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of("You write short, concrete visual descriptions for illustrators."),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.4),
                )
            )
            try {
                c.sendMessage(prompt).toString()
            } finally {
                runCatching { c.close() }
            }
        }
    }

    /** Forget the current conversation (story switched, settings changed, or edited). */
    fun resetConversation() {
        runCatching { conversation?.close() }
        conversation = null
        conversationKey = null
    }

    fun close() {
        resetConversation()
        runCatching { engine?.close() }
        engine = null
    }
}
