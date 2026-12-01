package app.marmalade.tts.ui.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.marmalade.tts.audio.SpeechPlayer
import app.marmalade.tts.data.BlendRejected
import app.marmalade.tts.data.BlendSpec
import app.marmalade.tts.data.KokoroDirectVoiceCatalog
import app.marmalade.tts.data.VoiceBlendRepository
import app.marmalade.tts.data.db.VoiceBlend
import app.marmalade.tts.data.db.VoiceMeta
import app.marmalade.tts.data.db.VoiceMetaDao
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// -----------------------------------------------------------------------------
//   BlendEditorViewModel
//     │
//     ├── reads nav arg editKey (SavedStateHandle):
//     │     set   → load that blend, Save writes back to the SAME key
//     │     unset → blank create, Save mints `my_<slug of the name>`
//     │
//     ├── speakers ◄── VoiceMetaDao.getByEngine(kokoro), speakers only
//     ├── savedBlends ◄── VoiceBlendRepository.all  (the "Your blends" list)
//     │
//     └── state: BlendEditorState(name, parents, isEdit, error, preview)
//
//   Preview writes the draft into KokoroDirectVoiceCatalog's draft slot and a
//   throwaway `voice_meta` row, because the synth path resolves a voice's
//   engine and sample rate from that table. Both are removed when the audition
//   ends, so an unsaved blend is never offered in the picker.
// -----------------------------------------------------------------------------

/** One parent row in the editor: a Kokoro speaker and its slider position. */
data class BlendParentDraft(val voiceKey: String, val weight: Float)

/**
 * Editor draft.
 *
 * [parents] is the live mix; its order is the order the sliders appear in and
 * the tie-break for "which parent is dominant". [error] is the rule that
 * blocked the last Save (cleared by the next edit), and [loaded] gates the
 * first frame so the editor never flashes empty parents over a blend that is
 * about to populate.
 */
data class BlendEditorState(
    val name: String = "",
    val parents: List<BlendParentDraft> = emptyList(),
    val isEdit: Boolean = false,
    val loaded: Boolean = false,
    val error: BlendSpec.Error? = null,
    val previewing: Boolean = false,
    val previewError: String? = null,
)

