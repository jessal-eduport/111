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
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wraps Google's LiteRT-LM on-device runtime. One Conversation per story chat, so the AI
 * remembers that story's history ("continue", "make it scarier", ...).
 */
class StoryEngine(private val context: Context) : ChatEngine {

    companion object {
        const val THINKING_PREFIX = "\u0000thinking:"
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    @Volatile private var conversationKey: String? = null
    /** The conversation generating right now (for cancel). */
    @Volatile private var active: Conversation? = null
    /** Characters sent into the current conversation; rebuilt before it overflows the model's memory. */
    private var charsInConversation = 0
    private val lock = Mutex()

    override var backendName: String = "-"
        private set

    override val isLoaded: Boolean get() = engine != null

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
                        maxNumTokens = 4096,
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
     * Streams the reply as the growing full text (not deltas). While the model is still
     * "thinking" (no story text yet) it emits [THINKING_PREFIX] + token count.
     * [key] identifies the story + settings; when it changes, a fresh conversation is created
     * from the saved [history].
     */
    override fun stream(
        key: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userText: String,
        temperature: Float,
    ): Flow<String> = flow {
        // The lock is held for the whole reply, so nothing can close the engine or start a
        // second conversation while this one is writing.
        lock.withLock {
            val e = engine ?: error("Story model not loaded")
            // About 3 characters per token in English, ~1 in other scripts; the model holds 4096 tokens.
            val perToken = if (userText.count { it.code < 128 } >= userText.length * 0.7) 3 else 1
            val maxChars = 4096 * perToken - 2400 * perToken - systemInstruction.length
            if (conversationKey != key || conversation == null || charsInConversation + userText.length > maxChars) {
                runCatching { conversation?.close() }
                conversation = null
                var budget = (maxChars - userText.length).coerceAtLeast(600)
                val picked = history
                    .filter { !it.blocked && !it.chapter && it.text.isNotBlank() }
                    .asReversed()
                    .takeWhile { m -> budget -= minOf(m.text.length, 3000); budget > 0 }
                    .take(8)
                    .asReversed()
                val initial = picked.map { if (it.fromUser) Message.user(it.text.take(3000)) else Message.model(it.text.take(3000)) }
                charsInConversation = picked.sumOf { minOf(it.text.length, 3000) }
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
            val conv = conversation!!
            active = conv
            var full = ""
            var thinkingChunks = 0
            try {
                conv.sendMessageAsync(
                    userText,
                    maxOutputToken = 2400,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ).collect { msg ->
                    val chunk = msg.toString()
                    if (chunk.isEmpty()) {
                        if (msg.channels.isNotEmpty() && full.isEmpty()) {
                            thinkingChunks++
                            emit(THINKING_PREFIX + thinkingChunks)
                        }
                        return@collect
                    }
                    // Handle both cumulative and delta style emissions.
                    full = if (full.isNotEmpty() && chunk.startsWith(full)) chunk else full + chunk
                    emit(full)
                }
            } finally {
                active = null
                charsInConversation += userText.length + full.length
            }
        }
    }.flowOn(Dispatchers.IO)

    /** One-off prompt in a throwaway conversation (used for illustration scene prompts). */
    override suspend fun oneShot(prompt: String): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val e = engine ?: error("Story model not loaded")
            val c = e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of("You write short, concrete visual descriptions for illustrators."),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.4),
                )
            )
            active = c
            try {
                c.sendMessage(prompt, thinkingConfig = ThinkingConfig(enableThinking = false)).toString()
            } finally {
                active = null
                runCatching { c.close() }
            }
        }
    }

    /** Stops the reply that is being generated right now. */
    override fun cancel() {
        runCatching { active?.cancelProcess() }
        // A cancelled conversation must not be reused.
        conversationKey = null
    }

    /** Forget the current conversation; it is closed safely before the next reply. */
    override fun resetConversation() {
        conversationKey = null
    }

    /**
     * Unloads the model. Stops any running reply, then frees the engine once that reply has let go
     * of the lock (never while it is still writing).
     */
    override fun close() {
        cancel()
        val e = engine
        engine = null
        if (e == null) return
        CoroutineScope(Dispatchers.IO).launch(start = CoroutineStart.UNDISPATCHED) {
            lock.withLock {
                runCatching { conversation?.close() }
                conversation = null
                conversationKey = null
                runCatching { e.close() }
            }
        }
    }
}
