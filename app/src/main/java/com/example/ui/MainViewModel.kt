package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.asr.AsrCapabilities
import com.example.core.asr.AsrConfig
import com.example.core.asr.AsrState
import android.net.Uri
import com.example.core.asr.EngineBackend
import com.example.core.asr.EngineProfile
import com.example.core.asr.HybridAsrEngine
import com.example.core.asr.PostProcessOptions
import com.example.core.asr.ProcessedOutput
import com.example.core.asr.TextPostProcessor
import com.example.core.asr.tinyasr.LocalTinyAsrModel
import com.example.core.asr.tinyasr.PackDownloadState
import com.example.core.asr.tinyasr.TinyAsrDiagnostics
import com.example.core.asr.tinyasr.TinyAsrModelManager
import com.example.core.asr.tinyasr.TinyAsrPackInfo
import com.example.core.data.RuleCategory
import com.example.core.data.SnippetRuleEntity
import com.example.core.data.ThemeMode
import com.example.core.data.TranscriptEntity
import com.example.core.data.UserPreferences
import com.example.core.data.WhisperKeyRepository
import com.example.core.system.FloatingBubbleStatus
import com.example.core.system.ImeSetupStatus
import com.example.core.system.ImeStatusChecker
import com.example.core.system.OverlayStatusChecker
import com.example.overlay.FloatingBubbleService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistorySummary(
    val totalSessions: Int = 0,
    val totalWords: Int = 0,
    val avgFirstTokenMs: Long? = null
)

data class PlaygroundState(
    val text: String = "",
    val lastPartial: String = "",
    val lastLatencyMs: Long? = null,
    val lastDurationMs: Long? = null,
    val lastAppliedRules: Int = 0,
    val statusNotice: String? = null
)

