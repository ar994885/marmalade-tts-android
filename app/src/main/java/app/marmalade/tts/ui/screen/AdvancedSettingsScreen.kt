package app.marmalade.tts.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.marmalade.tts.R
import app.marmalade.tts.install.EngineCatalog
import app.marmalade.tts.preprocessing.UserPronunciations
import app.marmalade.tts.ui.MarmaladeFilterChip
import app.marmalade.tts.ui.theme.depth
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// -----------------------------------------------------------------------------
// Advanced settings — a leaf detail screen off Settings (nav bar hidden).
//
// Home of the knobs a first-run user shouldn't meet: ONNX thread count,
// the developer-engines toggle, and (debug builds) the benchmark. Moved
// out of the main Settings page 2026-07-27 per Max — the main page keeps
// the everyday choices (appearance, system TTS, keepalive) and one
// "Advanced" row pointing here.
// -----------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedSettingsScreen(
    onBack: () -> Unit,
    /** Null outside debug builds — the Benchmark row is hidden then. */
    onNavigateToBenchmark: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val intraOpThreads by viewModel.intraOpThreads.collectAsStateWithLifecycle()
    val showDeveloperEngines by viewModel.showDeveloperEngines.collectAsStateWithLifecycle()
    val pronunciations by viewModel.pronunciations.collectAsStateWithLifecycle()

    Scaffold(
        // Nested-Scaffold inset handoff — see SpeakScreen for the full note.
        contentWindowInsets = WindowInsets(0),
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(R.string.settings_advanced),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                windowInsets = WindowInsets(0),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            PerformanceSection(
                manualThreads = intraOpThreads,
                autoThreads = viewModel.autoIntraOpThreads,
                onThreadsSelected = viewModel::setIntraOpThreads,
            )

            HorizontalDivider(color = MaterialTheme.depth.line)

            PronunciationsSection(
                entries = pronunciations,
                onAdd = viewModel::addPronunciation,
                onRemove = viewModel::removePronunciation,
                onImport = viewModel::importPronunciations,
            )

            // Nothing for it to reveal in the Play build — see
            // EngineCatalog.developerModeRevealsAnything.
            if (EngineCatalog.developerModeRevealsAnything()) {
                HorizontalDivider(color = MaterialTheme.depth.line)

                DeveloperEnginesSection(
                    checked = showDeveloperEngines,
                    onCheckedChange = viewModel::setShowDeveloperEngines,
                )
            }

            if (onNavigateToBenchmark != null) {
                HorizontalDivider(color = MaterialTheme.depth.line)
                BenchmarkSection(onClick = onNavigateToBenchmark)
            }
        }
    }
}

/**
 * ONNX-Runtime intra-op thread count. Defaults to "Auto" which calls
 * [app.marmalade.tts.perf.CpuClusterDetector] at engine load to size
 * threads to the perf-core cluster — deliberately NOT all cores. The
 * efficiency cores run each op slower than the big cores; ONNX's
 * intra-op parallelism splits one op across the pool and waits for the
 * slowest shard, so adding little cores makes every op finish at
 * little-core speed (and fights the UI/audio threads for them).
 * Manual override is exposed because the autodetect has gaps on exotic
 * CPU topologies (some Samsung chips split the prime core off the perf
 * cluster; some MediaTek chips have three-tier hierarchies).
 *
 * The setting is read on next engine load — current synthesis isn't
 * affected. The helper line documents this.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceSection(
    manualThreads: Int?,
    autoThreads: Int,
    onThreadsSelected: (Int?) -> Unit,
) {
    SectionHeader(stringResource(R.string.settings_performance))

    Text(
        text = stringResource(R.string.settings_onnx_threads),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
    )
    // Auto + a small ladder of common big-cluster sizes covering Tensor
    // G3 (5), Snapdragon 8 Gen2/Pixel 9 (6), Snapdragon 8 Gen3 (8) and
    // a low fallback for thermal-limited devices.
    val autoLabel = stringResource(R.string.settings_threads_auto, autoThreads)
    val options: List<Pair<Int?, String>> = listOf(
        null to autoLabel,
        1 to "1",
        2 to "2",
        4 to "4",
        5 to "5",
        6 to "6",
        8 to "8",
    )
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            MarmaladeFilterChip(
                selected = value == manualThreads,
                onClick = { onThreadsSelected(value) },
                label = { Text(label) },
            )
        }
    }
    Text(
        text = stringResource(R.string.settings_threads_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/**
 * Opt-in toggle for developer-only engines (the Pocket TTS clean-reference
 * build) and unreleased voice packs. Shown in debug and release builds alike
 * so an interested user can reveal them — the default differs (on in debug,
 * off in release), wired through
 * [app.marmalade.tts.data.SettingsRepository.showDeveloperEngines]. Not shown
 * at all in the Play build, where it would reveal nothing.
 */
