package com.eduport.storyloom.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * A chat/story model the app can run. [BUILTIN_ID] is the original Gemma 4 E2B (LiteRT-LM) model;
 * every other entry is a GGUF file run by llama.cpp (through llmedge).
 */
data class ModelInfo(
    val id: String,
    val name: String,
    val url: String,
    val sizeMb: Int,
    val note: String,
    val custom: Boolean = false,
    /** Short label shown on the Models screen, e.g. "Recommended". */
    val badge: String = "",
) {
    val isBuiltin: Boolean get() = id == ModelCatalog.BUILTIN_ID
}

object ModelCatalog {
    const val BUILTIN_ID = "builtin-gemma4-e2b"

    private const val HF = "https://huggingface.co"

    /** Ungated mirrors, so no Hugging Face login is needed. */
    val builtIn: List<ModelInfo> = listOf(
        ModelInfo(BUILTIN_ID, "Gemma 4 E2B (built-in)", Prefs.DEFAULT_MODEL_URL, 2600,
            "The original StoryLoom model. Good stories, can use the GPU.", badge = "Built-in"),
        ModelInfo("gemma3-4b-qat", "Gemma 3 4B",
            "$HF/lmstudio-community/gemma-3-4B-it-qat-GGUF/resolve/main/gemma-3-4B-it-QAT-Q4_0.gguf", 2370,
            "Best writing quality. Same model you used in PocketPal.", badge = "Recommended"),
        ModelInfo("gemma3-1b-qat", "Gemma 3 1B",
            "$HF/lmstudio-community/gemma-3-1B-it-qat-GGUF/resolve/main/gemma-3-1B-it-QAT-Q4_0.gguf", 720,
            "Very fast, simpler writing. Good for quick chat.", badge = "Fastest"),
        ModelInfo("llama32-3b", "Llama 3.2 3B",
            "$HF/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf", 2020,
            "Fast and friendly. Llama 3.2 Community Licence."),
        ModelInfo("qwen3-4b", "Qwen3 4B Instruct",
            "$HF/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen3-4B-Instruct-2507-Q4_K_M.gguf", 2500,
            "Smart all-rounder for questions and chat."),
    )

    /** Turns a Hugging Face page or file link into a direct download link. */
    fun normaliseUrl(raw: String): String {
        var u = raw.trim()
        if (u.startsWith("huggingface.co")) u = "https://$u"
        u = u.replace("/blob/", "/resolve/")
        if (u.contains("huggingface.co") && !u.contains("download=")) {
            u = u.substringBefore("?")
        }
        return u
    }

    fun customToJson(list: List<ModelInfo>): String = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().apply { put("id", m.id); put("name", m.name); put("url", m.url); put("size", m.sizeMb); put("note", m.note) })
        }
    }.toString()

    fun customFromJson(json: String?): List<ModelInfo> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            ModelInfo(o.getString("id"), o.getString("name"), o.getString("url"), o.optInt("size"),
                o.optString("note", "Added by you"), custom = true)
        }
    }.getOrDefault(emptyList())
}
