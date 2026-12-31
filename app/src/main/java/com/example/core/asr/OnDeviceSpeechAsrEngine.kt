package com.example.core.asr

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Low-latency local Android SpeechRecognizer engine implementing the portable [AsrEngine] contract.
 * Prefers true on-device recognition on Android 12+ (`createOnDeviceSpeechRecognizer`) with
 * `EXTRA_PREFER_OFFLINE = true` fallback for older devices.
 */
class OnDeviceSpeechAsrEngine(context: Context) : AsrEngine {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow<AsrState>(AsrState.Idle)
    override val state: StateFlow<AsrState> = _state.asStateFlow()

    private val _capabilities = MutableStateFlow(AsrCapabilities(apiLevel = Build.VERSION.SDK_INT))
    override val capabilities: StateFlow<AsrCapabilities> = _capabilities.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var sessionStartMs: Long = 0L
    private var firstPartialMs: Long? = null
    private var lastPartialText: String = ""
    private var activeMode: AsrMode = AsrMode.OFFLINE_PREFERRED
    private var activeConfig: AsrConfig = AsrConfig()

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            sessionStartMs = SystemClock.elapsedRealtime()
            firstPartialMs = null
            lastPartialText = ""
            _state.value = AsrState.Listening(
                rmsLevel = 0f,
                partialText = "",
                elapsedMs = 0L,
                firstPartialMs = null,
                mode = activeMode
            )
        }

        override fun onBeginningOfSpeech() {
            // Keep listening state live
        }

        override fun onRmsChanged(rmsdB: Float) {
            val current = _state.value
            if (current is AsrState.Listening) {
                // Normalize SpeechRecognizer dB range (~-2..10 dB) into smooth 0f..1f energy level
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                val elapsed = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L
                _state.value = current.copy(rmsLevel = normalized, elapsedMs = elapsed)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.value = AsrState.Processing
        }

        override fun onError(error: Int) {
            val elapsed = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L
            // If user stopped speaking cleanly after a valid partial result, promote partial to final
            if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                lastPartialText.isNotBlank()
            ) {
                _state.value = AsrState.FinalResult(
                    rawText = lastPartialText,
                    durationMs = elapsed,
                    firstPartialMs = firstPartialMs,
                    mode = activeMode
                )
                return
            }

            val message = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Microphone audio capture failed. Check other apps using the mic."
                SpeechRecognizer.ERROR_CLIENT -> "Dictation session stopped."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice dictation."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Offline speech pack isn't ready for this language. Download it in Settings."
                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch any speech. Speak closer to the mic and try again."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech engine is busy. Wait a moment and retry."
                SpeechRecognizer.ERROR_SERVER -> "On-device speech service returned an error. Try restarting dictation."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out with no speech detected."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Selected language isn't supported by the local recognizer."
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Offline model for this language isn't downloaded yet."
                else -> "Recognition error ($error). Tap mic to try again."
            }

            val recoverable = error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
            _state.value = AsrState.Error(code = error, message = message, recoverable = recoverable)
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty().ifEmpty { lastPartialText }
            val elapsed = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L

            if (best.isBlank()) {
                _state.value = AsrState.Error(
                    code = SpeechRecognizer.ERROR_NO_MATCH,
                    message = "No speech captured. Tap the mic and speak naturally.",
                    recoverable = true
                )
            } else {
                _state.value = AsrState.FinalResult(
                    rawText = best,
                    durationMs = elapsed,
                    firstPartialMs = firstPartialMs ?: elapsed,
                    mode = activeMode
                )
            }
            lastPartialText = ""
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotEmpty()) {
                val nowElapsed = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L
                if (firstPartialMs == null) {
                    firstPartialMs = nowElapsed
                }
                lastPartialText = partial
                val current = _state.value
                val currentRms = if (current is AsrState.Listening) current.rmsLevel else 0.2f
                _state.value = AsrState.Listening(
                    rmsLevel = currentRms,
                    partialText = partial,
                    elapsedMs = nowElapsed,
                    firstPartialMs = firstPartialMs,
                    mode = activeMode
                )
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    init {
        refreshCapabilities()
    }

    override fun refreshCapabilities(languageTag: String) {
        mainHandler.post {
            val serviceAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
            val onDeviceAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }
                    .getOrDefault(false)
            } else {
                false
            }

            val mode = when {
                onDeviceAvailable -> AsrMode.ON_DEVICE
                serviceAvailable -> AsrMode.OFFLINE_PREFERRED
                else -> AsrMode.UNAVAILABLE
            }
            activeMode = mode

            val initialDetail = when (mode) {
                AsrMode.TINY_ASR -> "TinyASR INT4 runtime active."
                AsrMode.ON_DEVICE -> "Hardware-accelerated on-device speech recognizer detected."
                AsrMode.OFFLINE_PREFERRED -> "Using system speech recognizer with offline-preferred flag."
                AsrMode.UNAVAILABLE -> "No speech recognition service found on this Android device."
            }

            _capabilities.value = _capabilities.value.copy(
                recognitionServiceAvailable = serviceAvailable,
                onDeviceAvailable = onDeviceAvailable,
                activeMode = mode,
                apiLevel = Build.VERSION.SDK_INT,
                packStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mode != AsrMode.UNAVAILABLE) {
                    OfflinePackStatus.CHECKING
                } else {
                    OfflinePackStatus.UNSUPPORTED_API
                },
                statusDetail = initialDetail
            )

            // On API 33+, query exact installed/downloadable offline language packs
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mode != AsrMode.UNAVAILABLE) {
                runCatching {
                    val checker = ensureRecognizer(mode)
                    val intent = buildRecognizerIntent(AsrConfig(languageTag = languageTag))
                    checker.checkRecognitionSupport(
                        intent,
                        executor,
                        object : RecognitionSupportCallback {
                            override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                                val installed = recognitionSupport.installedOnDeviceLanguages
                                val pending = recognitionSupport.pendingOnDeviceLanguages
                                val supported = recognitionSupport.supportedOnDeviceLanguages
                                val targetInstalled = installed.any { it.equals(languageTag, ignoreCase = true) }
                                val targetSupported = supported.any { it.equals(languageTag, ignoreCase = true) }
                                val packStatus = when {
                                    targetInstalled -> OfflinePackStatus.INSTALLED
                                    pending.isNotEmpty() || targetSupported -> OfflinePackStatus.AVAILABLE_TO_DOWNLOAD
                                    else -> OfflinePackStatus.UNKNOWN
                                }
                                _capabilities.value = _capabilities.value.copy(
                                    packStatus = packStatus,
                                    installedLanguages = installed,
                                    downloadableLanguages = supported.filterNot { installed.contains(it) },
                                    statusDetail = when (packStatus) {
                                        OfflinePackStatus.INSTALLED ->
                                            "Offline pack ready for $languageTag (${installed.size} installed)."
                                        OfflinePackStatus.AVAILABLE_TO_DOWNLOAD ->
                                            "Offline pack available to download for $languageTag."
                                        else -> initialDetail
                                    }
                                )
                            }

                            override fun onError(error: Int) {
                                _capabilities.value = _capabilities.value.copy(
                                    packStatus = OfflinePackStatus.UNKNOWN,
                                    statusDetail = initialDetail
                                )
                            }
                        }
                    )
                }.onFailure {
                    _capabilities.value = _capabilities.value.copy(
                        packStatus = OfflinePackStatus.UNKNOWN,
                        statusDetail = initialDetail
                    )
                }
            }
        }
    }

    override fun startListening(config: AsrConfig) {
        activeConfig = config
        mainHandler.post {
            val caps = _capabilities.value
            val serviceAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
            val onDeviceAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
            } else {
                false
            }
            activeMode = when {
                onDeviceAvailable -> AsrMode.ON_DEVICE
                serviceAvailable -> AsrMode.OFFLINE_PREFERRED
                else -> AsrMode.UNAVAILABLE
            }

            if (activeMode == AsrMode.UNAVAILABLE) {
                _state.value = AsrState.Error(
                    code = -1,
                    message = "No speech recognition service is installed on this device.",
                    recoverable = false
                )
                return@post
            }

            _state.value = AsrState.Initializing
            runCatching {
                val sr = ensureRecognizer(activeMode)
                sr.cancel()
                val intent = buildRecognizerIntent(config)
                sessionStartMs = SystemClock.elapsedRealtime()
                firstPartialMs = null
                lastPartialText = ""
                sr.startListening(intent)
                _capabilities.value = caps.copy(
                    recognitionServiceAvailable = serviceAvailable,
                    onDeviceAvailable = onDeviceAvailable,
                    activeMode = activeMode
                )
            }.onFailure { ex ->
                _state.value = AsrState.Error(
                    code = SpeechRecognizer.ERROR_CLIENT,
                    message = ex.localizedMessage ?: "Failed to start local speech recognizer.",
                    recoverable = true
                )
            }
        }
    }

    override fun stopListening() {
        mainHandler.post {
            runCatching {
                recognizer?.stopListening()
            }
        }
    }

    override fun cancel() {
        mainHandler.post {
            runCatching {
                recognizer?.cancel()
            }
            lastPartialText = ""
            _state.value = AsrState.Idle
        }
    }

    override fun triggerOfflineModelDownload(languageTag: String, onStatus: (String) -> Unit) {
        mainHandler.post {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                onStatus("Offline pack downloads require Android 13 or newer. Open device voice settings to manage languages.")
                return@post
            }
            val sr = runCatching { ensureRecognizer(activeMode) }.getOrElse {
                onStatus("Speech recognizer unavailable on this device.")
                return@post
            }
            val intent = buildRecognizerIntent(AsrConfig(languageTag = languageTag))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                sr.triggerModelDownload(
                    intent,
                    executor,
                    object : ModelDownloadListener {
                        override fun onProgress(completedPercent: Int) {
                            mainHandler.post {
                                onStatus("Downloading $languageTag offline pack: $completedPercent%")
                            }
                        }

                        override fun onSuccess() {
                            mainHandler.post {
                                onStatus("Offline pack for $languageTag installed.")
                                refreshCapabilities(languageTag)
                            }
                        }

                        override fun onScheduled() {
                            mainHandler.post {
                                onStatus("Download scheduled in background for $languageTag.")
                            }
                        }

                        override fun onError(error: Int) {
                            mainHandler.post {
                                onStatus("Could not download offline pack (error $error).")
                            }
                        }
                    }
                )
            } else {
                sr.triggerModelDownload(intent)
                onStatus("Requested offline model download for $languageTag.")
            }
        }
    }

    override fun release() {
        mainHandler.post {
            runCatching {
                recognizer?.destroy()
            }
            recognizer = null
            _state.value = AsrState.Idle
        }
    }

    private fun ensureRecognizer(mode: AsrMode): SpeechRecognizer {
        recognizer?.let { return it }
        val created = if (mode == AsrMode.ON_DEVICE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }
        created.setRecognitionListener(listener)
        recognizer = created
        return created
    }

    private fun buildRecognizerIntent(config: AsrConfig): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, config.languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, config.languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, config.enablePartialResults)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, config.preferOffline)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                config.profile.maxSilenceMs
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                (config.profile.maxSilenceMs * 0.7f).toLong()
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                350L
            )
        }
    }
}