@Composable
private fun DeveloperEnginesSection(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SectionHeader(stringResource(R.string.settings_developer))

    ListItem(
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
        headlineContent = { Text(stringResource(R.string.settings_show_developer_engines)) },
        supportingContent = {
            Text(text = stringResource(R.string.settings_show_developer_engines_desc))
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.depth.page,
            trailingIconColor = MaterialTheme.depth.faint,
        ),
    )
}

/**
 * Debug-only entry point to the benchmark surface. Only shown when
 * `BuildConfig.DEBUG` (gated by AppRoot passing a non-null lambda).
 * Release builds never render this section.
 */
@Composable
private fun BenchmarkSection(onClick: () -> Unit) {
    SectionHeader(stringResource(R.string.settings_debug))

    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(stringResource(R.string.settings_benchmark)) },
        supportingContent = {
            Text(text = stringResource(R.string.settings_benchmark_desc))
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.depth.page,
            trailingIconColor = MaterialTheme.depth.faint,
        ),
    )
}

// Same local copy LicensesScreen keeps — SectionHeader is file-private
// per screen rather than shared, so screens stay self-contained. Orange in
// both modes: Max kept the orange section titles (#83 lab, C and L).
@Composable
private fun SectionHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .semantics { heading() }
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = 4.dp,
            ),
    )
}

/**
 * Pronunciations — "say this word like that".
 *
 * A respelling, not IPA: the replacement is ordinary text the engine phonemizes
 * as usual, so it works on every engine and needs no phoneme knowledge. An empty
 * "Say as" removes the word from speech, which is how running heads and page
 * furniture get dropped from a read-aloud book.
 *
 * Matching is whole-word and case-insensitive; the list is applied longest-first,
 * so "Dr Who" beats "Dr". See
 * [app.marmalade.tts.preprocessing.UserPronunciations].
 */
@Composable
private fun PronunciationsSection(
    entries: List<UserPronunciations.Entry>,
    onAdd: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    onImport: suspend (String) -> Int,
) {
    SectionHeader("Pronunciations")

    Text(
        text = "Type a word, then how it should sound — " +
            "\"Hermione\" → \"Her-my-oh-nee\". Leave the second box empty to drop " +
            "the word from speech.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )

    var word by remember { mutableStateOf("") }
    var sayAs by remember { mutableStateOf("") }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = word,
            onValueChange = { word = it },
            label = { Text("Word") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = sayAs,
            onValueChange = { sayAs = it },
            label = { Text("Say as") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // JSON (either shape) or a plain `word => replacement` list — see
    // PronunciationFile. OpenDocument so any provider works, and the file is
    // only ever read.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                val imported = if (text == null) -1 else onImport(text)
                Toast.makeText(
                    context,
                    when {
                        imported < 0 -> "Could not read that file"
                        imported == 0 -> "No entries found in that file"
                        else -> "Imported $imported"
                    },
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(
            onClick = {
                onAdd(word, sayAs)
                word = ""
                sayAs = ""
            },
            enabled = word.isNotBlank(),
        ) {
            Text("Add")
        }
        TextButton(
            onClick = { picker.launch(arrayOf("application/json", "text/plain")) },
        ) {
            Text("Import from file")
        }
    }

    if (entries.isEmpty()) {
        Text(
            text = "No entries yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }

    entries.forEach { entry ->
        ListItem(
            headlineContent = { Text(entry.word) },
            supportingContent = {
                Text(if (entry.replacement.isEmpty()) "removed from speech" else entry.replacement)
            },
            trailingContent = {
                IconButton(onClick = { onRemove(entry.word) }) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Remove ${entry.word}",
                    )
                }
            },
        )
    }
}
