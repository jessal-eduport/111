package com.eduport.storyloom.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Something the user taught the AI: a fact ("laterite stone weighs about 40 kg"), a story of
 * theirs (to learn their style), or a note. Only the items that match what is being written are
 * given to the AI, so the collection can grow without slowing it down.
 */
data class KnowledgeItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = KIND_FACT,
    val title: String = "",
    val text: String,
    val alwaysUse: Boolean = false,
    val enabled: Boolean = true,
    val created: Long = System.currentTimeMillis(),
) {
    companion object {
        const val KIND_FACT = "fact"
        const val KIND_STORY = "story"
        const val KIND_NOTE = "note"
    }
}

class KnowledgeStore(context: Context) {
    private val file = File(context.filesDir, "knowledge.json")

    fun load(): List<KnowledgeItem> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            runCatching {
                KnowledgeItem(o.getString("id"), o.optString("kind", KnowledgeItem.KIND_FACT), o.optString("title"),
                    o.getString("text"), o.optBoolean("always"), o.optBoolean("on", true), o.optLong("t"))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun save(items: List<KnowledgeItem>) {
        val a = JSONArray()
        items.forEach { k ->
            a.put(JSONObject().apply {
                put("id", k.id); put("kind", k.kind); put("title", k.title); put("text", k.text)
                put("always", k.alwaysUse); put("on", k.enabled); put("t", k.created)
            })
        }
        val tmp = File(file.parentFile, "knowledge.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file)
    }

    companion object {
        private val STOP = setOf(
            "the", "and", "that", "this", "with", "from", "have", "were", "they", "them", "their", "there", "then",
            "what", "when", "where", "which", "while", "will", "would", "could", "should", "about", "after", "before",
            "into", "your", "you", "she", "her", "his", "him", "was", "are", "for", "but", "not", "all", "any", "can",
            "had", "has", "how", "its", "our", "out", "who", "why", "one", "two", "very", "just", "like", "some",
            "more", "than", "also", "only", "over", "said", "says", "story", "scene", "write", "make", "long", "short",
        )

        fun words(s: String): Set<String> =
            Regex("[\\p{L}\\p{N}]{3,}").findAll(s.lowercase()).map { it.value }.filter { it !in STOP }
                .map { if (it.length > 4 && it.endsWith("s")) it.dropLast(1) else it }.toSet()

        /**
         * Picks what to give the AI for [query]: matching facts and notes (plus "always use" ones)
         * up to [factChars] characters, and the best-matching story of the user's as a style
         * example up to [storyChars]. Returns "" when nothing fits.
         */
        fun select(items: List<KnowledgeItem>, query: String, factChars: Int = 2400, storyChars: Int = 1400): String {
            val on = items.filter { it.enabled && it.text.isNotBlank() }
            if (on.isEmpty()) return ""
            val q = words(query)
            fun score(k: KnowledgeItem): Int {
                val w = words(k.title + " " + k.text.take(4000))
                return w.count { it in q }
            }
            val facts = on.filter { it.kind != KnowledgeItem.KIND_STORY }
                .map { it to (if (it.alwaysUse) 1000 else 0) + score(it) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
            val sb = StringBuilder()
            var used = 0
            for ((k, _) in facts) {
                val line = "- " + (if (k.title.isNotBlank()) "${k.title}: " else "") + k.text.trim().replace("\n", " ")
                val piece = line.take(600)
                if (used + piece.length > factChars) continue
                sb.append(piece).append('\n'); used += piece.length
            }
            val stories = on.filter { it.kind == KnowledgeItem.KIND_STORY }
            val story = stories.maxByOrNull { (if (it.alwaysUse) 1000 else 0) + score(it) * 10 + (it.created / 1_000_000_000L).toInt() }
            val out = StringBuilder()
            if (sb.isNotEmpty()) out.append("THINGS THE USER TAUGHT YOU (true facts; use them whenever they fit):\n").append(sb)
            if (story != null) {
                if (out.isNotEmpty()) out.append('\n')
                out.append("A STORY THE USER WROTE (copy its style, words and feel; do not copy its events unless asked):\n")
                    .append(story.text.trim().take(storyChars)).append('\n')
            }
            return out.toString().trim()
        }
    }
}
