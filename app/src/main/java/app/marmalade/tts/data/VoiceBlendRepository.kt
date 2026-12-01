package app.marmalade.tts.data

import app.marmalade.tts.data.db.VoiceAliasDao
import app.marmalade.tts.data.db.VoiceBlend
import app.marmalade.tts.data.db.VoiceBlendDao
import app.marmalade.tts.data.db.VoiceMetaDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/**
 * Thrown (as a [Result] failure) when a draft blend breaks a rule from
 * [BlendSpec.validate]. The editor maps [error] to a string, so the rules stay
 * in one place and the UI never re-implements them.
 */
class BlendRejected(val error: BlendSpec.Error) : Exception(error.name)

/**
 * Read/write access to user-created Kokoro blends.
 *
 * Writes touch exactly one table — `voice_blend`. The picker's `voice_meta`
 * row and the engine's registry entry are both produced by the
 * application-scoped collector watching [all], so there is a single writer for
 * each and no way for the three views of a blend to disagree.
 *
 * Deleting is the interesting case: a blend is a *voice*, so anything may
 * point at it — the default voice selection, an alias, a per-app route. Delete
 * therefore reuses [migrateRetiredVoices], the same path that drops a retired
 * catalog voice: references move to the default voice, and the picker row goes.
 */
@Singleton
class VoiceBlendRepository @Inject constructor(
    private val blends: VoiceBlendDao,
    private val voices: VoiceMetaDao,
    private val aliases: VoiceAliasDao,
    private val settings: SettingsRepository,
) {

    /** Every user-created blend, in picker order. The collector's source. */
    val all: Flow<List<VoiceBlend>> = blends.getAll()

    /**
     * Check a draft against the rules without saving it. Null = saveable.
     * The editor calls this on every slider move so a bad state is visible
     * before Save is tapped.
     */
    suspend fun validate(name: String, parts: List<Pair<String, Float>>): BlendSpec.Error? =
        BlendSpec.validate(
            name = name,
            parts = parts,
            isSpeaker = { key -> KokoroDirectVoiceCatalog.speakerIdFor(key) >= 0 },
            isBlend = { key -> KokoroDirectVoiceCatalog.isBlend(key) },
        )

    /**
     * Save a new blend under a key minted from [name]. Returns that key, which
     * is what the editor needs to switch into edit mode without reloading.
     */
    suspend fun create(name: String, parts: List<Pair<String, Float>>): Result<String> {
        validate(name, parts)?.let { return Result.failure(BlendRejected(it)) }
        val existing = blends.getAllOnce()
        val key = BlendSpec.keyFor(name, takenKeys(existing))
        blends.upsert(
            VoiceBlend(
                voiceKey = key,
                name = name.trim(),
                partsSpec = BlendSpec.encode(parts),
                sortOrder = KokoroDirectVoiceCatalog.nextUserBlendSortOrder(existing.size),
                createdAt = System.currentTimeMillis(),
            ),
        )
        return Result.success(key)
    }

    /**
     * Overwrite an existing blend's name and weights.
     *
     * The key and `sortOrder` are preserved: the key is embedded in every
     * reference to the voice (default selection, aliases, per-app routes), and
     * the sort order is the user's list position — renaming a blend must not
     * move it or unlink it.
     */
    suspend fun update(
        voiceKey: String,
        name: String,
        parts: List<Pair<String, Float>>,
    ): BlendSpec.Error? {
        val existing = blends.findById(voiceKey) ?: return BlendSpec.Error.NotASpeaker
        validate(name, parts)?.let { return it }
        blends.upsert(
            existing.copy(name = name.trim(), partsSpec = BlendSpec.encode(parts)),
        )
        return null
    }

    /** Delete a blend and move every reference to it onto the default voice. */
    suspend fun delete(voiceKey: String) {
        val id = KokoroDirectVoiceCatalog.voiceId(voiceKey)
        migrateRetiredVoices(
            mapOf(id to KokoroDirectVoiceCatalog.DEFAULT_VOICE_ID),
            aliases,
            voices,
            settings,
        )
        blends.deleteById(voiceKey)
    }

    /**
     * Every key a new blend must avoid: the speakers in `voices.bin`, the
     * shipped presets, and the blends already saved. Without the last one,
     * two blends with the same name would overwrite each other instead of
     * becoming `my_name` and `my_name_2`.
     */
    private suspend fun takenKeys(existing: List<VoiceBlend>): Set<String> =
        KokoroDirectVoiceCatalog.voices
            .map { it.id.substringAfter(':') }
            .toSet() +
            KokoroDirectVoiceCatalog.blends.keys +
            existing.map { it.voiceKey }
}
