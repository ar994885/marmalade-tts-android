package app.marmalade.tts.preprocessing

/**
 * User pronunciations — "say this word like that".
 *
 * A respelling, not IPA: the replacement is ordinary text the engine will
 * phonemize as usual, which is why this works for every engine (Kokoro, Piper,
 * Pocket, the cloud voices) and needs no phoneme knowledge from the user.
 *
 * An **empty replacement removes the word** from speech — handy for running
 * heads, page furniture, or a name that only ever gets in the way.
 *
 * Matching is case-insensitive and whole-word: `St` never touches `Stone`, and
 * because entries are applied longest-first, `Dr Who` wins over `Dr`.
 *
 * Storage is one entry per line, `word => replacement`, so the value is
 * human-readable in DataStore and survives a settings export.
 */
object UserPronunciations {

    data class Entry(val word: String, val replacement: String)

    private const val SEPARATOR = " => "
    private const val ARROW = "=>"

    /**
     * The current entries. Written by the settings collector in
     * [app.marmalade.tts.service.MarmaladeTtsService] and read from the
     * preprocessing path, which runs on the synthesis worker and cannot
     * suspend to read DataStore.
     */
    @Volatile
    var entries: List<Entry> = emptyList()

    /**
     * Parse the stored form; malformed lines are skipped rather than thrown.
     *
     * Accepts both `word => replacement` and the trailing-space-less
     * `word =>` that [format] writes for an empty replacement (and that a user
     * may type by hand) — otherwise an entry that removes a word would not
     * survive a save/load round-trip.
     */
    fun parse(raw: String): List<Entry> =
        raw.lineSequence()
            .mapNotNull { line ->
                val cut = line.indexOf(SEPARATOR)
                if (cut > 0) {
                    val word = line.substring(0, cut).trim()
                    return@mapNotNull if (word.isEmpty()) {
                        null
                    } else {
                        Entry(word, line.substring(cut + SEPARATOR.length).trim())
                    }
                }
                val trimmed = line.trimEnd()
                if (!trimmed.endsWith(ARROW)) return@mapNotNull null
                val word = trimmed.dropLast(ARROW.length).trim()
                if (word.isEmpty()) null else Entry(word, "")
            }
            .toList()

    /**
     * The stored form: one `word => replacement` per line, with no trailing
     * space when the replacement is empty (`Chapter =>`). [parse] accepts both
     * that and a hand-typed `Chapter => `.
     */
    fun format(entries: List<Entry>): String =
        entries.joinToString("\n") { "${it.word}$SEPARATOR${it.replacement}".trimEnd() }

    /**
     * Apply [entries] to [text]. Empty replacements are removed along with the
     * space they leave behind; the caller's whitespace collapse finishes the job.
     */
    fun apply(text: String, entries: List<Entry>): String {
        if (text.isEmpty() || entries.isEmpty()) return text
        var out = text
        for (entry in entries.sortedByDescending { it.word.length }) {
            if (entry.word.isBlank()) continue
            val replacement = entry.replacement
            out = patternFor(entry.word).replace(out) { replacement }
        }
        // A removed word can leave a space before punctuation ("Chapter 1 , the").
        return out.replace(Regex("\\s+([,.;:!?])"), "$1")
    }

    /** Convenience for the preprocessing path. */
    fun apply(text: String): String = apply(text, entries)

    /**
     * Merge [imported] into [existing]: an imported entry replaces the existing
     * one for the same word (case-insensitive), everything else is kept. Returns
     * the merged list, existing order first so the list doesn't jump around
     * after an import.
     */
    fun merge(existing: List<Entry>, imported: List<Entry>): List<Entry> {
        if (imported.isEmpty()) return existing
        val byWord = LinkedHashMap<String, Entry>()
        for (entry in existing) byWord[entry.word.lowercase()] = entry
        for (entry in imported) byWord[entry.word.lowercase()] = entry
        return byWord.values.toList()
    }

    /**
     * Whole-word, case-insensitive. Letters and digits both count as word
     * characters, so `4` in "Chapter 4" is not clipped out of "Chapter 40".
     */
    private fun patternFor(word: String): Regex =
        Regex(
            "(?<![\\p{L}\\p{N}])" + Regex.escape(word) + "(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE,
        )
}
