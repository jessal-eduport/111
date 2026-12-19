package com.eduport.storyloom.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * "About you": lasting things StoryLoom learned from what the user typed in any chat or story —
 * facts and events they told, what they like or dislike in stories, and how they write.
 * Used in every new scene and chat. The user can see, edit and delete every line.
 */
data class AboutItem(
    val id: String,
    val kind: String,          // fact / likes / style
    val text: String,
    val created: Long = System.currentTimeMillis(),
) {
    companion object {
        const val FACT = "fact"
        const val LIKES = "likes"
        const val STYLE = "style"
        val LABELS = mapOf(FACT to "Things you told", LIKES to "What you like / don't like", STYLE to "How you write")
    }
}

class AboutMeStore(context: Context) {
    private val file = File(context.filesDir, "about_me.json")
    /** How far each chat has been read: story id -> message count. */
    private val readFile = File(context.filesDir, "about_me_read.json")

    fun load(): List<AboutItem> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            runCatching { AboutItem(o.getString("id"), o.optString("kind", AboutItem.FACT), o.getString("text"), o.optLong("t")) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun save(items: List<AboutItem>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().apply { put("id", it.id); put("kind", it.kind); put("text", it.text); put("t", it.created) }) }
        val tmp = File(file.parentFile, "about_me.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file)
    }

    fun readUpTo(storyId: String): Int = runCatching { JSONObject(readFile.readText()).optInt(storyId, 0) }.getOrDefault(0)

    fun setReadUpTo(storyId: String, n: Int) {
        val o = runCatching { JSONObject(readFile.readText()) }.getOrDefault(JSONObject())
        o.put(storyId, n)
        readFile.writeText(o.toString())
    }

    companion object {
        const val MAX_ITEMS = 80

        /** Short text for the AI: newest lines first, kept small so the model stays fast. */
        fun promptText(items: List<AboutItem>, maxChars: Int = 1400): String {
            if (items.isEmpty()) return ""
            val sb = StringBuilder()
            listOf(AboutItem.LIKES, AboutItem.STYLE, AboutItem.FACT).forEach { kind ->
                val lines = items.filter { it.kind == kind }.sortedByDescending { it.created }
                if (lines.isEmpty()) return@forEach
                val head = when (kind) {
                    AboutItem.LIKES -> "What the user likes and does not like in stories:"
                    AboutItem.STYLE -> "How the user writes (answer in a way that suits them):"
                    else -> "Things the user told you before (use them when they fit):"
                }
                val block = StringBuilder("$head\n")
                for (l in lines) {
                    if (sb.length + block.length + l.text.length + 3 > maxChars) break
                    block.append("- ").append(l.text).append('\n')
                }
                if (block.lines().size > 2) sb.append(block)
            }
            return sb.toString().trim()
        }

        /** Same meaning already saved? (simple word overlap, so small rewordings don't pile up) */
        fun isDuplicate(text: String, items: List<AboutItem>): Boolean {
            fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.toSet()
            val w = words(text)
            if (w.isEmpty()) return true
            return items.any { i ->
                val o = words(i.text)
                o.isNotEmpty() && (w intersect o).size.toFloat() / minOf(w.size, o.size) >= 0.75f
            }
        }
    }
}
