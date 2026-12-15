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
    /** Starred as a favourite scene: the AI copies the style of favourites. */
    val starred: Boolean = false,
    /** A chapter divider ("Chapter 2: The cave"), not a scene. */
    val chapter: Boolean = false,
)

/** A character set up before (or during) a story. [nature] = personality; [details] = age, looks, relation. */
data class StoryCharacter(val name: String, val nature: String = "", val details: String = "")

/**
 * Continuity notes for one character, kept up to date as the story goes on (story memory).
 * Blank = not known yet.
 */
data class CharState(
    val name: String,
    val who: String = "",
    val looks: String = "",
    val wearing: String = "",
    val place: String = "",
    val carrying: String = "",
    val feeling: String = "",
    val relations: String = "",
    /** What they are busy with (reading a book…), so they go back to it after talking. */
    val doing: String = "",
    /** Jobs started and left halfway, with details (which tree, where), to finish later the same way. */
    val unfinished: String = "",
) {
    /** One compact line for the AI. */
    fun line(): String = buildString {
        append("- $name")
        if (who.isNotBlank()) append(": $who")
        listOf("looks" to looks, "wearing" to wearing, "now at" to place, "doing" to doing, "left halfway" to unfinished, "has" to carrying,
            "feeling" to feeling, "with others" to relations)
            .filter { it.second.isNotBlank() }.forEach { append(" | ${it.first}: ${it.second}") }
    }
}

/** Where and when the story is right now. */
data class SceneState(
    val place: String = "",
    val time: String = "",
    val weather: String = "",
    val open: String = "",
) {
    val isEmpty: Boolean get() = place.isBlank() && time.isBlank() && weather.isBlank() && open.isBlank()
}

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
    /** Story setup (all optional). */
    val characters: List<StoryCharacter> = emptyList(),
    val genre: String = "",
    val mainIdea: String = "",
    val setting: String = "",
    /** True once the setup screen was saved or skipped. Older stories count as set up. */
    val setupDone: Boolean = true,
    /** Story memory: how each character looks, what they wear, where they are… */
    val charStates: List<CharState> = emptyList(),
    val scene: SceneState = SceneState(),
    /** How many messages the story memory covers. */
    val stateUpTo: Int = 0,
) {
    /** Story memory as plain text for the AI (kept short so it fits the model's memory). */
    val stateText: String
        get() = buildString {
            if (!scene.isEmpty) {
                if (scene.place.isNotBlank()) append("Place now: ${scene.place}\n")
                if (scene.time.isNotBlank()) append("Time now: ${scene.time}\n")
                if (scene.weather.isNotBlank()) append("Weather: ${scene.weather}\n")
                if (scene.open.isNotBlank()) append("Not finished yet: ${scene.open}\n")
            }
            charStates.forEach { append(it.line().take(320)).append("\n") }
        }.trim().take(2200)

    /** The fixed facts the AI must always follow (characters + basics), as plain text. */
    val bible: String
        get() = buildString {
            if (characters.isNotEmpty()) {
                append("Characters (always keep their names and nature):\n")
                characters.forEach { c ->
                    append("- ${c.name}")
                    if (c.nature.isNotBlank()) append(": ${c.nature}")
                    if (c.details.isNotBlank()) append(" (${c.details})")
                    append("\n")
                }
            }
            if (genre.isNotBlank()) append("Genre: $genre\n")
            if (mainIdea.isNotBlank()) append("Main idea: $mainIdea\n")
            if (setting.isNotBlank()) append("Setting: $setting\n")
        }.trim()

    val isChat: Boolean get() = mode == MODE_CHAT || mode == MODE_CHARACTER
    /** Talking to one character from a story (characters[0]). */
    val isCharacter: Boolean get() = mode == MODE_CHARACTER

    companion object {
        const val MODE_STORY = "story"
        const val MODE_CHAT = "chat"
        const val MODE_CHARACTER = "character"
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
        put("genre", s.genre); put("idea", s.mainIdea); put("setting", s.setting); put("setupDone", s.setupDone)
        put("stUp", s.stateUpTo)
        put("scene", JSONObject().apply { put("p", s.scene.place); put("t", s.scene.time); put("w", s.scene.weather); put("o", s.scene.open) })
        put("cst", JSONArray().apply {
            s.charStates.forEach { c -> put(JSONObject().apply {
                put("n", c.name); put("who", c.who); put("l", c.looks); put("w", c.wearing); put("p", c.place)
                put("c", c.carrying); put("f", c.feeling); put("r", c.relations); put("d", c.doing); put("u", c.unfinished)
            }) }
        })
        put("chars", JSONArray().apply {
            s.characters.forEach { c -> put(JSONObject().apply { put("n", c.name); put("k", c.nature); put("d", c.details) }) }
        })
        put("messages", JSONArray().apply {
            s.messages.forEach { m ->
                put(JSONObject().apply {
                    put("u", m.fromUser); put("t", m.text); put("b", m.blocked); put("time", m.time)
                    put("s", m.starred); put("ch", m.chapter)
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
                starred = m.optBoolean("s"),
                chapter = m.optBoolean("ch"),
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
            genre = o.optString("genre", ""),
            mainIdea = o.optString("idea", ""),
            setting = o.optString("setting", ""),
            setupDone = o.optBoolean("setupDone", true),
            characters = o.optJSONArray("chars")?.let { a ->
                (0 until a.length()).map { i ->
                    val c = a.getJSONObject(i)
                    StoryCharacter(c.optString("n"), c.optString("k"), c.optString("d"))
                }
            } ?: emptyList(),
            stateUpTo = o.optInt("stUp", 0),
            scene = o.optJSONObject("scene")?.let { sc ->
                SceneState(sc.optString("p"), sc.optString("t"), sc.optString("w"), sc.optString("o"))
            } ?: SceneState(),
            charStates = o.optJSONArray("cst")?.let { a ->
                (0 until a.length()).map { i ->
                    val c = a.getJSONObject(i)
                    CharState(c.optString("n"), c.optString("who"), c.optString("l"), c.optString("w"),
                        c.optString("p"), c.optString("c"), c.optString("f"), c.optString("r"), c.optString("d"), c.optString("u"))
                }
            } ?: emptyList(),
        )
    }
}
