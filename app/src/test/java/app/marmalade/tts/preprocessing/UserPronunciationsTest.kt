package app.marmalade.tts.preprocessing

import app.marmalade.tts.preprocessing.UserPronunciations.Entry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * User pronunciations: whole-word, case-insensitive, longest-first, and an
 * empty replacement removes the word.
 *
 * Pure JVM — no engine, no device — so a broken matcher fails the build rather
 * than shipping a book that reads a word wrong in a hundred places.
 */
class UserPronunciationsTest {

    private fun apply(text: String, vararg pairs: Pair<String, String>): String =
        UserPronunciations.apply(text, pairs.map { Entry(it.first, it.second) })

    @Test
    fun `replaces a whole word only`() {
        // "Stone" must not be touched; the standalone "St" must be.
        assertEquals("Stone and Saint", apply("Stone and St", "St" to "Saint"))
        assertEquals("Saint", apply("St", "St" to "Saint"))
    }

    @Test
    fun `matches case-insensitively`() {
        assertEquals("Wuster", apply("Worcester", "worcester" to "Wuster"))
        assertEquals("Wuster", apply("WORCESTER", "Worcester" to "Wuster"))
    }

    @Test
    fun `longest entry wins`() {
        assertEquals("Mister Who", apply("Dr Who", "Dr" to "Doctor", "Dr Who" to "Mister Who"))
    }

    @Test
    fun `an empty replacement removes the word`() {
        // The trailing space is left for the caller's whitespace collapse, which
        // Preprocessor.apply already runs — see the module note there.
        assertEquals("Chapter ", apply("Chapter 1", "1" to ""))
        assertEquals("The end.", apply("The end.", "x" to ""))
    }

    @Test
    fun `removing a word tidies the space before punctuation`() {
        assertEquals("Well, then.", apply("Well , then.", "," to ","))
    }

    @Test
    fun `digits count as word characters`() {
        // "4" must not clip the "4" out of "40".
        assertEquals("Chapter 40", apply("Chapter 40", "4" to "four"))
        assertEquals("Chapter four", apply("Chapter 4", "4" to "four"))
    }

    @Test
    fun `replacement text is literal, not a regex group`() {
        assertEquals("cost $5", apply("cost X", "X" to "$5"))
    }

    @Test
    fun `parse and format round-trip, keeping empty replacements`() {
        val entries = listOf(Entry("Hermione", "Her-my-oh-nee"), Entry("Chapter", ""))
        val stored = UserPronunciations.format(entries)
        assertEquals("Hermione => Her-my-oh-nee\nChapter =>", stored)
        assertEquals(entries, UserPronunciations.parse(stored))
    }

    @Test
    fun `parse accepts a hand-typed arrow with no trailing space`() {
        // "Chapter =>" is what the stored form holds for an empty replacement;
        // a user may also type it with the space still there.
        assertEquals(listOf(Entry("Chapter", "")), UserPronunciations.parse("Chapter =>"))
        assertEquals(listOf(Entry("Chapter", "")), UserPronunciations.parse("Chapter => "))
    }

    @Test
    fun `parse skips malformed lines`() {
        assertEquals(
            listOf(Entry("Word", "word")),
            UserPronunciations.parse("garbage\nWord => word\n => nope"),
        )
    }

    @Test
    fun `no entries leaves the text alone`() {
        assertEquals("anything at all", UserPronunciations.apply("anything at all", emptyList()))
    }
}
