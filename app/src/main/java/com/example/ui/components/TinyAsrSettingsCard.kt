package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.asr.EngineBackend
import com.example.core.asr.tinyasr.DownloadPhase
import com.example.core.asr.tinyasr.LocalTinyAsrModel
import com.example.core.asr.tinyasr.PackDownloadState
import com.example.core.asr.tinyasr.TinyAsrDiagnostics
import com.example.core.asr.tinyasr.TinyAsrPackInfo
import com.example.core.asr.tinyasr.TinyAsrReadiness

@Composable
fun TinyAsrSettingsCard(
    selectedBackend: EngineBackend,
    diagnostics: TinyAsrDiagnostics,
    models: List<LocalTinyAsrModel>,
    selectedModelName: String,
    referencePacks: List<TinyAsrPackInfo>,
    downloadStates: Map<String, PackDownloadState>,
    isImporting: Boolean,
    onSelectBackend: (EngineBackend) -> Unit,
    onImportModelUri: (Uri) -> Unit,
    onDownloadPack: (TinyAsrPackInfo) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDismissDownloadError: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAllPacks by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportModelUri(uri)
        }
    }

    val installedNames = remember(models) { models.map { it.fileName.lowercase() }.toSet() }

    val filteredPacks = remember(referencePacks, searchQuery, showAllPacks, downloadStates) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) {
            referencePacks
        } else {
            referencePacks.filter { pack ->
                pack.title.lowercase().contains(q) ||
                    pack.languages.lowercase().contains(q) ||
                    pack.id.lowercase().contains(q)
            }
        }
        if (showAllPacks || q.isNotEmpty()) {
            matched
        } else {
            // Keep any active/failed downloads visible plus the top 6 popular packs
            val active = matched.filter { downloadStates.containsKey(it.id) }
            val popular = matched.filterNot { downloadStates.containsKey(it.id) }.take((6 - active.size).coerceAtLeast(3))
            active + popular
        }
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Telegram TinyASR (INT4)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                StatusPill(
                    label = when (diagnostics.readiness) {
                        TinyAsrReadiness.READY -> "READY"
                        TinyAsrReadiness.LOADING -> "LOADING"
                        TinyAsrReadiness.MODEL_MISSING -> "NO PACK"
                        TinyAsrReadiness.NATIVE_LIB_MISSING -> "WASM"
                        TinyAsrReadiness.LOAD_ERROR -> "ERROR"
                    },
                    accentColor = when (diagnostics.readiness) {
                        TinyAsrReadiness.READY -> MaterialTheme.colorScheme.primary
                        TinyAsrReadiness.LOADING -> MaterialTheme.colorScheme.secondary
                        TinyAsrReadiness.LOAD_ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.secondary
                    }
                )
            }

            // Engine backend selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Active Recognition Backend",
                    style = MaterialTheme.typography.titleSmall
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EngineBackend.entries) { backend ->
                        FilterChip(
                            selected = backend == selectedBackend,
                            onClick = { onSelectBackend(backend) },
                            label = { Text(backend.label) },
                            modifier = Modifier.testTag("backend_chip_${backend.id.lowercase()}")
                        )
                    }
                }
                Text(
                    text = selectedBackend.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Real runtime checks
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PrerequisiteRow(
                        label = "TinyASR Runtime",
                        detail = diagnostics.runtimeVersion ?: "Preparing WASM SIMD128 runtime...",
                        ok = diagnostics.wasmRuntimeReady || diagnostics.nativeLibraryLoaded
                    )
                    PrerequisiteRow(
                        label = "Silero VAD + INT4 Model Pack",
                        detail = diagnostics.message,
                        ok = models.isNotEmpty()
                    )
                }
            }

            // Installed model packs list
            if (models.isNotEmpty()) {
                Text(
                    text = "Installed Offline Packs (${models.size})",
                    style = MaterialTheme.typography.titleSmall
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    models.forEach { model ->
                        val isActive = selectedModelName == model.fileName ||
                            (selectedModelName.isBlank() && models.first().fileName == model.fileName)
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectModel(model.fileName) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isActive,
                                    onClick = { onSelectModel(model.fileName) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.displayTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${model.sizeMegabytes} · ${model.supportedLangCodes.joinToString(", ").uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (model.isBundled) {
                                    StatusPill(
                                        label = "BUILT-IN",
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 6.dp)
                                    )
                                } else {
                                    IconButton(
                                        onClick = { onDeleteModel(model.fileName) },
                                        modifier = Modifier.testTag("delete_model_${model.fileName}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_delete_item),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Direct In-App Language Pack Downloads
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download Language Packs",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Official INT4 models fetched directly from Hugging Face",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { openDocLauncher.launch(arrayOf("*/*")) },
                        enabled = !isImporting,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("import_tinyasr_model_button")
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (isImporting) "Importing" else "Local file",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search language (e.g. Persian, Arabic, French)…") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.cd_search),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("clear_pack_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tinyasr_pack_search_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredPacks.forEach { pack ->
                        val isInstalled = installedNames.contains(pack.localFileName.lowercase())
                        val dlState = downloadStates[pack.id]
                        val isActive = selectedModelName.equals(pack.localFileName, ignoreCase = true)

                        DownloadablePackRow(
                            pack = pack,
                            isInstalled = isInstalled,
                            isActive = isActive,
                            downloadState = dlState,
                            onDownload = { onDownloadPack(pack) },
                            onCancel = { onCancelDownload(pack.id) },
                            onDismissError = { onDismissDownloadError(pack.id) },
                            onSelect = { onSelectModel(pack.localFileName) },
                            onDelete = { onDeleteModel(pack.localFileName) }
                        )
                    }
                }

                if (filteredPacks.isEmpty()) {
                    Text(
                        text = "No packs match \"$searchQuery\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                if (searchQuery.isBlank() && referencePacks.size > 6) {
                    TextButton(
                        onClick = { showAllPacks = !showAllPacks },
                        modifier = Modifier
                            .align(Alignment.Start)
                            .testTag("toggle_all_packs_button")
                    ) {
                        Text(
                            if (showAllPacks) "Show fewer packs"
                            else "Show all ${referencePacks.size} downloadable packs"
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Icon(
                            imageVector = if (showAllPacks) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = "Apache 2.0 · Official TinyASR models by Telegram (dkaraush/tinyasr). Only data weights are downloaded — recognition runs 100% locally offline.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DownloadablePackRow(
    pack: TinyAsrPackInfo,
    isInstalled: Boolean,
    isActive: Boolean,
    downloadState: PackDownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDismissError: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pack.languages} · ${pack.approxSize} download",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when {
                    downloadState is PackDownloadState.InProgress -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_pack_${pack.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_cancel_download),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    isInstalled -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (isActive) {
                                StatusPill(
                                    label = "ACTIVE",
                                    accentColor = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                TextButton(
                                    onClick = onSelect,
                                    modifier = Modifier.testTag("use_pack_${pack.id}")
                                ) {
                                    Text("Use")
                                }
                            }
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier.testTag("remove_pack_${pack.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    downloadState is PackDownloadState.Failed -> {
                        Button(
                            onClick = onDownload,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("retry_pack_${pack.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Retry", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    else -> {
                        Button(
                            onClick = onDownload,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("download_pack_${pack.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = stringResource(R.string.cd_download_pack),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Get", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = downloadState is PackDownloadState.InProgress) {
                val progress = downloadState as? PackDownloadState.InProgress
                if (progress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (progress.phase == DownloadPhase.EXTRACTING) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Extracting & verifying TZF model…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val doneMb = String.format("%.1f", progress.downloadedBytes / (1024f * 1024f))
                            val totalMb = String.format("%.1f", progress.totalBytes / (1024f * 1024f))
                            val pct = (progress.fraction * 100).toInt()
                            Text(
                                text = "Downloading $doneMb / $totalMb MB ($pct%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = downloadState is PackDownloadState.Failed) {
                val failure = downloadState as? PackDownloadState.Failed
                if (failure != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = failure.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissError) {
                            Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrerequisiteRow(label: String, detail: String, ok: Boolean) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
