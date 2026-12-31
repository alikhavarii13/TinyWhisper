package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.asr.AsrCapabilities
import com.example.core.asr.AsrMode
import com.example.core.asr.AsrState
import com.example.core.asr.EngineProfile
import com.example.core.asr.SupportedLanguages
import com.example.core.asr.TextPostProcessor
import com.example.core.data.SnippetRuleEntity
import com.example.core.data.UserPreferences
import com.example.core.system.FloatingBubbleStatus
import com.example.core.system.ImeSetupStatus
import com.example.core.system.ImeStatusChecker
import com.example.core.system.OverlayStatusChecker
import com.example.ui.PlaygroundState
import com.example.ui.components.AcousticWaveformBar
import com.example.ui.components.DictationOrbButton
import com.example.ui.components.StatusPill

@Composable
fun FlowScreen(
    imeStatus: ImeSetupStatus,
    floatingBubbleStatus: FloatingBubbleStatus,
    capabilities: AsrCapabilities,
    asrState: AsrState,
    preferences: UserPreferences,
    playground: PlaygroundState,
    enabledRules: List<SnippetRuleEntity>,
    onRequestMicPermission: () -> Unit,
    onToggleFloatingBubble: () -> Unit,
    onToggleDictation: () -> Unit,
    onTextChange: (String) -> Unit,
    onInsertSnippet: (String) -> Unit,
    onClearPlayground: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showOptionalImeSetup by remember { mutableStateOf(imeStatus.isFullyReady) }
    val isListening = asrState is AsrState.Listening
    val isInitializing = asrState is AsrState.Initializing
    val isProcessing = asrState is AsrState.Processing
    val rmsLevel = (asrState as? AsrState.Listening)?.rmsLevel ?: 0f
    val elapsedMs = (asrState as? AsrState.Listening)?.elapsedMs ?: 0L
    val language = SupportedLanguages.byTag(preferences.selectedLanguageTag)
    val profile = EngineProfile.fromId(preferences.preferredProfileId)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Acoustic Banner
            item {
                HeroBannerCard(
                    imeStatus = imeStatus,
                    floatingBubbleActive = floatingBubbleStatus.isServiceRunning,
                    capabilities = capabilities,
                    languageCode = language.shortCode,
                    profileLabel = profile.label
                )
            }

            // Primary: Wispr Flow-style Floating Voice Icon (keeps your existing keyboard!)
            item {
                FloatingBubbleCard(
                    status = floatingBubbleStatus,
                    onGrantMic = onRequestMicPermission,
                    onAllowOverlay = { OverlayStatusChecker.openOverlayPermissionSettings(context) },
                    onEnableAutoPaste = { OverlayStatusChecker.openAccessibilitySettings(context) },
                    onToggleBubble = onToggleFloatingBubble
                )
            }

            // Secondary / Optional: Full Voice Keyboard (IME)
            item {
                if (imeStatus.isFullyReady) {
                    ReadySystemBar(
                        onSwitchKeyboard = { ImeStatusChecker.showInputMethodPicker(context) }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showOptionalImeSetup = !showOptionalImeSetup }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("toggle_optional_ime_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Keyboard,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Optional: Full WhisperKey keyboard (IME)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (showOptionalImeSetup) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = showOptionalImeSetup) {
                            SetupChecklistCard(
                                status = imeStatus,
                                onGrantMic = onRequestMicPermission,
                                onEnableIme = { ImeStatusChecker.openInputMethodSettings(context) },
                                onSelectIme = { ImeStatusChecker.showInputMethodPicker(context) }
                            )
                        }
                    }
                }
            }

            // Live Dictation Playground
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
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Dictation Playground",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Speak here or tap the field to test WhisperKey IME",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(
                                label = when {
                                    isListening -> "LIVE ${String.format("%.1f", elapsedMs / 1000f)}s"
                                    isProcessing -> "SYNCING"
                                    playground.lastLatencyMs != null -> "${playground.lastLatencyMs}ms"
                                    else -> language.shortCode
                                },
                                accentColor = when {
                                    isListening -> MaterialTheme.colorScheme.tertiary
                                    isProcessing -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                        }

                        // Editable text field — real target for BOTH built-in mic AND WhisperKey IME!
                        OutlinedTextField(
                            value = playground.text,
                            onValueChange = onTextChange,
                            placeholder = {
                                Text(
                                    text = "Tap the mic orb below and start speaking… try saying \"comma\", \"period\", or \"new line\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyLarge,
                            minLines = 4,
                            maxLines = 7,
                            shape = MaterialTheme.shapes.medium,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                focusedContainerColor = MaterialTheme.colorScheme.background,
                                unfocusedContainerColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("playground_text_field")
                        )

                        // Live partial streaming preview while speaking
                        AnimatedVisibility(visible = playground.lastPartial.isNotBlank() || playground.statusNotice != null) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (playground.lastPartial.isNotBlank()) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = playground.lastPartial.ifBlank { playground.statusNotice.orEmpty() },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (playground.lastPartial.isNotBlank()) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        // Quick snippet insertion strip
                        if (enabledRules.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(enabledRules.take(8), key = { it.id }) { rule ->
                                    SuggestionChip(
                                        onClick = { onInsertSnippet(rule.replacement) },
                                        label = {
                                            Text(
                                                text = rule.spokenTrigger,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("quick_snippet_chip_${rule.id}")
                                    )
                                }
                            }
                        }

                        // Waveform & Tactile Orb
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AcousticWaveformBar(
                                rmsLevel = rmsLevel,
                                isListening = isListening,
                                isProcessing = isProcessing || isInitializing
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Word count metric
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.Start
                                ) {
                                    Text(
                                        text = "${TextPostProcessor.countWords(playground.text)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "WORDS",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                DictationOrbButton(
                                    isListening = isListening,
                                    isInitializing = isInitializing,
                                    isProcessing = isProcessing,
                                    onClick = {
                                        if (!imeStatus.hasMicPermission) {
                                            onRequestMicPermission()
                                        } else {
                                            onToggleDictation()
                                        }
                                    }
                                )

                                // Action buttons: Copy / Share / Clear
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (playground.text.isNotBlank()) {
                                                copyToClipboard(context, playground.text)
                                                onShowMessage("Copied to clipboard")
                                            }
                                        },
                                        enabled = playground.text.isNotBlank(),
                                        modifier = Modifier.testTag("playground_copy_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentCopy,
                                            contentDescription = stringResource(R.string.cd_copy_text),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (playground.text.isNotBlank()) {
                                                shareText(context, playground.text)
                                            }
                                        },
                                        enabled = playground.text.isNotBlank(),
                                        modifier = Modifier.testTag("playground_share_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Share,
                                            contentDescription = stringResource(R.string.cd_share_text),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = onClearPlayground,
                                        enabled = playground.text.isNotBlank(),
                                        modifier = Modifier.testTag("playground_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteSweep,
                                            contentDescription = stringResource(R.string.cd_clear_text),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Compact architectural telemetry highlights
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HighlightStatCard(
                        icon = Icons.Outlined.Speed,
                        title = "Low Latency",
                        subtitle = profile.partialWindowHint,
                        modifier = Modifier.weight(1f)
                    )
                    HighlightStatCard(
                        icon = Icons.Outlined.Shield,
                        title = "Local Audio",
                        subtitle = "Offline inference",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun HeroBannerCard(
    imeStatus: ImeSetupStatus,
    floatingBubbleActive: Boolean,
    capabilities: AsrCapabilities,
    languageCode: String,
    profileLabel: String
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_acoustic_hero_1798667787778)
    } else {
        null
    }

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 8.2f)
        ) {
            AsyncImage(
                model = R.drawable.img_acoustic_hero_1798667787778,
                contentDescription = stringResource(R.string.cd_hero_waveform),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Dark legibility gradient scrim on left side so overlaid typography is razor crisp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xEE0C0F14),
                                0.6f to Color(0xB30C0F14),
                                1.0f to Color(0x330C0F14)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modeColor = when (capabilities.activeMode) {
                        AsrMode.TINY_ASR -> Color(0xFF22E3B6)
                        AsrMode.ON_DEVICE -> Color(0xFF22E3B6)
                        AsrMode.OFFLINE_PREFERRED -> Color(0xFFFFB547)
                        AsrMode.UNAVAILABLE -> Color(0xFFFF5A5F)
                    }
                    StatusPill(
                        label = capabilities.activeMode.label.uppercase(),
                        accentColor = modeColor,
                        containerColor = Color(0xCC0C0F14)
                    )
                    StatusPill(
                        label = languageCode,
                        accentColor = Color(0xFFF2F5F9),
                        containerColor = Color(0x99141922)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "WhisperKey",
                        style = MaterialTheme.typography.displaySmall,
                        color = Color(0xFFF2F5F9)
                    )
                    Text(
                        text = when {
                            floatingBubbleActive -> "Floating offline voice icon active over any app · $profileLabel"
                            imeStatus.isFullyReady -> "Offline voice keyboard active across all apps · $profileLabel"
                            else -> "Floating offline voice icon for any app — keep your keyboard."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFB7C3D4),
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingBubbleCard(
    status: FloatingBubbleStatus,
    onGrantMic: () -> Unit,
    onAllowOverlay: () -> Unit,
    onEnableAutoPaste: () -> Unit,
    onToggleBubble: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (status.isServiceRunning) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Floating Voice Icon",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Keep Gboard or Samsung Keyboard — tap the floating mic over any app",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.size(8.dp))
                StatusPill(
                    label = when {
                        status.isServiceRunning -> "ACTIVE"
                        status.canShowBubble -> "READY"
                        else -> "${status.completedSteps}/3"
                    },
                    accentColor = when {
                        status.isServiceRunning -> MaterialTheme.colorScheme.primary
                        status.canShowBubble -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                )
            }

            SetupStepRow(
                icon = Icons.Filled.Mic,
                title = "Microphone Access",
                subtitle = "Local audio capture for TinyASR",
                completed = status.hasMicPermission,
                actionLabel = stringResource(R.string.action_grant_mic),
                testTag = "bubble_step_mic",
                onClick = onGrantMic
            )
            SetupStepRow(
                icon = Icons.Filled.Layers,
                title = "Display Over Other Apps",
                subtitle = "Lets the floating mic stay visible in any app",
                completed = status.hasOverlayPermission,
                actionLabel = stringResource(R.string.action_allow_overlay),
                testTag = "bubble_step_overlay",
                onClick = onAllowOverlay
            )
            SetupStepRow(
                icon = Icons.Outlined.AutoFixHigh,
                title = "Auto-Insert into Text Fields (Optional)",
                subtitle = if (status.isAccessibilityEnabled) {
                    "Inserts text directly where your cursor is"
                } else {
                    "Without this, dictated text is copied to clipboard"
                },
                completed = status.isAccessibilityEnabled,
                actionLabel = stringResource(R.string.action_enable_autopaste),
                testTag = "bubble_step_accessibility",
                onClick = onEnableAutoPaste
            )

            Button(
                onClick = onToggleBubble,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (status.isServiceRunning) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    contentColor = if (status.isServiceRunning) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_floating_bubble_button")
            ) {
                Icon(
                    imageVector = if (status.isServiceRunning) Icons.Filled.CheckCircle else Icons.Filled.Layers,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (status.isServiceRunning) "Hide Floating Icon" else "Show Floating Icon",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun ReadySystemBar(onSwitchKeyboard: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "System keyboard active in every app",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onSwitchKeyboard,
                modifier = Modifier.testTag("switch_ime_button")
            ) {
                Text("Switch")
            }
        }
    }
}

@Composable
private fun SetupChecklistCard(
    status: ImeSetupStatus,
    onGrantMic: () -> Unit,
    onEnableIme: () -> Unit,
    onSelectIme: () -> Unit
) {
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "System Keyboard Setup",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Use WhisperKey inside Messages, Gmail, Notes & browsers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    label = "${status.completedSteps}/3",
                    accentColor = MaterialTheme.colorScheme.secondary
                )
            }

            SetupStepRow(
                icon = Icons.Filled.Mic,
                title = "Grant Microphone Access",
                subtitle = "Required for local audio capture",
                completed = status.hasMicPermission,
                actionLabel = stringResource(R.string.action_grant_mic),
                testTag = "setup_step_mic",
                onClick = onGrantMic
            )
            SetupStepRow(
                icon = Icons.Filled.Settings,
                title = "Enable WhisperKey IME",
                subtitle = "Toggle WhisperKey Voice in Android Settings",
                completed = status.isImeEnabled,
                actionLabel = stringResource(R.string.action_enable_ime),
                testTag = "setup_step_enable",
                onClick = onEnableIme
            )
            SetupStepRow(
                icon = Icons.Filled.Keyboard,
                title = "Select as Active Keyboard",
                subtitle = "Switch input method to start dictating system-wide",
                completed = status.isImeSelected,
                actionLabel = stringResource(R.string.action_select_ime),
                testTag = "setup_step_select",
                onClick = onSelectIme
            )
        }
    }
}

@Composable
private fun SetupStepRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    completed: Boolean,
    actionLabel: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (completed) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (completed) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface
                    )
            ) {
                Icon(
                    imageVector = if (completed) Icons.Filled.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (completed) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!completed) {
                Button(
                    onClick = onClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag(testTag)
                ) {
                    Text(
                        text = if (actionLabel.length > 14) "Open" else actionLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightStatCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

internal fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("WhisperKey", text))
}

internal fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Share dictation"))
    }
}
