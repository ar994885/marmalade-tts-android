package app.marmalade.tts.data

import app.marmalade.tts.data.db.VoiceBlend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The catalog's runtime view of user-created blends.
 *
 * The engine asks [KokoroDirectVoiceCatalog] three questions about a voice —
 * is it a blend, what are its weights, and who is its dominant parent — and
 * derives language, espeak voice and gender from that last one. These tests pin
 * those answers for a blend the user made, and pin that the shipped presets
 * still answer the same way they did before the registry existed.
 *
 * The catalog is a singleton with mutable state, so every test resets it.
 */
class UserBlendRegistryTest {

    private val warm = mapOf("af_bella" to 0.7f, "af_nicole" to 0.3f)
    private val crossLanguage = mapOf("af_bella" to 0.3f, "hf_alpha" to 0.7f)

    @After
    fun reset() {
        KokoroDirectVoiceCatalog.setUserBlends(emptyMap())
        KokoroDirectVoiceCatalog.clearDraftBlend()
    }

    @Test
    fun `a saved blend resolves as a blend and never as a speaker`() {
        KokoroDirectVoiceCatalog.setUserBlends(mapOf("my_warm" to warm))

        assertTrue(KokoroDirectVoiceCatalog.isBlend("my_warm"))
        assertEquals(
            listOf("af_bella" to 0.7f, "af_nicole" to 0.3f),
            KokoroDirectVoiceCatalog.blendParts("my_warm"),
        )
        // Must not index voices.bin: there is no `my_warm` row in the bundle.
        assertEquals(-1, KokoroDirectVoiceCatalog.speakerIdFor("my_warm"))
        assertEquals("af_bella", KokoroDirectVoiceCatalog.blendStatsParent("my_warm"))
    }

    /**
     * The user asked for cross-language mixes with the language pinned to the
     * heavier voice. 30/70 English/Hindi must phonemize as Hindi; flip the
     * weights and it must phonemize as English.
     */
    @Test
    fun `language, espeak voice and gender come from the dominant parent`() {
        KokoroDirectVoiceCatalog.setUserBlends(mapOf("my_hindi" to crossLanguage))

        assertEquals("hi-IN", KokoroDirectVoiceCatalog.languageFor("my_hindi"))
        assertEquals("hi", KokoroDirectVoiceCatalog.espeakVoiceFor("my_hindi"))
        assertEquals("female", KokoroDirectVoiceCatalog.genderFor("my_hindi"))

        KokoroDirectVoiceCatalog.setUserBlends(
            mapOf("my_english" to mapOf("af_bella" to 0.7f, "hf_alpha" to 0.3f)),
        )
        assertEquals("en-US", KokoroDirectVoiceCatalog.languageFor("my_english"))
        assertEquals("en-us", KokoroDirectVoiceCatalog.espeakVoiceFor("my_english"))
    }

    @Test
    fun `voiceMetaFor builds a picker row from the stored definition`() {
        KokoroDirectVoiceCatalog.setUserBlends(mapOf("my_warm" to warm))
        val row = KokoroDirectVoiceCatalog.voiceMetaFor(
            VoiceBlend(
                voiceKey = "my_warm",
                name = "Warm Narrator",
                partsSpec = "af_bella:0.7|af_nicole:0.3",
                sortOrder = 61,
                createdAt = 1_000L,
            ),
        )

        assertEquals("kokoro-direct-v1_0:my_warm", row.id)
        assertEquals("Warm Narrator", row.displayName)
        assertEquals("en-US", row.languageCode)
        assertEquals(24_000, row.sampleRate)
        assertEquals("female", row.gender)
        assertEquals(61, row.sortOrder)
    }

    @Test
    fun `user blends sort after every speaker and preset`() {
        val base = KokoroDirectVoiceCatalog.nextUserBlendSortOrder(0)
        assertEquals(base + 1, KokoroDirectVoiceCatalog.nextUserBlendSortOrder(1))
        // Speakers occupy 0..52, so a blend must never claim one of their slots.
        assertTrue(base >= KokoroDirectVoiceCatalog.voices.size)
    }

    @Test
    fun `a draft resolves for an audition and leaves no trace`() {
        // setDraftBlend takes an ordered list (the engine mixes in order); the
        // fixtures above are maps, because setUserBlends takes one.
        KokoroDirectVoiceCatalog.setDraftBlend("my_preview", warm.toList())

        assertTrue(KokoroDirectVoiceCatalog.isBlend("my_preview"))
        assertEquals("af_bella", KokoroDirectVoiceCatalog.blendStatsParent("my_preview"))

        KokoroDirectVoiceCatalog.clearDraftBlend()
        assertFalse(KokoroDirectVoiceCatalog.isBlend("my_preview"))
        assertNull(KokoroDirectVoiceCatalog.blendParts("my_preview"))
    }

    @Test
    fun `clearing the registry drops the user's blends only`() {
        KokoroDirectVoiceCatalog.setUserBlends(mapOf("my_warm" to warm))
        KokoroDirectVoiceCatalog.setUserBlends(emptyMap())

        assertFalse(KokoroDirectVoiceCatalog.isBlend("my_warm"))
        // The shipped presets are untouched by the registry.
        assertTrue(KokoroDirectVoiceCatalog.isBlend("af_mynicole"))
        assertEquals("af_bella", KokoroDirectVoiceCatalog.blendStatsParent("af_mynicole"))
    }

    @Test
    fun `a speaker is still not a blend`() {
        KokoroDirectVoiceCatalog.setUserBlends(mapOf("my_warm" to warm))

        assertFalse(KokoroDirectVoiceCatalog.isBlend("af_bella"))
        assertNull(KokoroDirectVoiceCatalog.blendParts("af_bella"))
        assertEquals("en-US", KokoroDirectVoiceCatalog.languageFor("af_bella"))
    }
}
