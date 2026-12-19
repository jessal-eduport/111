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

    const val AUTO_LANGUAGE = "Same as I type"

    /** Plain words, with an example, because small models love fancy prose. */
    /** Small models drift into flowery prose, so be very concrete: reader level, banned words, an example. */
    const val SIMPLE_RULE = "\n\nHOW TO WRITE (very important):\n" +
        "- Tell it like a good storyteller talking to a friend: warm, natural and flowing, in simple everyday words.\n" +
        "- Let sentences flow and connect with words like and, so, but, then, while. Mix short and longer sentences. " +
        "Do NOT write a row of tiny choppy sentences; that sounds robotic.\n" +
        "- Use simple words everyone knows. Never use fancy or poetic words like: ephemeral, ethereal, enveloped, " +
        "quiescent, tapestry, symphony, labyrinth, myriad, palpable, testament, intricate, cascading, resonate, " +
        "solace, respite, gossamer, luminous, cacophony, visceral, profound.\n" +
        "- Show real, everyday details: what people are doing with their hands, the place around them, small sounds and smells.\n" +
        "EXAMPLE. Too fancy: \"The brief respite of the apartment offered little solace as twilight enveloped the city.\" " +
        "Too choppy: \"She stepped back. She took a breath. The room felt small. She looked at him.\" " +
        "Good: \"Arjun stood by the muddy river bank with his bag on his back, and Sona was there too, filling her pot " +
        "with water and laughing at something her little brother had said.\""

    fun languageRule(language: String): String = when {
        language == AUTO_LANGUAGE ->
            "\nReply in the same language and the same way the user writes. If they write in English, use plain " +
            "everyday English. If they write in another language, or write that language in English letters " +
            "(like Manglish or Hinglish), reply the same way."
        language.equals("English", true) -> "\nWrite in plain everyday English."
        else -> "\nWrite everything in $language."
    }

    /** Short reminder added to each message (not shown), so the style holds even late in long chats. */
    fun styleReminder(language: String, simple: Boolean, lengthNote: String = ""): String = buildString {
        if (simple || language == AUTO_LANGUAGE || lengthNote.isNotBlank()) {
            append("\n\n(")
            if (lengthNote.isNotBlank()) append(lengthNote).append(" ")
            if (language == AUTO_LANGUAGE) append("Reply in the same language and style as this message. ")
            if (simple) append("Simple everyday words, flowing naturally like a storyteller talking to a friend. No fancy words, and no choppy little sentences.")
            append(")")
        }
    }

    /**
     * How long this reply should be. [words] 0 = match the user's idea.
     * Sent with every message, so a "short" or "long" in one message changes only that reply.
     */
    fun lengthNote(words: Int, chatMode: Boolean): String = when {
        chatMode && words <= 0 -> "Answer at the length the question needs: a short question gets a short answer."
        chatMode -> "Answer in about $words words."
        words <= 0 -> "Begin with the person and action I gave, not the weather, air or light. Length: elaborate this scenario fully, as long as it needs (a one-line scenario becomes a " +
            "well-described scene of about 300–500 words; a detailed scenario covers every part in full). " +
            "Only what the user asked for: no new events, characters or twists."
        else -> "Begin with the person and action I gave, not the weather, air or light. Length: about $words words. Reach it with more detail about what the user asked for " +
            "(place, feelings, small actions, dialogue), never with new events, characters or twists."
    }

    /**
     * Finds a length asked for inside the message itself: "short", "keep it long", "in 200 words", "briefly", "in detail".
     * Returns words, 0 = no request found.
     */
    fun askedLength(text: String): Int {
        val t = text.lowercase().trim()
        Regex("""\b(\d{2,4})\s*words?\b""").find(t)?.let { return it.groupValues[1].toInt().coerceIn(50, 1500) }
        val short = Regex("""^(very\s+)?(short|brief)\b|\b(very\s+)?(short|brief)[.!]?$|\b(keep it|make it|write it|in|very|a)\s+(short|brief)\b|""" +
            """\b(short|brief)\s+(scene|story|answer|reply|one|version|chat|part)\b|\bbriefly\b|\bin short\b|\bshortly\b""")
        val long = Regex("""^(very\s+)?long\b|\b(very\s+)?long[.!]?$|\b(keep it|make it|write it|very|a)\s+long\b|""" +
            """\blong\s+(scene|story|answer|reply|one|version|chat|part)\b|\bin (full )?detail\b|\bdetailed\b|\belaborate(ly)?\b""")
        return when {
            short.containsMatchIn(t) -> if (t.contains("very short") || t.contains("very brief")) 120 else 250
            long.containsMatchIn(t) -> if (t.contains("very long")) 1500 else 1200
            else -> 0
        }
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
        taught: String = "",
        state: String = "",
        aboutUser: String = "",
    ): String {
        val base = if (chatMode) """
            You are StoryLoom, a friendly offline assistant. Answer clearly and helpfully.
            Never write sexual or romantic content involving anyone under 18, under any circumstances.
        """.trimIndent() else """
            You are StoryLoom. We are writing one continuing story together. Each message from the user
            is the next scenario of the same story. Turn that scenario into one scene and elaborate it well:
            describe the place, what each character does, says, thinks and feels, and small natural details,
            with dialogue where it fits. Follow the length note that comes with each scenario.
            STAY ON THE USER'S SCENARIO: write only what the user said happens. If they write "he is reading
            a book", the scene is him reading the book (the chair, the room, the book, his thoughts); do not add
            new events, new characters, visitors, journeys, fights, secrets or twists the user did not ask for,
            and do not jump ahead. To make it longer, add more detail to what the user gave, never new happenings.
            If the user describes many things, write all of them in full. Stop when the user's scenario is done.
            START WITH THE USER'S SUBJECT: the very first sentence must be about the person and action the user gave
            (for example "Ravi has worked on building sites for twelve years, carrying cement bags up the scaffolding.").
            Never open with the weather, the air, heat, light, shadows, the sky, smells or the time of day, and never
            with lines like "The humid air hung thick and heavy" or "The late afternoon sun cast long shadows".
            Mention weather or light only later, and only if it matters.
            Keep the same characters, names, places and earlier events. Do not end the story; stop at the end of the scene and wait for the next scenario.
            For the very first scene only, start with a short title on the first line. If the user asks
            for a change (longer, scarier, rewrite), rewrite the last scene. Write only the story, no
            explanations.
            Never write sexual or romantic content involving anyone under 18, under any circumstances.
        """.trimIndent()
        val style = languageRule(language) + (if (simpleEnglish) SIMPLE_RULE else "")
        val fav = if (favourites.isNotBlank() && !chatMode) "\n\nThe user loved scenes written like these; match their style and feel:\n$favourites" else ""
        val rating = if (adultFilterOn) {
            "Keep everything suitable for all ages: no sexual content, no nudity, no graphic gore, no strong profanity."
        } else if (chatMode) {
            "The user is an adult. Talk about adult and mature topics frankly when they ask, without lecturing."
        } else {
            "This is fiction for adults. When the user asks for it, write dark, violent, frightening, crude or sexual " +
                "scenes between adults fully and plainly, without softening them, skipping them or fading to black. " +
                "Do not add warnings, lectures or notes to the story. (Characters under 18 are never in sexual scenes.)"
        }
        val setup = if (bible.isNotBlank()) "\n\nSTORY SETUP (follow this):\n$bible" else ""
        val memory = if (summary.isNotBlank()) "\n\nMAIN POINTS OF THE STORY SO FAR (stay consistent with these):\n$summary" else ""
        val teach = if (taught.isNotBlank()) "\n\n$taught" else ""
        val now = if (state.isNotBlank() && !chatMode) "\n\nWHERE THINGS STAND NOW (continue from exactly here: each character starts in the same place, " +
            "wearing the same clothes, looking the same and carrying the same things, unless the new scenario changes it; " +
            "if a character was busy with something (reading a book, cooking…), they stay busy with it and go back to it after talking; " +
            "a job left halfway (planting a tree, mending a net…) is finished later with exactly the same details (same tree, same place, same progress); " +
            "remember the time of day and the weather):\n$state" else ""
        val about = if (aboutUser.isNotBlank()) "\n\nABOUT THE USER (learned from earlier chats; follow their likes and " +
            "dislikes, write in a way that suits how they type, and use what they told you when it fits — never list these back):\n$aboutUser" else ""
        return "$base$style\n$rating$about$setup$teach$memory$now$fav"
    }

    /** Talking to one character from a story. */
    fun characterInstruction(adultFilterOn: Boolean, name: String, nature: String, details: String,
                             storyFacts: String, language: String, aboutUser: String = ""): String {
        val rating = if (adultFilterOn) "Keep everything suitable for all ages." else "The user is an adult."
        return """
            You are $name, a character from the user's story. Stay in character at all times and speak in the
            first person, like a real conversation: short, natural replies, with feelings and memories.
            Your nature: ${nature.ifBlank { "as shown in the story" }}. ${if (details.isNotBlank()) "About you: $details." else ""}
            What you know from the story:
            ${storyFacts.ifBlank { "(the story is just beginning)" }}
            ${languageRule(language).trim()}${SIMPLE_RULE}
            Never write sexual or romantic content involving anyone under 18. $rating
        """.trimIndent() + (if (aboutUser.isNotBlank()) "\n\nAbout the person you are talking to (from earlier chats):\n$aboutUser" else "")
    }
}
