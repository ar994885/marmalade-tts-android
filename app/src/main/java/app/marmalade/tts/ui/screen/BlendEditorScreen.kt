package app.marmalade.tts.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.marmalade.tts.R
import app.marmalade.tts.data.BlendSpec
import app.marmalade.tts.data.KokoroDirectVoiceCatalog
import app.marmalade.tts.data.db.VoiceBlend
import app.marmalade.tts.data.db.VoiceMeta
import app.marmalade.tts.ui.components.MarmaladeCard
import app.marmalade.tts.ui.components.marmaladeSliderColors

// -----------------------------------------------------------------------------
//   BlendEditorScreen — build a Kokoro blend (a detail route; AppRoot hides the
//   bottom nav bar while it's open).
//
//   reads:  BlendEditorViewModel.state  ──► name field + one card per parent
//           BlendEditorViewModel.speakers / savedBlends
//   writes: onNameChange / setParentVoice / setWeight / addParent /
//           removeParent / preview / save / delete
//
//   Save (top bar) persists and pops back to the picker, where the new blend is
//   a normal row: tapping it makes it the default voice. "Your blends" at the
//   bottom reopens one for editing, which is also the only way to delete one.
// -----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlendEditorScreen(
    onBack: () -> Unit,
    onEditBlend: (String) -> Unit,
    viewModel: BlendEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val speakers by viewModel.speakers.collectAsStateWithLifecycle()
    val savedBlends by viewModel.savedBlends.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // Which parent row the voice chooser is open for: a row index, or
    // [NEW_PARENT] when the user is adding one. Null = closed.
    var pickingFor by rememberSaveable { mutableStateOf<Int?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isEdit) R.string.blend_title_edit else R.string.blend_title_new,
                        ),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                windowInsets = WindowInsets(0),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.blend_back),
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { viewModel.save(onSaved = { onBack() }) }) {
                        Text(stringResource(R.string.blend_save))
                    }
                },
            )
        },
    ) { innerPadding ->
        if (!state.loaded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val nameError = state.error == BlendSpec.Error.NameBlank
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::onNameChange,
                label = { Text(stringResource(R.string.blend_name)) },
                singleLine = true,
                isError = nameError,
                supportingText = if (nameError) {
                    {
                        Text(
                            stringResource(R.string.blend_name_error),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(R.string.blend_parents),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.blend_parents_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val percentages = BlendSpec.percentages(state.parents.map { it.voiceKey to it.weight })
            state.parents.forEachIndexed { index, parent ->
                ParentCard(
                    voiceKey = parent.voiceKey,
                    weight = parent.weight,
                    percent = percentages.getOrElse(index) { 0 },
                    speakers = speakers,
                    canRemove = state.parents.size > BlendSpec.MIN_PARENTS,
                    onPickVoice = { pickingFor = index },
                    onWeightChange = { weight -> viewModel.setWeight(index, weight) },
                    onRemove = { viewModel.removeParent(index) },
                )
            }

            if (state.parents.size < BlendSpec.MAX_PARENTS) {
                OutlinedButton(
                    onClick = { pickingFor = NEW_PARENT },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.blend_add_parent))
                }
            }

            // Any error other than the name one belongs here, under the mix it
            // is about rather than under the name field.
            val mixError = state.error?.takeIf { it != BlendSpec.Error.NameBlank }
            if (mixError != null) {
                Text(
                    text = stringResource(blendErrorRes(mixError)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(4.dp))

            val previewText = stringResource(R.string.blend_preview_text)
            if (state.previewing) {
                OutlinedButton(
                    onClick = { viewModel.preview(previewText) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.blend_stop)) }
            } else {
                Button(
                    onClick = { viewModel.preview(previewText) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.blend_preview))
                }
            }
            if (state.previewError != null) {
                Text(
                    text = state.previewError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (state.isEdit) {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.blend_delete))
                }
            }

            if (savedBlends.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.blend_saved_blends),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .semantics { heading() },
                )
                for (blend in savedBlends) {
                    SavedBlendRow(blend = blend, onClick = { onEditBlend(blend.voiceKey) })
                }
            }
        }
    }

    val pickTarget = pickingFor
    if (pickTarget != null) {
        VoiceChooserDialog(
            speakers = speakers,
            // The row being changed doesn't count as using its own voice.
            usedKeys = state.parents
                .mapIndexedNotNull { i, parent -> parent.voiceKey.takeIf { i != pickTarget } }
                .toSet(),
            onPick = { key ->
                if (pickTarget == NEW_PARENT) {
                    viewModel.addParent(key)
                } else {
                    viewModel.setParentVoice(pickTarget, key)
                }
                pickingFor = null
            },
            onDismiss = { pickingFor = null },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.blend_delete_title, state.name)) },
            text = { Text(stringResource(R.string.blend_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(onDeleted = onBack)
                    },
                ) { Text(stringResource(R.string.blend_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.blend_cancel))
                }
            },
        )
    }
}

