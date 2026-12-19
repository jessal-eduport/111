package com.eduport.storyloom.data

import android.content.Context

enum class StoryLength(val label: String, val words: Int) {
    /** Elaborate what the user gave, as long as their idea needs; never pad with new events. */
    AUTO("Match my idea", 0),
    SHORT("Short", 250), MEDIUM("Medium", 600), LONG("Long", 1200),
    /** The user's own number of words. */
    CUSTOM("My words", 0),
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("storyloom", Context.MODE_PRIVATE)

    /** 18+ content block. ON by default when the app is installed. */
    var adultFilterOn: Boolean
        // Test builds: off unless switched on (v3.7.0 turns it off once on update).
        get() = if (!sp.getBoolean("filter_off_v37", false)) {
            sp.edit().putBoolean("filter_off_v37", true).putBoolean("adult_filter_on", false).apply(); false
        } else sp.getBoolean("adult_filter_on", false)
        set(v) = sp.edit().putBoolean("adult_filter_on", v).apply()

    var modelUrl: String
        get() = sp.getString("model_url", DEFAULT_MODEL_URL) ?: DEFAULT_MODEL_URL
        set(v) = sp.edit().putString("model_url", v.trim()).apply()

    var downloadId: Long
        get() = sp.getLong("download_id", -1L)
        set(v) = sp.edit().putLong("download_id", v).apply()

    var storyLength: StoryLength
        get() = runCatching { StoryLength.valueOf(sp.getString("length2", "AUTO")!!) }
            .getOrDefault(StoryLength.AUTO)
        set(v) = sp.edit().putString("length2", v.name).apply()

    /** Words for "My words" length (100–1500). */
    var customWords: Int
        get() = sp.getInt("custom_words", 400)
        set(v) = sp.edit().putInt("custom_words", v.coerceIn(100, 1500)).apply()

    var creativity: Float
        get() = sp.getFloat("creativity", 0.75f)
        set(v) = sp.edit().putFloat("creativity", v).apply()

    /** Automatically add pictures in between the story after it is written. */
    var autoIllustrate: Boolean
        get() = false   // automatic pictures were removed at the user's request
        set(v) = sp.edit().putBoolean("auto_illustrate", v).apply()

    /** Story memory update: every N scenes (1 or 2), or 0 = only when I tap "Update now". */
    /** Learn lasting things about the user from what they type ("About you"). */
    var learnAboutMe: Boolean
        get() = sp.getBoolean("learn_about_me", true)
        set(v) = sp.edit().putBoolean("learn_about_me", v).apply()

    var memoryEvery: Int
        get() = sp.getInt("memory_every", 1)
        set(v) = sp.edit().putInt("memory_every", v.coerceIn(0, 2)).apply()

    var picturesPerStory: Int
        get() = sp.getInt("pictures_per_story", 2)
        set(v) = sp.edit().putInt("pictures_per_story", v.coerceIn(1, 4)).apply()

    var useGpu: Boolean
        get() = sp.getBoolean("use_gpu2", false)
        set(v) = sp.edit().putBoolean("use_gpu2", v).apply()

    /** Which model writes the stories: [ModelCatalog.BUILTIN_ID] or a GGUF model id. */
    var activeModelId: String
        get() = sp.getString("active_model", ModelCatalog.BUILTIN_ID) ?: ModelCatalog.BUILTIN_ID
        set(v) = sp.edit().putString("active_model", v).apply()

    /** Context size for GGUF models. 4096 is fast; very large values make phones crawl. */
    var contextSize: Int
        get() = sp.getInt("context_size", 4096)
        set(v) = sp.edit().putInt("context_size", v.coerceIn(1024, 32768)).apply()

    var threads: Int
        get() = sp.getInt("threads", 4)
        set(v) = sp.edit().putInt("threads", v.coerceIn(1, 8)).apply()

    /** Simple, everyday English with short sentences. */
    var simpleEnglish: Boolean
        get() = sp.getBoolean("simple_english", true)
        set(v) = sp.edit().putBoolean("simple_english", v).apply()

    var customModelsJson: String
        get() = sp.getString("custom_models", "[]") ?: "[]"
        set(v) = sp.edit().putString("custom_models", v).apply()

    /** Picture style; "Auto" lets the AI match the story's mood. */
    var pictureStyle: String
        get() = sp.getString("picture_style", "Auto") ?: "Auto"
        set(v) = sp.edit().putString("picture_style", v).apply()

    /** Reading voice ("" = best one picked automatically), speed and pitch. */
    var ttsVoice: String
        get() = sp.getString("tts_voice", "") ?: ""
        set(v) = sp.edit().putString("tts_voice", v).apply()
    var ttsRate: Float
        get() = sp.getFloat("tts_rate", 0.95f)
        set(v) = sp.edit().putFloat("tts_rate", v.coerceIn(0.5f, 1.6f)).apply()
    var ttsPitch: Float
        get() = sp.getFloat("tts_pitch", 1.0f)
        set(v) = sp.edit().putFloat("tts_pitch", v.coerceIn(0.6f, 1.5f)).apply()

    /** Language the stories are written in. */
    var storyLanguage: String
        get() = sp.getString("story_language2", com.eduport.storyloom.safety.ContentFilter.AUTO_LANGUAGE)
            ?: com.eduport.storyloom.safety.ContentFilter.AUTO_LANGUAGE
        set(v) = sp.edit().putString("story_language2", v).apply()

    var fontScale: Float
        get() = sp.getFloat("font_scale", 1f)
        set(v) = sp.edit().putFloat("font_scale", v.coerceIn(0.8f, 1.6f)).apply()

    /** "system", "light" or "dark". */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    /** SHA-256 of the app-lock PIN, or "" when there is no lock. */
    var pinHash: String
        get() = sp.getString("pin_hash", "") ?: ""
        set(v) = sp.edit().putString("pin_hash", v).apply()

    fun downloadIdFor(modelId: String): Long = sp.getLong("dl_$modelId", -1L)
    fun setDownloadIdFor(modelId: String, id: Long) = sp.edit().putLong("dl_$modelId", id).apply()

    companion object {
        // Gemma 4 E2B (Apache-2.0, ~2.6 GB) from the LiteRT community on Hugging Face.
        const val DEFAULT_MODEL_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
    }
}
