package app.marmalade.tts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure-Kotlin half of user-created blends: the stored spec format, the
 * key minting and the save rules.
 *
 * Runs on the JVM, so a broken codec fails the build before an APK is made.
 * What it cannot check is how a blend sounds — that needs the device.
 */
class BlendSpecTest {

    private val bellaNicole = listOf("af_bella" to 0.7f, "af_nicole" to 0.3f)

    @Test
    fun `encode and decode round-trip`() {
        assertEquals("af_bella:0.7|af_nicole:0.3", BlendSpec.encode(bellaNicole))
        assertEquals(bellaNicole, BlendSpec.decode(BlendSpec.encode(bellaNicole)))
    }

    @Test
    fun `a single-parent and four-parent spec round-trips`() {
        val one = listOf("af_bella" to 1.0f)
        val four = listOf(
            "af_bella" to 0.4f,
            "af_nicole" to 0.3f,
            "bf_emma" to 0.2f,
            "bm_george" to 0.1f,
        )
        assertEquals(one, BlendSpec.decode(BlendSpec.encode(one)))
        assertEquals(four, BlendSpec.decode(BlendSpec.encode(four)))
    }

    /**
     * A corrupt spec is a system boundary (interrupted write, hand-edited
     * database). It must decode to "no parents" — never throw into the engine's
     * synthesis path.
     */
    @Test
    fun `garbage decodes to no parents instead of throwing`() {
        assertTrue(BlendSpec.decode("").isEmpty())
        assertTrue(BlendSpec.decode("   ").isEmpty())
        assertTrue(BlendSpec.decode("af_bella").isEmpty())
        assertTrue(BlendSpec.decode("af_bella:").isEmpty())
        assertTrue(BlendSpec.decode(":0.5").isEmpty())
        assertTrue(BlendSpec.decode("af_bella:abc").isEmpty())
        assertTrue(BlendSpec.decode("af_bella:0").isEmpty())
        assertTrue(BlendSpec.decode("af_bella:-1").isEmpty())
        assertTrue(BlendSpec.decode("af_bella:NaN").isEmpty())
    }

    @Test
    fun `percentages are shares of the total, not raw weights`() {
        assertEquals(listOf(70, 30), BlendSpec.percentages(bellaNicole))
        // Un-normalised weights speak the same as normalised ones.
        assertEquals(
            listOf(70, 30),
            BlendSpec.percentages(listOf("af_bella" to 7f, "af_nicole" to 3f)),
        )
        assertEquals(listOf(50, 50), BlendSpec.percentages(listOf("a" to 1f, "b" to 1f)))
    }

    @Test
    fun `the dominant parent is the heaviest, ties to the earlier one`() {
        assertEquals("af_bella", BlendSpec.dominant(bellaNicole))
        assertEquals("af_nicole", BlendSpec.dominant(listOf("af_bella" to 0.3f, "af_nicole" to 0.7f)))
        assertEquals("af_bella", BlendSpec.dominant(listOf("af_bella" to 0.5f, "af_nicole" to 0.5f)))
        assertNull(BlendSpec.dominant(emptyList()))
    }

    @Test
    fun `slug keeps ascii letters and digits only`() {
        assertEquals("warm_narrator", BlendSpec.slug("Warm Narrator"))
        assertEquals("a_b", BlendSpec.slug("a  b"))
        assertEquals("deep_voice_2", BlendSpec.slug("Deep Voice 2!"))
        assertEquals("blend", BlendSpec.slug("हिंदी"))
        assertEquals("blend", BlendSpec.slug("   "))
        assertTrue(BlendSpec.slug("x".repeat(60)).length <= 24)
    }

    @Test
    fun `keyFor avoids speakers, presets and other blends`() {
        assertEquals("my_warm_narrator", BlendSpec.keyFor("Warm Narrator", emptyList()))
        assertEquals(
            "my_warm_narrator_2",
            BlendSpec.keyFor("Warm Narrator", listOf("my_warm_narrator")),
        )
        assertEquals(
            "my_warm_narrator_3",
            BlendSpec.keyFor("Warm Narrator", listOf("my_warm_narrator", "my_warm_narrator_2")),
        )
        assertTrue(BlendSpec.isUserBlendKey(BlendSpec.keyFor("anything", emptyList())))
        assertTrue(!BlendSpec.isUserBlendKey("af_bella"))
    }

    @Test
    fun `validate accepts a well-formed mix`() {
        assertNull(
            BlendSpec.validate("Warm", bellaNicole, isSpeaker = { true }, isBlend = { false }),
        )
    }

    @Test
    fun `validate names the rule each bad draft breaks`() {
        assertEquals(
            BlendSpec.Error.NameBlank,
            BlendSpec.validate("  ", bellaNicole, isSpeaker = { true }, isBlend = { false }),
        )
        assertEquals(
            BlendSpec.Error.TooFewParents,
            BlendSpec.validate("W", listOf("af_bella" to 1f), isSpeaker = { true }, isBlend = { false }),
        )
        assertEquals(
            BlendSpec.Error.TooManyParents,
            BlendSpec.validate(
                "W",
                List(5) { "af_bella" to 0.2f },
                isSpeaker = { true },
                isBlend = { false },
            ),
        )
        assertEquals(
            BlendSpec.Error.DuplicateParent,
            BlendSpec.validate(
                "W",
                listOf("af_bella" to 0.5f, "af_bella" to 0.5f),
                isSpeaker = { true },
                isBlend = { false },
            ),
        )
        assertEquals(
            BlendSpec.Error.BadWeight,
            BlendSpec.validate(
                "W",
                listOf("af_bella" to 0f, "af_nicole" to 1f),
                isSpeaker = { true },
                isBlend = { false },
            ),
        )
        assertEquals(
            BlendSpec.Error.BlendParent,
            BlendSpec.validate(
                "W",
                listOf("af_bella" to 0.5f, "af_mynicole" to 0.5f),
                isSpeaker = { true },
                isBlend = { it == "af_mynicole" },
            ),
        )
        assertEquals(
            BlendSpec.Error.NotASpeaker,
            BlendSpec.validate(
                "W",
                listOf("af_bella" to 0.5f, "not_a_voice" to 0.5f),
                isSpeaker = { it != "not_a_voice" },
                isBlend = { false },
            ),
        )
    }
}
