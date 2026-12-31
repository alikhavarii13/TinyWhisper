package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.screens.FlowScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SnippetsScreen
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    FLOW(R.string.nav_flow, Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, "nav_flow"),
    SNIPPETS(R.string.nav_snippets, Icons.Filled.Bookmarks, Icons.Outlined.Bookmarks, "nav_snippets"),
    HISTORY(R.string.nav_history, Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    SETTINGS(R.string.nav_settings, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_settings")
}

@Composable
fun WhisperKeyRoot(
    viewModel: MainViewModel,
    autoRequestMicOnStart: Boolean = false
) {
    var activeTab by remember { mutableStateOf(AppTab.FLOW) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val imeStatus by viewModel.imeStatus.collectAsStateWithLifecycle()
    val floatingBubbleStatus by viewModel.floatingBubbleStatus.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val asrState by viewModel.asrState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val playground by viewModel.playground.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val transcripts by viewModel.transcripts.collectAsStateWithLifecycle()
    val historySummary by viewModel.historySummary.collectAsStateWithLifecycle()
    val offlineDownloadMessage by viewModel.offlineDownloadMessage.collectAsStateWithLifecycle()
    val tinyAsrDiagnostics by viewModel.tinyAsrDiagnostics.collectAsStateWithLifecycle()
    val tinyAsrModels by viewModel.tinyAsrModels.collectAsStateWithLifecycle()
    val tinyAsrDownloadStates by viewModel.tinyAsrDownloadStates.collectAsStateWithLifecycle()
    val modelImportInProgress by viewModel.modelImportInProgress.collectAsStateWithLifecycle()

    val enabledRules = remember(rules) { rules.filter { it.isEnabled } }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus()
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Microphone ready for offline dictation"
                else "Microphone permission denied — enable it to dictate"
            )
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.toggleFloatingBubble()
    }

    // Request mic automatically if launched from the IME permission banner
    LaunchedEffect(autoRequestMicOnStart) {
        if (autoRequestMicOnStart && !imeStatus.hasMicPermission) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Refresh IME enabled/selected state whenever user returns from Android Settings
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Return to primary Flow tab on system back from secondary tabs
    BackHandler(enabled = activeTab != AppTab.FLOW) {
        activeTab = AppTab.FLOW
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        val showMessage: (String) -> Unit = { msg ->
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Spacer(modifier = Modifier.weight(0.25f))
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Crossfade(
                    targetState = activeTab,
                    label = "tab_crossfade",
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    when (tab) {
                        AppTab.FLOW -> FlowScreen(
                            imeStatus = imeStatus,
                            floatingBubbleStatus = floatingBubbleStatus,
                            capabilities = capabilities,
                            asrState = asrState,
                            preferences = preferences,
                            playground = playground,
                            enabledRules = enabledRules,
                            onRequestMicPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onToggleFloatingBubble = {
                                if (!floatingBubbleStatus.isServiceRunning &&
                                    floatingBubbleStatus.canShowBubble &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.toggleFloatingBubble()
                                }
                            },
                            onToggleDictation = viewModel::toggleDictation,
                            onTextChange = viewModel::updatePlaygroundText,
                            onInsertSnippet = viewModel::insertSnippetIntoPlayground,
                            onClearPlayground = viewModel::clearPlayground,
                            onShowMessage = showMessage
                        )

                        AppTab.SNIPPETS -> SnippetsScreen(
                            rules = rules,
                            onAddRule = viewModel::addRule,
                            onUpdateRule = viewModel::updateRule,
                            onToggleRule = viewModel::toggleRule,
                            onDeleteRule = viewModel::deleteRule
                        )

                        AppTab.HISTORY -> HistoryScreen(
                            transcripts = transcripts,
                            summary = historySummary,
                            onDelete = viewModel::deleteTranscript,
                            onClearAll = viewModel::clearAllHistory,
                            onShowMessage = showMessage
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            preferences = preferences,
                            capabilities = capabilities,
                            tinyAsrDiagnostics = tinyAsrDiagnostics,
                            tinyAsrModels = tinyAsrModels,
                            tinyAsrReferencePacks = viewModel.tinyAsrModelManager.referencePacks,
                            tinyAsrDownloadStates = tinyAsrDownloadStates,
                            isImportingModel = modelImportInProgress,
                            offlineDownloadMessage = offlineDownloadMessage,
                            onSelectBackend = viewModel::setEngineBackend,
                            onImportTinyAsrModel = viewModel::importTinyAsrModel,
                            onDownloadTinyAsrPack = viewModel::downloadTinyAsrPack,
                            onCancelTinyAsrDownload = viewModel::cancelTinyAsrDownload,
                            onDismissTinyAsrDownloadError = viewModel::dismissTinyAsrDownloadError,
                            onSelectTinyAsrModel = viewModel::selectTinyAsrModel,
                            onDeleteTinyAsrModel = viewModel::deleteTinyAsrModel,
                            onShowMessage = showMessage,
                            onRefreshCapabilities = viewModel::refreshSystemStatus,
                            onTriggerDownload = viewModel::triggerOfflineDownload,
                            onSelectLanguage = viewModel::setLanguage,
                            onSelectProfile = viewModel::setProfile,
                            onSelectTheme = viewModel::setThemeMode,
                            onToggleAutoCapitalize = viewModel::setAutoCapitalize,
                            onToggleRemoveFillers = viewModel::setRemoveFillerWords,
                            onToggleSpokenPunctuation = viewModel::setSpokenPunctuation,
                            onToggleAutoSpace = viewModel::setAutoSpace,
                            onToggleHoldToTalk = viewModel::setHoldToTalk,
                            onToggleHaptics = viewModel::setHapticFeedback,
                            onToggleSaveHistory = viewModel::setSaveHistory
                        )
                    }
                }
            }
        }
    }
}
