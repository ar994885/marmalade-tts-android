package app.marmalade.tts.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A blend the user created in the app: two to four Kokoro speakers mixed at
 * the given weights, under a name they chose.
 *
 * This is the user-owned twin of the hardcoded presets in
 * [app.marmalade.tts.data.KokoroDirectVoiceCatalog.blends]. The engine treats
 * both the same way — a blend is a weighted style row over real speakers — so
 * the only thing this table adds is "which blends exist".
 *
 * @property voiceKey  The engine-side key, `"my_<slug>"` (see
 *                     [app.marmalade.tts.data.BlendSpec.keyFor]). It is the
 *                     part after `:` in the voice id the picker and the
 *                     Android TTS API use, so it must stay stable across
 *                     renames — editing a blend's name keeps its key, which
 *                     keeps every alias and the default-voice selection
 *                     pointing at it.
 * @property name       The label the user typed, shown in the picker.
 * @property partsSpec  Parent weights, encoded by
 *                     [app.marmalade.tts.data.BlendSpec.encode] as
 *                     `"af_bella:0.7|af_nicole:0.3"`. A delimited string
 *                     rather than JSON: the codec is plain Kotlin, so it is
 *                     unit-testable on the JVM (org.json is a stub there).
 * @property sortOrder  Position in the picker's Kokoro list. Blends sort after
 *                     the speakers and the built-in presets; the repository
 *                     assigns it once at creation so a rename can't reorder
 *                     the list.
 * @property createdAt  Epoch ms — tie-break ordering and "newest last".
 */
@Entity(tableName = "voice_blend")
data class VoiceBlend(
    @PrimaryKey val voiceKey: String,
    val name: String,
    val partsSpec: String,
    val sortOrder: Int,
    val createdAt: Long,
)