/**
 * One parent of the mix: which speaker, and how heavy. Tapping the speaker name
 * opens the picker dialog; the slider sets the weight and the percentage beside
 * it shows what that weight works out to once the mix is normalised.
 */
@Composable
private fun ParentCard(
    voiceKey: String,
    weight: Float,
    percent: Int,
    speakers: List<VoiceMeta>,
    canRemove: Boolean,
    onPickVoice: () -> Unit,
    onWeightChange: (Float) -> Unit,
    onRemove: () -> Unit,
) {
    val displayName = speakers.firstOrNull { it.id == KokoroDirectVoiceCatalog.voiceId(voiceKey) }
        ?.displayName
        ?: KokoroDirectVoiceCatalog.bareName(voiceKey)

    MarmaladeCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        // Tap or hold both open the chooser — holding is what
                        // people reach for on a "change this" row.
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { onPickVoice() },
                                onLongPress = { onPickVoice() },
                            )
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(R.string.blend_change_voice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove, enabled = canRemove) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.blend_remove_parent, displayName),
                    )
                }
            }

            val weightText = stringResource(R.string.blend_weight_value, percent)
            val weightLabel = stringResource(R.string.blend_weight)
            Row {
                Text(
                    text = weightLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = weightText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = weight,
                onValueChange = onWeightChange,
                valueRange = BlendEditorViewModel.MIN_WEIGHT..BlendEditorViewModel.MAX_WEIGHT,
                colors = marmaladeSliderColors(),
                modifier = Modifier.semantics {
                    contentDescription = weightLabel
                    stateDescription = weightText
                },
            )
        }
    }
}

/** [pickingFor] value meaning "the row does not exist yet". */
private const val NEW_PARENT = -1

/**
 * The Kokoro voice chooser, shared by "Add voice" and by tapping a row.
 *
 * Kokoro offers 52 usable speakers — far past what a dialog can show at once.
 * A [LazyColumn] inside a bounded height is what keeps the rest reachable; a
 * plain scrolling Column in a dialog measures to its content and clips.
 * Voices already in the mix are left out, so picking one is never a no-op.
 */
@Composable
private fun VoiceChooserDialog(
    speakers: List<VoiceMeta>,
    usedKeys: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blend_pick_voice)) },
        text = {
            val available = speakers.filter { it.id.substringAfter(':') !in usedKeys }
            if (available.isEmpty()) {
                Text(stringResource(R.string.blend_no_more_voices))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(items = available, key = { it.id }) { voice ->
                        Text(
                            text = voice.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(voice.id.substringAfter(':')) }
                                .padding(vertical = 14.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.blend_cancel))
            }
        },
    )
}

/** A saved blend in the "Your blends" list; tapping reopens it in the editor. */
@Composable
private fun SavedBlendRow(blend: VoiceBlend, onClick: () -> Unit) {
    val parts = BlendSpec.decode(blend.partsSpec)
    val percentages = BlendSpec.percentages(parts)
    val mix = parts.mapIndexed { index, part ->
        "${KokoroDirectVoiceCatalog.bareName(part.first)} ${percentages.getOrElse(index) { 0 }}%"
    }.joinToString(" · ")

    MarmaladeCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(12.dp),
        ) {
            Text(
                text = blend.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = mix,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The rule a failed Save broke, as a string the editor can show. */
@StringRes
private fun blendErrorRes(error: BlendSpec.Error): Int = when (error) {
    BlendSpec.Error.NameBlank -> R.string.blend_name_error
    BlendSpec.Error.TooFewParents -> R.string.blend_error_too_few
    BlendSpec.Error.TooManyParents -> R.string.blend_error_too_many
    BlendSpec.Error.DuplicateParent -> R.string.blend_error_duplicate
    BlendSpec.Error.NotASpeaker -> R.string.blend_error_not_speaker
    BlendSpec.Error.BlendParent -> R.string.blend_error_blend_parent
    BlendSpec.Error.BadWeight -> R.string.blend_error_bad_weight
}