@HiltViewModel
class BlendEditorViewModel @Inject constructor(
    private val repository: VoiceBlendRepository,
    private val voiceDao: VoiceMetaDao,
    private val synthesizer: SpeechPlayer,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** The blend being edited, or null when creating a new one. */
    private val editKey: String? = savedStateHandle[ARG_EDIT_KEY]

    /**
     * The key Save writes to. Starts as [editKey], is cleared when that key no
     * longer exists (deleted from under us), and is set after a successful
     * create — so a second Save in the same session updates the blend it just
     * made instead of creating another one.
     */
    private var currentKey: String? = editKey

    /**
     * The voices a blend may be built from: Kokoro speakers only.
     *
     * Blends are excluded (a blend of a blend would recurse through the
     * registry), and so are retired voices — their `voices.bin` row is still
     * bundled but nothing should speak them.
     */
    val speakers: StateFlow<List<VoiceMeta>> = voiceDao
        .getByEngine(KokoroDirectVoiceCatalog.ENGINE)
        .map { rows -> selectableSpeakers(rows) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** Saved blends, listed under the editor so they can be reopened. */
    val savedBlends: StateFlow<List<VoiceBlend>> = repository.all
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private val _state = MutableStateFlow(BlendEditorState())
    val state: StateFlow<BlendEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val all = selectableSpeakers(voiceDao.getByEngine(KokoroDirectVoiceCatalog.ENGINE).first())
            val editing = editKey?.let { key -> repository.all.first().firstOrNull { it.voiceKey == key } }
            // A stale key means there is nothing to update; the editor falls
            // back to a blank create rather than getting stuck.
            currentKey = if (editing != null) editKey else null
            _state.value = when {
                editing != null -> {
                    val stored = BlendSpec.decode(editing.partsSpec)
                    BlendEditorState(
                        name = editing.name,
                        parents = if (stored.size >= BlendSpec.MIN_PARENTS) {
                            stored.map { BlendParentDraft(it.first, it.second) }
                        } else {
                            defaultParents(all)
                        },
                        isEdit = true,
                        loaded = true,
                    )
                }
                // Stale key (deleted from under us) or a plain create.
                else -> BlendEditorState(parents = defaultParents(all), loaded = true)
            }
        }
    }

    fun onNameChange(value: String) {
        _state.value = _state.value.copy(name = value, error = null)
    }

    /**
     * Add a parent row for [voiceKey], up to [BlendSpec.MAX_PARENTS].
     *
     * The voice is always the one the user picked in the chooser. This used to
     * take the next unused speaker from the top of the list, which silently
     * filled a blend with the first few voices and made everything past them
     * unreachable — the row now only exists once a voice has been chosen.
     */
    fun addParent(voiceKey: String) {
        val current = _state.value
        if (current.parents.size >= BlendSpec.MAX_PARENTS) return
        if (current.parents.any { it.voiceKey == voiceKey }) return
        _state.value = current.copy(
            parents = current.parents + BlendParentDraft(voiceKey, 0.25f),
            error = null,
        )
    }

    /** Remove a parent row; a blend keeps at least [BlendSpec.MIN_PARENTS]. */
    fun removeParent(index: Int) {
        val current = _state.value
        if (current.parents.size <= BlendSpec.MIN_PARENTS) return
        if (index !in current.parents.indices) return
        _state.value = current.copy(
            parents = current.parents.filterIndexed { i, _ -> i != index },
            error = null,
        )
    }

    /**
     * Point row [index] at [voiceKey]. Ignored when another row already holds
     * that speaker — swapping the two silently would be worse than refusing.
     */
    fun setParentVoice(index: Int, voiceKey: String) {
        val current = _state.value
        if (index !in current.parents.indices) return
        if (current.parents.any { it.voiceKey == voiceKey }) return
        _state.value = current.copy(
            parents = current.parents.toMutableList().apply {
                this[index] = this[index].copy(voiceKey = voiceKey)
            },
            error = null,
        )
    }

    fun setWeight(index: Int, weight: Float) {
        val current = _state.value
        if (index !in current.parents.indices) return
        _state.value = current.copy(
            parents = current.parents.toMutableList().apply {
                this[index] = this[index].copy(weight = weight.coerceIn(MIN_WEIGHT, MAX_WEIGHT))
            },
            error = null,
        )
    }

    /**
     * Audition the current mix without saving it.
     *
     * The draft is registered in [KokoroDirectVoiceCatalog] and given a
     * throwaway `voice_meta` row for the length of the call, because the synth
     * path looks a voice's engine and sample rate up in that table. Both are
     * removed in the `finally`, so a cancelled preview leaves nothing behind.
     */
    fun preview(text: String) {
        val current = _state.value
        val parts = current.parents.map { it.voiceKey to it.weight }
        if (parts.isEmpty()) return
        if (_state.value.previewing) {
            synthesizer.cancel()
            _state.value = current.copy(previewing = false)
            return
        }
        _state.value = current.copy(previewing = true, previewError = null)
        viewModelScope.launch {
            try {
                KokoroDirectVoiceCatalog.setDraftBlend(BlendSpec.PREVIEW_KEY, parts)
                voiceDao.upsert(previewRow(parts))
                val result = synthesizer.speak(
                    text,
                    KokoroDirectVoiceCatalog.voiceId(BlendSpec.PREVIEW_KEY),
                )
                _state.value = _state.value.copy(
                    previewing = false,
                    previewError = result.exceptionOrNull()?.message,
                )
            } finally {
                withContext(NonCancellable) {
                    voiceDao.deleteById(KokoroDirectVoiceCatalog.voiceId(BlendSpec.PREVIEW_KEY))
                }
                KokoroDirectVoiceCatalog.clearDraftBlend()
            }
        }
    }

    /**
     * Validate and persist. On success [onSaved] gets the voice key so the
     * caller can move the editor into edit mode (create) or pop (edit).
     */
    fun save(onSaved: (String) -> Unit) {
        val current = _state.value
        val parts = current.parents.map { it.voiceKey to it.weight }
        viewModelScope.launch {
            val key = currentKey
            if (current.isEdit && key != null) {
                val error = repository.update(key, current.name, parts)
                if (error != null) {
                    _state.value = _state.value.copy(error = error)
                    return@launch
                }
                onSaved(key)
            } else {
                repository.create(current.name, parts).fold(
                    onSuccess = { created ->
                        currentKey = created
                        _state.value = _state.value.copy(isEdit = true, error = null)
                        onSaved(created)
                    },
                    onFailure = { failure ->
                        val error = (failure as? BlendRejected)?.error ?: BlendSpec.Error.NameBlank
                        _state.value = _state.value.copy(error = error)
                    },
                )
            }
        }
    }

    /** Delete the blend being edited. Every reference moves to the default voice. */
    fun delete(onDeleted: () -> Unit) {
        val key = currentKey ?: return
        viewModelScope.launch {
            repository.delete(key)
            onDeleted()
        }
    }

    override fun onCleared() {
        super.onCleared()
        KokoroDirectVoiceCatalog.clearDraftBlend()
        synthesizer.cancel()
    }

    /** A picker row for the unsaved draft — see [preview]. */
    private fun previewRow(parts: List<Pair<String, Float>>): VoiceMeta =
        KokoroDirectVoiceCatalog.voiceMetaFor(
            VoiceBlend(
                voiceKey = BlendSpec.PREVIEW_KEY,
                name = _state.value.name.ifBlank { "Preview" },
                partsSpec = BlendSpec.encode(parts),
                sortOrder = Int.MAX_VALUE,
                createdAt = 0L,
            ),
        )

    /** Kokoro speakers a blend may be built from — see [speakers]. */
    private fun selectableSpeakers(rows: List<VoiceMeta>): List<VoiceMeta> = rows
        .filter { row ->
            val key = row.id.substringAfter(':')
            KokoroDirectVoiceCatalog.speakerIdFor(key) >= 0 &&
                row.id !in KokoroDirectVoiceCatalog.retiredVoices
        }
        .sortedWith(compareBy({ it.sortOrder }, { it.displayName.lowercase() }))

    /**
     * The starting mix: the first two speakers, even. Fewer when Kokoro's
     * catalog isn't seeded yet — Save then reports TooFewParents, which is the
     * honest answer.
     */
    private fun defaultParents(speakers: List<VoiceMeta>): List<BlendParentDraft> {
        // Bella and Nicole, the pair the shipped presets are built from, so a
        // new blend opens on something recognisable rather than on whichever
        // two speakers happen to sort first. Falls back to the list order when
        // either is missing.
        val byKey = speakers.associateBy { it.id.substringAfter(':') }
        val preferred = listOf("af_bella", "af_nicole").mapNotNull { byKey[it] }
        val chosen = (preferred + speakers)
            .distinctBy { it.id }
            .take(BlendSpec.MIN_PARENTS)
        return chosen.map { BlendParentDraft(it.id.substringAfter(':'), 0.5f) }
    }

    companion object {
        const val ARG_EDIT_KEY = "editKey"

        /**
         * Slider floor. A zero weight is rejected by [BlendSpec.validate], and
         * a slider that can reach zero would produce a state the user can't
         * save with no explanation.
         */
        const val MIN_WEIGHT = 0.05f
        const val MAX_WEIGHT = 1f
    }
}
