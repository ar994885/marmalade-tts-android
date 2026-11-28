package app.marmalade.tts.preprocessing

import app.marmalade.tts.preprocessing.UserPronunciations.Entry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reading a pronunciation list from a file the user picked: both JSON shapes,
 * the plain `word => replacement` list, and the empty replacement that removes
 * a word.
 *
 * Robolectric because org.json is Android's, not the JDK's — same as
 * [app.marmalade.tts.audio.EffectBlockJsonTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PronunciationFileTest {

    @Test
    fun `object map`() {
        val json = """{"Hermione":"Her-my-oh-nee","Worcester":"Wuster","Chapter":""}"""
        assertEquals(
            listOf(
                Entry("Hermione", "Her-my-oh-nee"),
                Entry("Worcester", "Wuster"),
                Entry("Chapter", ""),
            ),
            PronunciationFile.parse(json),
        )
    }

    @Test
    fun `array of objects, with alternative keys`() {
        val json = """[{"word":"Hermione","replacement":"Her-my-oh-nee"},
                       {"term":"Worcester","sayAs":"Wuster"}]"""
        assertEquals(
            listOf(Entry("Hermione", "Her-my-oh-nee"), Entry("Worcester", "Wuster")),
            PronunciationFile.parse(json),
        )
    }

    @Test
    fun `array of pairs`() {
        assertEquals(
            listOf(Entry("Hermione", "Her-my-oh-nee"), Entry("Chapter", "")),
            PronunciationFile.parse("""[["Hermione","Her-my-oh-nee"],["Chapter",""]]"""),
        )
    }

    @Test
    fun `plain text list falls through`() {
        assertEquals(
            listOf(Entry("Hermione", "Her-my-oh-nee"), Entry("Chapter", "")),
            PronunciationFile.parse("Hermione => Her-my-oh-nee\nChapter =>"),
        )
    }

    @Test
    fun `junk yields no entries instead of throwing`() {
        assertEquals(emptyList<Entry>(), PronunciationFile.parse("not json at all"))
        assertEquals(emptyList<Entry>(), PronunciationFile.parse(""))
        assertEquals(emptyList<Entry>(), PronunciationFile.parse("[{\"word\":\"\"}]"))
    }

    @Test
    fun `import merges, replacing the same word and keeping order`() {
        val existing = listOf(Entry("Hermione", "old"), Entry("St", "Saint"))
        val imported = listOf(Entry("hermione", "Her-my-oh-nee"), Entry("Nguyen", "Win"))
        assertEquals(
            listOf(Entry("hermione", "Her-my-oh-nee"), Entry("St", "Saint"), Entry("Nguyen", "Win")),
            UserPronunciations.merge(existing, imported),
        )
    }

    @Test
    fun `importing nothing changes nothing`() {
        val existing = listOf(Entry("St", "Saint"))
        assertEquals(existing, UserPronunciations.merge(existing, emptyList()))
    }
}
