package com.eduport.storyloom.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A picture placed inside a story, after paragraph [afterParagraph] (0-based). */
data class Illustration(val path: String, val afterParagraph: Int, val caption: String)

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val blocked: Boolean = false,
    val time: Long = System.currentTimeMillis(),
    val illustrations: List<Illustration> = emptyList(),
)

data class Story(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New story",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    /** "story" = scene-by-scene story, "chat" = general assistant. Older stories load as "story". */
    val mode: String = MODE_STORY,
    /** Short running summary of older scenes, so long stories stay consistent. */
    val summary: String = "",
    /** How many messages the summary covers. */
    val summaryUpTo: Int = 0,
) {
    val isChat: Boolean get() = mode == MODE_CHAT

    companion object {
        const val MODE_STORY = "story"
        const val MODE_CHAT = "chat"
    }

    val preview: String
        get() = messages.lastOrNull { !it.fromUser && !it.blocked }?.text?.take(120)
            ?: messages.firstOrNull()?.text?.take(120) ?: "Empty story"
}

/** Each story (chat) is stored as one JSON file on the tablet. Works fully offline. */
class StoryRepository(context: Context) {
    private val dir = File(context.filesDir, "stories").apply { mkdirs() }

    fun loadAll(): List<Story> =
        dir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { runCatching { fromJson(JSONObject(it.readText())) }.getOrNull() }
            ?.sortedWith(compareByDescending<Story> { it.pinned }.thenByDescending { it.updatedAt })
            ?: emptyList()

    fun save(story: Story) {
        val tmp = File(dir, "${story.id}.tmp")
        tmp.writeText(toJson(story).toString())
        tmp.renameTo(File(dir, "${story.id}.json"))
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        File(dir.parentFile, "images/$id").deleteRecursively()
    }

    private fun toJson(s: Story) = JSONObject().apply {
        put("id", s.id); put("title", s.title); put("pinned", s.pinned)
        put("createdAt", s.createdAt); put("updatedAt", s.updatedAt)
        put("mode", s.mode); put("summary", s.summary); put("summaryUpTo", s.summaryUpTo)
        put("messages", JSONArray().apply {
            s.messages.forEach { m ->
                put(JSONObject().apply {
                    put("u", m.fromUser); put("t", m.text); put("b", m.blocked); put("time", m.time)
                    put("img", JSONArray().apply {
                        m.illustrations.forEach { il ->
                            put(JSONObject().apply {
                                put("p", il.path); put("a", il.afterParagraph); put("c", il.caption)
                            })
                        }
                    })
                })
            }
        })
    }

    private fun fromJson(o: JSONObject): Story {
        val arr = o.optJSONArray("messages") ?: JSONArray()
        val msgs = (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val imgs = m.optJSONArray("img") ?: JSONArray()
            ChatMessage(
                fromUser = m.getBoolean("u"),
                text = m.getString("t"),
                blocked = m.optBoolean("b"),
                time = m.optLong("time"),
                illustrations = (0 until imgs.length()).map { j ->
                    val o2 = imgs.getJSONObject(j)
                    Illustration(o2.getString("p"), o2.optInt("a"), o2.optString("c"))
                },
            )
        }
        return Story(
            id = o.getString("id"),
            title = o.optString("title", "Story"),
            pinned = o.optBoolean("pinned"),
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
            messages = msgs,
            mode = o.optString("mode", Story.MODE_STORY),
            summary = o.optString("summary", ""),
            summaryUpTo = o.optInt("summaryUpTo", 0),
        )
    }
}