class MainViewModel(
    application: Application,
    private val repository: WhisperKeyRepository,
    val tinyAsrModelManager: TinyAsrModelManager,
    sharedTinyAsrEngine: com.example.core.asr.tinyasr.TinyAsrEngine
) : AndroidViewModel(application) {

    private val asrEngine = HybridAsrEngine(application, tinyAsrModelManager, sharedTinyAsrEngine)

    val asrState: StateFlow<AsrState> = asrEngine.state
    val capabilities: StateFlow<AsrCapabilities> = asrEngine.capabilities
    val tinyAsrDiagnostics: StateFlow<TinyAsrDiagnostics> = asrEngine.tinyAsrDiagnostics
    val tinyAsrModels: StateFlow<List<LocalTinyAsrModel>> = tinyAsrModelManager.models
    val tinyAsrDownloadStates: StateFlow<Map<String, PackDownloadState>> = tinyAsrModelManager.downloadStates

    private val _modelImportInProgress = MutableStateFlow(false)
    val modelImportInProgress: StateFlow<Boolean> = _modelImportInProgress.asStateFlow()

    val preferences: StateFlow<UserPreferences> = repository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = UserPreferences()
        )

    val rules: StateFlow<List<SnippetRuleEntity>> = repository.rules
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val transcripts: StateFlow<List<TranscriptEntity>> = repository.transcripts
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val historySummary: StateFlow<HistorySummary> = transcripts.combine(
        MutableStateFlow(Unit)
    ) { list, _ ->
        val tokenTimes = list.mapNotNull { it.firstTokenMs }.filter { it > 0L }
        HistorySummary(
            totalSessions = list.size,
            totalWords = list.sumOf { it.wordCount },
            avgFirstTokenMs = if (tokenTimes.isNotEmpty()) tokenTimes.average().toLong() else null
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HistorySummary()
    )

    private val _imeStatus = MutableStateFlow(ImeStatusChecker.check(application))
    val imeStatus: StateFlow<ImeSetupStatus> = _imeStatus.asStateFlow()

    private val _floatingBubbleStatus = MutableStateFlow(
        OverlayStatusChecker.check(application, FloatingBubbleService.isRunning.value)
    )
    val floatingBubbleStatus: StateFlow<FloatingBubbleStatus> = _floatingBubbleStatus.asStateFlow()

    private val _playground = MutableStateFlow(PlaygroundState())
    val playground: StateFlow<PlaygroundState> = _playground.asStateFlow()

    private val _offlineDownloadMessage = MutableStateFlow<String?>(null)
    val offlineDownloadMessage: StateFlow<String?> = _offlineDownloadMessage.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvents = _toastEvents.asSharedFlow()

    private var lastHandledResultTimestamp = 0L
    private var playgroundOwnsSession = false

    init {
        viewModelScope.launch {
            FloatingBubbleService.isRunning.collectLatest { running ->
                _floatingBubbleStatus.value = OverlayStatusChecker.check(getApplication(), running)
            }
        }
        viewModelScope.launch {
            asrEngine.state.collectLatest { state ->
                if (playgroundOwnsSession) {
                    handleAsrStateUpdate(state)
                }
            }
        }
        viewModelScope.launch {
            preferences.collectLatest { prefs ->
                asrEngine.configure(
                    backend = EngineBackend.fromId(prefs.engineBackendId),
                    tinyModelFileName = prefs.selectedTinyAsrModel.ifBlank { null },
                    languageTag = prefs.selectedLanguageTag
                )
            }
        }
    }

    fun refreshSystemStatus() {
        val status = ImeStatusChecker.check(getApplication())
        _imeStatus.value = status
        _floatingBubbleStatus.value = OverlayStatusChecker.check(
            getApplication(),
            FloatingBubbleService.isRunning.value
        )
        asrEngine.refreshCapabilities(preferences.value.selectedLanguageTag)
    }

    fun toggleFloatingBubble() {
        val app = getApplication<Application>()
        val status = OverlayStatusChecker.check(app, FloatingBubbleService.isRunning.value)
        _floatingBubbleStatus.value = status
        if (status.isServiceRunning) {
            FloatingBubbleService.stop(app)
            _toastEvents.tryEmit("Floating voice icon hidden")
            return
        }
        if (!status.hasMicPermission) {
            _toastEvents.tryEmit("Allow microphone access first")
            return
        }
        if (!status.hasOverlayPermission) {
            _toastEvents.tryEmit("Allow \"Display over other apps\" to show the floating icon")
            OverlayStatusChecker.openOverlayPermissionSettings(app)
            return
        }
        FloatingBubbleService.start(app)
        _toastEvents.tryEmit(
            if (status.isAccessibilityEnabled) {
                "Floating mic active — tap it in any app!"
            } else {
                "Floating mic active (copies text; enable Auto-Insert to paste directly)"
            }
        )
    }

    fun updatePlaygroundText(newText: String) {
        _playground.value = _playground.value.copy(text = newText)
    }

    fun clearPlayground() {
        _playground.value = PlaygroundState()
    }

    fun insertSnippetIntoPlayground(replacement: String) {
        val current = _playground.value.text
        val needsSpace = current.isNotEmpty() && !current.last().isWhitespace()
        val updated = if (needsSpace) "$current $replacement" else current + replacement
        _playground.value = _playground.value.copy(text = updated)
    }

    fun toggleDictation() {
        when (asrState.value) {
            is AsrState.Listening, is AsrState.Initializing -> asrEngine.stopListening()
            else -> startDictation()
        }
    }

    fun startDictation() {
        refreshSystemStatus()
        if (!_imeStatus.value.hasMicPermission) {
            _toastEvents.tryEmit("Allow microphone access to start offline dictation")
            return
        }
        playgroundOwnsSession = true
        val prefs = preferences.value
        val config = AsrConfig(
            languageTag = prefs.selectedLanguageTag,
            profile = EngineProfile.fromId(prefs.preferredProfileId),
            preferOffline = true,
            enablePartialResults = true
        )
        asrEngine.startListening(config)
    }

    fun stopDictation() {
        asrEngine.stopListening()
    }

    fun cancelDictation() {
        playgroundOwnsSession = false
        asrEngine.cancel()
        _playground.value = _playground.value.copy(lastPartial = "")
    }

    private fun handleAsrStateUpdate(state: AsrState) {
        val prefs = preferences.value
        val options = PostProcessOptions(
            autoCapitalize = prefs.autoCapitalize,
            removeFillerWords = prefs.removeFillerWords,
            spokenPunctuation = prefs.spokenPunctuation,
            autoSpaceBetweenDictations = prefs.autoSpaceBetweenDictations
        )
        val enabledRules = rules.value.filter { it.isEnabled }

        when (state) {
            is AsrState.Listening -> {
                val processedPartial = if (state.partialText.isNotBlank()) {
                    when (val out = TextPostProcessor.process(state.partialText, options, enabledRules, isFinal = false)) {
                        is ProcessedOutput.Text -> out.value
                        else -> state.partialText
                    }
                } else {
                    ""
                }
                _playground.value = _playground.value.copy(
                    lastPartial = processedPartial,
                    lastLatencyMs = state.firstPartialMs ?: _playground.value.lastLatencyMs,
                    statusNotice = null
                )
            }

            is AsrState.FinalResult -> {
                if (state.timestampMs == lastHandledResultTimestamp) return
                lastHandledResultTimestamp = state.timestampMs
                playgroundOwnsSession = false

                val processed = TextPostProcessor.process(
                    rawText = state.rawText,
                    options = options,
                    rules = enabledRules,
                    isFinal = true
                )

                when (processed) {
                    is ProcessedOutput.Text -> {
                        val current = _playground.value.text
                        val combined = if (processed.value.isEmpty()) {
                            current
                        } else if (current.isEmpty()) {
                            processed.value
                        } else if (prefs.autoSpaceBetweenDictations &&
                            !current.last().isWhitespace() &&
                            processed.value.first().isLetterOrDigit()
                        ) {
                            "$current ${processed.value}"
                        } else {
                            current + processed.value
                        }

                        _playground.value = PlaygroundState(
                            text = combined,
                            lastPartial = "",
                            lastLatencyMs = state.firstPartialMs,
                            lastDurationMs = state.durationMs,
                            lastAppliedRules = processed.appliedRuleCount,
                            statusNotice = if (processed.appliedRuleCount > 0) {
                                "Applied ${processed.appliedRuleCount} custom rule${if (processed.appliedRuleCount == 1) "" else "s"}"
                            } else {
                                null
                            }
                        )

                        if (processed.value.isNotEmpty() && prefs.saveTranscriptHistory) {
                            viewModelScope.launch {
                                repository.saveTranscript(
                                    TranscriptEntity(
                                        rawText = state.rawText,
                                        processedText = processed.value,
                                        durationMs = state.durationMs,
                                        firstTokenMs = state.firstPartialMs,
                                        engineMode = state.mode.label,
                                        languageTag = prefs.selectedLanguageTag,
                                        wordCount = TextPostProcessor.countWords(processed.value),
                                        source = "APP"
                                    )
                                )
                            }
                        }
                    }

                    ProcessedOutput.DeleteLastWord -> {
                        val trimmed = _playground.value.text.trimEnd()
                        val idx = trimmed.lastIndexOf(' ')
                        val updated = if (idx >= 0) trimmed.substring(0, idx) else ""
                        _playground.value = _playground.value.copy(
                            text = updated,
                            lastPartial = "",
                            statusNotice = "Deleted last word"
                        )
                    }

                    ProcessedOutput.ClearField -> {
                        _playground.value = PlaygroundState(statusNotice = "Cleared text")
                    }
                }
            }

            is AsrState.Error -> {
                playgroundOwnsSession = false
                _playground.value = _playground.value.copy(
                    lastPartial = "",
                    statusNotice = state.message
                )
            }

            else -> Unit
        }
    }

    // Snippet & Dictionary CRUD
    fun addRule(trigger: String, replacement: String, category: RuleCategory) {
        if (trigger.isBlank() || replacement.isBlank()) return
        viewModelScope.launch {
            repository.addRule(trigger.trim(), replacement.trim(), category)
            _toastEvents.tryEmit("Saved \"${trigger.trim()}\" rule")
        }
    }

    fun updateRule(rule: SnippetRuleEntity, trigger: String, replacement: String, category: RuleCategory) {
        if (trigger.isBlank() || replacement.isBlank()) return
        viewModelScope.launch {
            repository.updateRule(
                rule.copy(
                    spokenTrigger = trigger.trim(),
                    replacement = replacement.trim(),
                    category = category
                )
            )
            _toastEvents.tryEmit("Updated rule")
        }
    }

    fun toggleRule(rule: SnippetRuleEntity) {
        viewModelScope.launch {
            repository.toggleRule(rule)
        }
    }

    fun deleteRule(id: Long) {
        viewModelScope.launch {
            repository.deleteRule(id)
            _toastEvents.tryEmit("Rule deleted")
        }
    }

    // History CRUD
    fun deleteTranscript(id: Long) {
        viewModelScope.launch {
            repository.deleteTranscript(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            repository.clearAllTranscripts()
            _toastEvents.tryEmit("Offline history cleared")
        }
    }

    // Preferences updates
    fun setAutoCapitalize(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setAutoCapitalize(enabled)
    }

    fun setRemoveFillerWords(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setRemoveFillerWords(enabled)
    }

    fun setSpokenPunctuation(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setSpokenPunctuation(enabled)
    }

    fun setSaveHistory(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setSaveTranscriptHistory(enabled)
    }

    fun setHapticFeedback(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setHapticFeedback(enabled)
    }

    fun setAutoSpace(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setAutoSpace(enabled)
    }

    fun setHoldToTalk(enabled: Boolean) = viewModelScope.launch {
        repository.preferencesRepository.setHoldToTalkMode(enabled)
    }

    fun setLanguage(tag: String) = viewModelScope.launch {
        repository.preferencesRepository.setLanguageTag(tag)
        asrEngine.refreshCapabilities(tag)
    }

    fun setProfile(profile: EngineProfile) = viewModelScope.launch {
        repository.preferencesRepository.setProfileId(profile.id)
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch {
        repository.preferencesRepository.setThemeMode(mode)
    }

    fun setEngineBackend(backend: EngineBackend) = viewModelScope.launch {
        repository.preferencesRepository.setEngineBackendId(backend.id)
    }

    fun selectTinyAsrModel(fileName: String) = viewModelScope.launch {
        repository.preferencesRepository.setSelectedTinyAsrModel(fileName)
        asrEngine.configure(
            backend = EngineBackend.fromId(preferences.value.engineBackendId),
            tinyModelFileName = fileName,
            languageTag = preferences.value.selectedLanguageTag
        )
        _toastEvents.tryEmit("Active TinyASR pack: $fileName")
    }

    fun importTinyAsrModel(uri: Uri) {
        viewModelScope.launch {
            _modelImportInProgress.value = true
            val result = tinyAsrModelManager.importModel(uri)
            _modelImportInProgress.value = false
            result.onSuccess { model ->
                repository.preferencesRepository.setSelectedTinyAsrModel(model.fileName)
                asrEngine.refreshCapabilities(preferences.value.selectedLanguageTag)
                _toastEvents.tryEmit("Imported ${model.fileName} (${model.sizeMegabytes})")
            }.onFailure { err ->
                _toastEvents.tryEmit(err.message ?: "Failed to import TinyASR pack")
            }
        }
    }

    fun deleteTinyAsrModel(fileName: String) = viewModelScope.launch {
        tinyAsrModelManager.deleteModel(fileName)
        if (preferences.value.selectedTinyAsrModel == fileName) {
            val next = tinyAsrModelManager.models.value.firstOrNull()?.fileName.orEmpty()
            repository.preferencesRepository.setSelectedTinyAsrModel(next)
        }
        asrEngine.refreshCapabilities(preferences.value.selectedLanguageTag)
        _toastEvents.tryEmit("Removed $fileName")
    }

    fun downloadTinyAsrPack(pack: TinyAsrPackInfo) {
        if (tinyAsrModelManager.downloadStates.value[pack.id] is PackDownloadState.InProgress) return
        viewModelScope.launch {
            _toastEvents.tryEmit("Downloading ${pack.title} (${pack.approxSize})…")
            val result = tinyAsrModelManager.downloadPack(pack)
            result.onSuccess { model ->
                repository.preferencesRepository.setSelectedTinyAsrModel(model.fileName)
                asrEngine.configure(
                    backend = EngineBackend.fromId(preferences.value.engineBackendId),
                    tinyModelFileName = model.fileName,
                    languageTag = preferences.value.selectedLanguageTag
                )
                _toastEvents.tryEmit("Downloaded & activated ${pack.title}")
            }.onFailure { err ->
                _toastEvents.tryEmit(err.message ?: "Failed to download ${pack.title}")
            }
        }
    }

    fun cancelTinyAsrDownload(packId: String) {
        tinyAsrModelManager.cancelDownload(packId)
        _toastEvents.tryEmit("Download canceled")
    }

    fun dismissTinyAsrDownloadError(packId: String) {
        tinyAsrModelManager.dismissDownloadError(packId)
    }

    fun triggerOfflineDownload() {
        val tag = preferences.value.selectedLanguageTag
        _offlineDownloadMessage.value = "Requesting offline speech model for $tag..."
        asrEngine.triggerOfflineModelDownload(tag) { status ->
            _offlineDownloadMessage.value = status
        }
    }

    override fun onCleared() {
        asrEngine.release()
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val repository: WhisperKeyRepository,
        private val tinyAsrModelManager: TinyAsrModelManager,
        private val sharedTinyAsrEngine: com.example.core.asr.tinyasr.TinyAsrEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(application, repository, tinyAsrModelManager, sharedTinyAsrEngine) as T
        }
    }
}
