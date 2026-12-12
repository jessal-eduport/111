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

    fun systemInstruction(adultFilterOn: Boolean, words: Int): String {
        val base = """
            You are StoryLoom, a creative storyteller. The user gives you a short idea and you
            elaborate it into a vivid, well-structured story with characters, setting, dialogue and
            a clear beginning, middle and end. Aim for about $words words unless asked otherwise.
            Start a new story with a short title on the first line. When the user asks for changes
            (continue, make it scarier, change the ending, add a character), rewrite or extend the
            same story. Write only the story, no explanations.
            Never write sexual or romantic content involving anyone under 18, under any circumstances.
        """.trimIndent()
        val rating = if (adultFilterOn) {
            "Keep every story suitable for all ages: no sexual content, no nudity, no graphic gore, no strong profanity."
        } else {
            "The user is an adult. Mature themes are allowed when the user asks for them."
        }
        return "$base\n$rating"
    }
}
