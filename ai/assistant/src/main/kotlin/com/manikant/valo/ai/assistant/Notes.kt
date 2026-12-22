package com.manikant.valo.ai.assistant

/**
 * Finds a request to remember something in a chat message (APP_SPEC §6: notes learned in use),
 * without the model: "Remember that 8,000 to Ramesh is rent" saves "8,000 to Ramesh is rent".
 *
 * A message is a note when it starts or ends with one of [cues] ("remember that", "keep in mind";
 * a region pack adds its own, such as a phrase that comes last in its language), optionally after
 * "please". A message ending in a question mark is a question, never a note ("Do you remember my
 * rent?" and "Remember what I spent in May?" are asked as usual), and so is one with no words
 * left once the cue is taken out.
 */
class NoteCommand(cues: List<String> = CORE_CUES) {

    private val leading: List<Regex>
    private val trailing: List<Regex>

    init {
        // Longer cues first, so "remember that" wins over "remember" and "that" isn't kept in the note.
        val phrases = (cues + CORE_CUES).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .sortedByDescending { WORD.findAll(it).count() }
        leading = phrases.map { cue ->
            Regex("""^\s*(?:(?:$POLITE)\s+)?${pattern(cue)}(?![\p{L}\p{M}\p{N}])[\s:,;.\-–—]*(.*)$""", OPTIONS)
        }
        trailing = phrases.map { cue ->
            Regex("""^(.*?)[\s:,;\-–—]*(?<![\p{L}\p{M}\p{N}])(?:(?:$POLITE)\s+)?${pattern(cue)}[\s.!।]*$""", OPTIONS)
        }
    }

    /** The note [message] asks Valo to keep, or null when it is a question or anything else. */
    fun noteIn(message: String): String? {
        val text = message.trim()
        if (text.endsWith('?') || text.endsWith('？')) return null
        val body = leading.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
            ?: trailing.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }
        val note = body?.trim()?.trimEnd(',', ';', ':', '-', '–', '—', '.', '!', '।')?.trim()
        return note?.takeIf { WORD.findAll(it).count() >= MIN_WORDS }
    }

    private fun pattern(cue: String): String = WORD.findAll(cue).joinToString("""[\s,]+""") { Regex.escape(it.value) }

    companion object {
        /** The region-neutral cues, in English. */
        val CORE_CUES: List<String> = listOf(
            "remember that",
            "remember",
            "note that",
            "note",
            "make a note that",
            "make a note",
            "keep in mind that",
            "keep in mind",
            "save a note",
            "save this note",
        )

        /** Fewer words than this is too little to be worth keeping ("remember it"). */
        private const val MIN_WORDS = 2

        private const val POLITE = "please|pls|plz"

        private val OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

        private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
    }
}

/** The user's notes, as they are now, oldest first. `:core:data` reads them from the database. */
fun interface NoteSource {
    suspend fun notes(): List<String>

    companion object {
        val NONE = NoteSource { emptyList() }
    }
}

/**
 * Picks the notes that matter to a question (PROJECT §8 job 2, "relevant user notes"): those that
 * share a word with it, most shared words first, then newest first. Words are runs of letters in
 * any script, without case; numbers, words under [MIN_LETTERS] letters and common question words
 * don't count, so "how much did I spend" picks nothing on its own. A note that shares no word is
 * left out: a small model reads every line it gets as something to use.
 */
object NoteRetrieval {

    /** "Relevant user notes": at most this many per question, to keep the prompt short. */
    const val MAX_NOTES = 3

    fun relevant(question: String, notes: List<String>, max: Int = MAX_NOTES): List<String> {
        val asked = words(question)
        if (asked.isEmpty()) return emptyList()
        return notes.withIndex()
            .map { (index, note) -> Triple(index, note, words(note).count { it in asked }) }
            .filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Int, String, Int>> { it.third }.thenByDescending { it.first })
            .take(max)
            .map { it.second }
    }

    private fun words(text: String): Set<String> = WORD.findAll(text.lowercase())
        .map { it.value }
        .filter { word -> word.length >= MIN_LETTERS && word.none(Char::isDigit) && word !in STOP_WORDS }
        .toSet()

    private const val MIN_LETTERS = 3

    private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")

    private val STOP_WORDS = setOf(
        "the", "and", "for", "how", "much", "many", "did", "does", "what", "when", "where", "which", "who", "why",
        "this", "that", "these", "those", "with", "from", "was", "were", "are", "has", "have", "had", "can", "could",
        "would", "should", "will", "about", "last", "month", "months", "week", "weeks", "year", "years", "today",
        "spend", "spent", "spending", "pay", "paid", "paying", "money", "total", "all", "any", "out", "you", "your",
        "mine", "our", "its", "not", "but", "per", "than", "then", "there", "their", "they", "them", "show", "tell",
    )
}
