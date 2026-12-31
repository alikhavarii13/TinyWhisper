package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Architecture
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import android.net.Uri
import com.example.core.asr.AsrCapabilities
import com.example.core.asr.AsrMode
import com.example.core.asr.EngineBackend
import com.example.core.asr.EngineProfile
import com.example.core.asr.OfflinePackStatus
import com.example.core.asr.SupportedLanguages
import com.example.core.asr.WhisperBridgeContract
import com.example.core.asr.tinyasr.LocalTinyAsrModel
import com.example.core.asr.tinyasr.PackDownloadState
import com.example.core.asr.tinyasr.TinyAsrDiagnostics
import com.example.core.asr.tinyasr.TinyAsrPackInfo
import com.example.core.data.ThemeMode
import com.example.core.data.UserPreferences
import com.example.core.system.ImeStatusChecker
import com.example.ui.components.StatusPill
import com.example.ui.components.TinyAsrSettingsCard

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    capabilities: AsrCapabilities,
    tinyAsrDiagnostics: TinyAsrDiagnostics,
    tinyAsrModels: List<LocalTinyAsrModel>,
    tinyAsrReferencePacks: List<TinyAsrPackInfo>,
    tinyAsrDownloadStates: Map<String, PackDownloadState>,
    isImportingModel: Boolean,
    offlineDownloadMessage: String?,
    onSelectBackend: (EngineBackend) -> Unit,
    onImportTinyAsrModel: (Uri) -> Unit,
    onDownloadTinyAsrPack: (TinyAsrPackInfo) -> Unit,
    onCancelTinyAsrDownload: (String) -> Unit,
    onDismissTinyAsrDownloadError: (String) -> Unit,
    onSelectTinyAsrModel: (String) -> Unit,
    onDeleteTinyAsrModel: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onRefreshCapabilities: () -> Unit,
    onTriggerDownload: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectProfile: (EngineProfile) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onToggleAutoCapitalize: (Boolean) -> Unit,
    onToggleRemoveFillers: (Boolean) -> Unit,
    onToggleSpokenPunctuation: (Boolean) -> Unit,
    onToggleAutoSpace: (Boolean) -> Unit,
    onToggleHoldToTalk: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleSaveHistory: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showLanguageDialog by remember { mutableStateOf(false) }
    val selectedLang = SupportedLanguages.byTag(preferences.selectedLanguageTag)
    val selectedProfile = EngineProfile.fromId(preferences.preferredProfileId)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Engine & Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Tune offline recognition latency, dictation behavior, and theme.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Telegram TinyASR Engine & Model Pack Manager
            item {
                TinyAsrSettingsCard(
                    selectedBackend = EngineBackend.fromId(preferences.engineBackendId),
                    diagnostics = tinyAsrDiagnostics,
                    models = tinyAsrModels,
                    selectedModelName = preferences.selectedTinyAsrModel,
                    referencePacks = tinyAsrReferencePacks,
                    downloadStates = tinyAsrDownloadStates,
                    isImporting = isImportingModel,
                    onSelectBackend = onSelectBackend,
                    onImportModelUri = onImportTinyAsrModel,
                    onDownloadPack = onDownloadTinyAsrPack,
                    onCancelDownload = onCancelTinyAsrDownload,
                    onDismissDownloadError = onDismissTinyAsrDownloadError,
                    onSelectModel = onSelectTinyAsrModel,
                    onDeleteModel = onDeleteTinyAsrModel
                )
            }

            // Real Engine Diagnostics Card
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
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
                                    imageVector = Icons.Outlined.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "On-Device ASR Diagnostics",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            IconButton(
                                onClick = onRefreshCapabilities,
                                modifier = Modifier.testTag("refresh_capabilities_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Refresh engine status",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                label = capabilities.activeMode.label.uppercase(),
                                accentColor = when (capabilities.activeMode) {
                                    AsrMode.TINY_ASR -> MaterialTheme.colorScheme.primary
                                    AsrMode.ON_DEVICE -> MaterialTheme.colorScheme.primary
                                    AsrMode.OFFLINE_PREFERRED -> MaterialTheme.colorScheme.secondary
                                    AsrMode.UNAVAILABLE -> MaterialTheme.colorScheme.error
                                }
                            )
                            StatusPill(
                                label = "API ${capabilities.apiLevel}",
                                accentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = capabilities.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (offlineDownloadMessage != null) {
                            Text(
                                text = offlineDownloadMessage,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (capabilities.packStatus == OfflinePackStatus.AVAILABLE_TO_DOWNLOAD ||
                                capabilities.packStatus == OfflinePackStatus.UNKNOWN
                            ) {
                                Button(
                                    onClick = onTriggerDownload,
                                    modifier = Modifier.testTag("download_pack_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Offline Pack")
                                }
                            }
                            OutlinedButton(
                                onClick = { ImeStatusChecker.openVoiceInputSettings(context) },
                                modifier = Modifier.testTag("open_voice_settings_button")
                            ) {
                                Text("System Voice")
                            }
                        }
                    }
                }
            }

            // Language & Latency Profile
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLanguageDialog = true }
                                .padding(16.dp)
                                .testTag("language_selector_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Recognition Language", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${selectedLang.label} (${selectedLang.tag})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Latency Profile", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = selectedProfile.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(EngineProfile.entries) { profile ->
                                    FilterChip(
                                        selected = profile == selectedProfile,
                                        onClick = { onSelectProfile(profile) },
                                        label = { Text(profile.label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Dictation & Post-Processing Toggles
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsToggleRow(
                            title = "Hold-to-Talk in IME",
                            subtitle = "Press and hold the orb to record; release to commit",
                            checked = preferences.holdToTalkMode,
                            onCheckedChange = onToggleHoldToTalk
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Spoken Punctuation",
                            subtitle = "Converts \"comma\", \"period\", \"new line\" automatically",
                            checked = preferences.spokenPunctuation,
                            onCheckedChange = onToggleSpokenPunctuation
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Remove Filler Words",
                            subtitle = "Strips \"um\", \"uh\", \"er\" in local post-processing",
                            checked = preferences.removeFillerWords,
                            onCheckedChange = onToggleRemoveFillers
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Auto-Capitalize",
                            subtitle = "Capitalizes sentence starts and standalone \"I\"",
                            checked = preferences.autoCapitalize,
                            onCheckedChange = onToggleAutoCapitalize
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Auto-Space Between Utterances",
                            subtitle = "Prepends a space when dictating after existing words",
                            checked = preferences.autoSpaceBetweenDictations,
                            onCheckedChange = onToggleAutoSpace
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Haptic Key Feedback",
                            subtitle = "Subtle tactile click on orb and IME key taps",
                            checked = preferences.hapticFeedback,
                            onCheckedChange = onToggleHaptics
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsToggleRow(
                            title = "Save Local History",
                            subtitle = "Disable for ephemeral zero-trace dictation",
                            checked = preferences.saveTranscriptHistory,
                            onCheckedChange = onToggleSaveHistory
                        )
                    }
                }
            }

            // Theme selector
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Appearance", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.themeMode == mode,
                                    onClick = { onSelectTheme(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Privacy & Cross-Platform Bridge Info
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Offline Privacy Guarantee", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            text = "Audio capture, TinyASR inference, dictionary expansion, and history stay strictly on this device. Network access is used solely when you tap Get to download official TinyASR .tzf.gz language packs from Hugging Face.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Architecture, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text("Portable ASR Bridge Contract", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            text = "Built natively in Kotlin & Jetpack Compose for instant Android IME cold-start. The ASR core exposes a decoupled AsrEngine contract ready for cross-platform Flutter MethodChannel/EventChannel embedding:\n• ${WhisperBridgeContract.METHOD_CHANNEL}\n• ${WhisperBridgeContract.EVENT_CHANNEL}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text("Select Language") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(SupportedLanguages.all) { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectLanguage(lang.tag)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = lang.tag == preferences.selectedLanguageTag,
                                onClick = {
                                    onSelectLanguage(lang.tag)
                                    showLanguageDialog = false
                                }
                            )
                            Column {
                                Text(lang.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    lang.tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
