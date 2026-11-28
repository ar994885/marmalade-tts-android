package app.marmalade.tts.data

import app.marmalade.tts.engine.kokoro.KokoroDirectEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Blended voices: a blend is offered by the picker, is not a speaker in
 * `voices.bin`, and every one of its parents is.
 *
 * Runs on the JVM, so a broken blend entry fails the build before an APK is
 * made. What it cannot check is how a blend sounds.
 */
class KokoroBlendVoicesTest {

    @Test
    fun `every blend is offered by the catalog`() {
        val offered = KokoroDirectVoiceCatalog.voices.map { it.id.substringAfter(':') }.toSet()
        for (key in KokoroDirectVoiceCatalog.blends.keys) {
            assertTrue("$key is missing from the voice list", key in offered)
        }
    }

    @Test
    fun `a blend is not a speaker row`() {
        for (key in KokoroDirectVoiceCatalog.blends.keys) {
            assertEquals("$key must not index voices.bin", -1, KokoroDirectVoiceCatalog.speakerIdFor(key))
        }
    }

    @Test
    fun `every blend parent is a real speaker`() {
        for ((key, parts) in KokoroDirectVoiceCatalog.blends) {
            assertTrue("$key has no parents", parts.isNotEmpty())
            for (parent in parts.keys) {
                assertTrue(
                    "$key's parent '$parent' is not a speaker",
                    KokoroDirectVoiceCatalog.speakerIdFor(parent) >= 0,
                )
            }
        }
    }

    @Test
    fun `blend weights are positive`() {
        for ((key, parts) in KokoroDirectVoiceCatalog.blends) {
            for ((parent, weight) in parts) {
                assertTrue("$key's weight for $parent must be > 0", weight > 0f)
            }
        }
    }

    @Test
    fun `blendParts returns null for a speaker`() {
        assertNull(KokoroDirectVoiceCatalog.blendParts("af_bella"))
        assertNotNull(KokoroDirectVoiceCatalog.blendParts("af_mynicole"))
    }

    /**
     * The generator statistics are per speaker: if a blend leaked into this list
     * the bundle would be judged incomplete, because no `genstats/af_mynicole.bin`
     * exists. [KokoroDirectEngine.CATALOG_VOICE_KEYS] filters blends out.
     */
    @Test
    fun `genstats keys hold only real speakers`() {
        for (key in KokoroDirectEngine.CATALOG_VOICE_KEYS) {
            assertTrue("$key is a blend and must not need genstats", !KokoroDirectVoiceCatalog.isBlend(key))
            assertTrue("$key has no speaker row", KokoroDirectVoiceCatalog.speakerIdFor(key) >= 0)
        }
    }
}
