package com.eduport.storyloom.ai

import com.eduport.storyloom.data.ChatMessage
import kotlinx.coroutines.flow.Flow

/** Common shape of the two AI runtimes: LiteRT-LM (built-in Gemma 4) and llama.cpp (any GGUF). */
interface ChatEngine {
    val isLoaded: Boolean
    val backendName: String

    /**
     * Streams the reply as the growing full text. [key] identifies the chat + settings; when it
     * changes, a fresh conversation is rebuilt from [history].
     */
    fun stream(
        key: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userText: String,
        temperature: Float,
    ): Flow<String>

    suspend fun oneShot(prompt: String): String
    fun cancel()
    fun resetConversation()
    fun close()
}
