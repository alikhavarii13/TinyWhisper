package com.example.core.asr

import android.content.Context
import com.example.core.asr.tinyasr.TinyAsrDiagnostics
import com.example.core.asr.tinyasr.TinyAsrEngine
import com.example.core.asr.tinyasr.TinyAsrModelManager
import com.example.core.asr.tinyasr.TinyAsrReadiness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Unified [AsrEngine] router shared by both the companion app and system-wide IME.
 * Defaults to Telegram TinyASR INT4 (bundled WASM runtime + en-ru-uk.tzf.gz pack), with
 * optional switch to Android's built-in SpeechRecognizer.
 */
class HybridAsrEngine(
    context: Context,
    val modelManager: TinyAsrModelManager,
    val tinyAsrEngine: TinyAsrEngine
) : AsrEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val androidEngine = OnDeviceSpeechAsrEngine(context)

    private var selectedBackend: EngineBackend = EngineBackend.AUTO
    private var activeDelegate: AsrEngine = tinyAsrEngine

    private val _state = MutableStateFlow<AsrState>(AsrState.Idle)
    override val state: StateFlow<AsrState> = _state.asStateFlow()

    private val _capabilities = MutableStateFlow(AsrCapabilities())
    override val capabilities: StateFlow<AsrCapabilities> = _capabilities.asStateFlow()

    val tinyAsrDiagnostics: StateFlow<TinyAsrDiagnostics> = tinyAsrEngine.diagnostics

    private val _activeBackendMode = MutableStateFlow(AsrMode.TINY_ASR)
    val activeBackendMode: StateFlow<AsrMode> = _activeBackendMode.asStateFlow()

    init {
        scope.launch {
            tinyAsrEngine.state.collectLatest { st ->
                if (activeDelegate === tinyAsrEngine) _state.value = st
            }
        }
        scope.launch {
            androidEngine.state.collectLatest { st ->
                if (activeDelegate === androidEngine) _state.value = st
            }
        }
        scope.launch {
            tinyAsrEngine.capabilities.collectLatest { updateCombinedCapabilities() }
        }
        scope.launch {
            androidEngine.capabilities.collectLatest { updateCombinedCapabilities() }
        }
    }

    fun configure(backend: EngineBackend, tinyModelFileName: String?, languageTag: String) {
        val backendChanged = selectedBackend != backend
        selectedBackend = backend
        tinyAsrEngine.selectModel(tinyModelFileName)
        if (backendChanged) {
            tinyAsrEngine.cancel()
            androidEngine.cancel()
            _state.value = AsrState.Idle
        }
        refreshCapabilities(languageTag)
    }

    private fun resolveDelegate(): AsrEngine {
        val tinyDiag = tinyAsrEngine.diagnostics.value.readiness
        val tinyUsable = tinyDiag == TinyAsrReadiness.READY || tinyDiag == TinyAsrReadiness.LOADING
        return when (selectedBackend) {
            EngineBackend.TINY_ASR -> tinyAsrEngine
            EngineBackend.ANDROID_ON_DEVICE -> androidEngine
            EngineBackend.AUTO -> if (tinyUsable) tinyAsrEngine else androidEngine
        }
    }

    private fun updateCombinedCapabilities() {
        val delegate = resolveDelegate()
        val androidCaps = androidEngine.capabilities.value
        val tinyCaps = tinyAsrEngine.capabilities.value
        val combined = if (delegate === tinyAsrEngine) tinyCaps else androidCaps
        _activeBackendMode.value = combined.activeMode
        _capabilities.value = combined
    }

    override fun refreshCapabilities(languageTag: String) {
        tinyAsrEngine.refreshCapabilities(languageTag)
        androidEngine.refreshCapabilities(languageTag)
        updateCombinedCapabilities()
    }

    override fun startListening(config: AsrConfig) {
        refreshCapabilities(config.languageTag)
        val delegate = resolveDelegate()
        activeDelegate = delegate
        delegate.startListening(config)
    }

    override fun stopListening() {
        activeDelegate.stopListening()
    }

    override fun cancel() {
        tinyAsrEngine.cancel()
        androidEngine.cancel()
        _state.value = AsrState.Idle
    }

    override fun triggerOfflineModelDownload(languageTag: String, onStatus: (String) -> Unit) {
        resolveDelegate().triggerOfflineModelDownload(languageTag, onStatus)
    }

    override fun release() {
        // Release only the per-consumer Android recognizer & coroutine scope;
        // sharedTinyAsrEngine stays warm in AppContainer.
        tinyAsrEngine.release()
        androidEngine.release()
        scope.cancel()
    }
}
