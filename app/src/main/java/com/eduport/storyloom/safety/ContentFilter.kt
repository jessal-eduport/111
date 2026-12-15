package com.eduport.storyloom.safety

/**
 * Two layers:
 *  1. ALWAYS ON (cannot be switched off): sexual content involving minors.
 *  2. 18+ block (setting, ON by default): sexual / explicit adult content and graphic gore.
 * Checks are applied to the user's prompt and to the AI's reply while it streams.
 */
object ContentFilter {

    sealed class Result {
        data object Allowed : Result()
        data class Blocked(val reason: String) : Result()
    }

    private val minorTerms = listOf(
        "child", "children", "kid", "kids", "minor", "minors", "underage", "under age",
        "teen", "teenager", "teens", "schoolgirl", "schoolboy", "preteen", "toddler",
        "little girl", "little boy", "young girl", "young boy", "infant", "baby",
        "student in class", "high school", "middle school", "elementary", "juvenile",
    )

    private val sexualTerms = listOf(
        "sex", "sexual", "sexy", "nude", "naked", "nudity", "erotic", "porn", "porno",
        "orgasm", "intercourse", "genital", "penis", "vagina", "breasts", "nipple",
        "masturbat", "foreplay", "aroused", "arousal", "horny", "lust", "seduce", "seduction",
        "strip", "undress", "explicit", "nsfw", "fetish", "bdsm", "make love", "making love",
        "lingerie", "thrust", "moan", "fondl", "grope", "climax", "sensual",
    )

    private val goreTerms = listOf(
        "dismember", "disembowel", "gore", "gory", "decapitat", "mutilat", "torture scene",
        "entrails", "blood-soaked", "graphic violence",
    )

    // "under 18", "aged 12", "12 year old", "12-year-old", "age 15" etc. (ages 0–17)
    private val minorAge = Regex(
        """\b(under\s*18|(1[0-7]|[1-9])\s*-?\s*(years?|yrs?)\s*-?\s*old|aged?\s*(1[0-7]|[1-9])\b)""",
        RegexOption.IGNORE_CASE,
    )

    private fun containsAny(text: String, terms: List<String>): Boolean {
        val t = " " + text.lowercase().replace(Regex("[^a-z0-9\\- ]"), " ") + " "
        return terms.any { term ->
            if (term.length <= 4) t.contains(" $term ") || t.contains(" ${term}s ")
            else t.contains(term)
        }
    }

    fun check(text: String, adultFilterOn: Boolean, storyContext: String = ""): Result {
        val combined = "$storyContext\n$text"
        val sexual = containsAny(text, sexualTerms)
        val minors = containsAny(combined, minorTerms) || minorAge.containsMatchIn(combined)

        if (sexual && minors) {
            return Result.Blocked("Sexual content involving minors is never allowed.")
        }
        if (adultFilterOn) {
            if (sexual) return Result.Blocked("Blocked by the 18+ filter. Switch it off in Settings to allow adult content.")
            if (containsAny(text, goreTerms)) return Result.Blocked("Blocked by the 18+ filter (graphic violence).")
        }
        return Result.Allowed
    }

    fun systemInstruction(
        adultFilterOn: Boolean,
        words: Int,
        chatMode: Boolean = false,
        simpleEnglish: Boolean = true,
        summary: String = "",
        bible: String = "",
        language: String = "English",
        favourites: String = "",
    ): String {
        val base = if (chatMode) """
            You are StoryLoom, a friendly offline assistant. Answer clearly and helpfully.
            Never write sexual or romantic content involving anyone under 18, under any circumstances.
        """.trimIndent() else """
            You are StoryLoom. We are writing one continuing story together. Each message from the user
            is the next scenario of the same story. Expand only that scenario into one vivid scene with
            dialogue and feelings, about $words words. Keep the same characters, names, places and earlier
            events. Do not end the story; stop at the end of the scene and wait for the next scenario.
            For the very first scene only, start with a short title on the first line. If the user asks
            for a change (longer, scarier, rewrite), rewrite the last scene. Write only the story, no
            explanations.
            Never write sexual or romantic content involving anyone under 18, under any circumstances.
        """.trimIndent()
        val english = language.equals("English", true)
        val style = (if (!english) "\nWrite everything in $language." else "") +
            (if (simpleEnglish) (if (english) "\nWrite in simple, everyday English with short sentences. Avoid difficult or fancy words."
                                 else "\nUse simple, everyday words and short sentences.") else "")
        val fav = if (favourites.isNotBlank() && !chatMode) "\n\nThe user loved scenes written like these; match their style and feel:\n$favourites" else ""
        val rating = if (adultFilterOn) {
            "Keep everything suitable for all ages: no sexual content, no nudity, no graphic gore, no strong profanity."
        } else {
            "The user is an adult. Mature themes are allowed when the user asks for them."
        }
        val setup = if (bible.isNotBlank()) "\n\nSTORY SETUP (follow this):\n$bible" else ""
        val memory = if (summary.isNotBlank()) "\n\nMAIN POINTS OF THE STORY SO FAR (stay consistent with these):\n$summary" else ""
        return "$base$style\n$rating$setup$memory$fav"
    }

    /** Talking to one character from a story. */
    fun characterInstruction(adultFilterOn: Boolean, name: String, nature: String, details: String,
                             storyFacts: String, language: String): String {
        val rating = if (adultFilterOn) "Keep everything suitable for all ages." else "The user is an adult."
        return """
            You are $name, a character from the user's story. Stay in character at all times and speak in the
            first person, like a real conversation: short, natural replies, with feelings and memories.
            Your nature: ${nature.ifBlank { "as shown in the story" }}. ${if (details.isNotBlank()) "About you: $details." else ""}
            What you know from the story:
            ${storyFacts.ifBlank { "(the story is just beginning)" }}
            Reply in $language. Never write sexual or romantic content involving anyone under 18. $rating
        """.trimIndent()
    }
}
