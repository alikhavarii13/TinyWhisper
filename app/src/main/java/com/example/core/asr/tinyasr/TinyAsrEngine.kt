package com.example.core.asr.tinyasr

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.core.asr.AsrCapabilities
import com.example.core.asr.AsrConfig
import com.example.core.asr.AsrEngine
import com.example.core.asr.AsrMode
import com.example.core.asr.AsrState
import com.example.core.asr.OfflinePackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

enum class TinyAsrReadiness {
    READY,
    LOADING,
    MODEL_MISSING,
    NATIVE_LIB_MISSING,
    LOAD_ERROR
}

data class TinyAsrDiagnostics(
    val readiness: TinyAsrReadiness = TinyAsrReadiness.LOADING,
    val nativeLibraryLoaded: Boolean = false,
    val wasmRuntimeReady: Boolean = false,
    val runtimeVersion: String? = null,
    val activeModelName: String? = null,
    val activeModelSizeMb: String? = null,
    val modelLoadTimeMs: Long? = null,
    val message: String = "Preparing bundled Telegram TinyASR runtime..."
)

/**
 * Real offline streaming Telegram TinyASR engine (`github.com/dkaraush/tinyasr`).
 *
 * Uses the official bundled `tinyasr.wasm` SIMD128 runtime + `silero_vad.onnx.gz` +
 * `en-ru-uk.tzf.gz` inside a zero-network headless Android WebView (served strictly via
 * `shouldInterceptRequest` from local assets / `filesDir`). Live microphone audio is captured
 * directly via native Android `AudioRecord` (16 kHz mono PCM-16), which guarantees low latency
 * and reliable operation inside BOTH the main app AND the system-wide `InputMethodService`.
 *
 * Keeps a single loaded model instance in RAM across the entire process via [WhisperKeyApp].
 */
class TinyAsrEngine(
    context: Context,
    private val modelManager: TinyAsrModelManager
) : AsrEngine {

    private companion object {
        const val HOST_ORIGIN = "https://tinyasr.local"
        const val SAMPLE_RATE = 16_000
        const val CHUNK_SAMPLES = 1_600 // 100ms chunks for low-latency streaming
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<AsrState>(AsrState.Idle)
    override val state: StateFlow<AsrState> = _state.asStateFlow()

    private val _capabilities = MutableStateFlow(AsrCapabilities(apiLevel = Build.VERSION.SDK_INT))
    override val capabilities: StateFlow<AsrCapabilities> = _capabilities.asStateFlow()

    private val _diagnostics = MutableStateFlow(TinyAsrDiagnostics())
    val diagnostics: StateFlow<TinyAsrDiagnostics> = _diagnostics.asStateFlow()

    private var webView: WebView? = null
    private var wasmHostInitialized = false

    @Volatile
    private var wasmReady = false

    @Volatile
    private var loadedModelName: String? = null

    @Volatile
    private var sessionActive = false

    @Volatile
    private var stopRequested = false

    private var selectedModelName: String? = TinyAsrModelManager.BUNDLED_MODEL_NAME
    private var captureJob: Job? = null
    private var sessionStartMs: Long = 0L
    private var firstPartialMs: Long? = null
    private var latestPartial: String = ""
    private var currentRms: Float = 0f

    init {
        refreshCapabilities()
        // Pre-warm headless WASM host cleanly on main thread (if WebView is available)
        mainHandler.post { ensureWebViewInitialized() }
    }

    fun selectModel(fileName: String?) {
        val normalized = fileName?.ifBlank { null } ?: TinyAsrModelManager.BUNDLED_MODEL_NAME
        if (selectedModelName != normalized) {
            selectedModelName = normalized
            refreshCapabilities()
            if (wasmReady) {
                mainHandler.post {
                    val safe = JSONObject.quote(normalized)
                    webView?.evaluateJavascript("window.__tinyasr && window.__tinyasr.loadModel($safe)", null)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebViewInitialized() {
        if (wasmHostInitialized) return
        if (!modelManager.hasBundledRuntime()) {
            _diagnostics.value = _diagnostics.value.copy(
                readiness = TinyAsrReadiness.LOAD_ERROR,
                message = "Bundled TinyASR WASM assets are missing from app/src/main/assets/tinyasr/."
            )
            return
        }

        wasmHostInitialized = true
        runCatching {
            val wv = WebView(appContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true // Strictly zero network access!

                addJavascriptInterface(JsBridge(), "AndroidBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url ?: return null
                        if (url.host != "tinyasr.local") {
                            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                        }
                        val path = url.path.orEmpty()
                        return serveLocalAsset(path)
                    }
                }
            }
            webView = wv
            wv.loadUrl("$HOST_ORIGIN/host.html")
        }.onFailure { err ->
            wasmHostInitialized = false
            _diagnostics.value = _diagnostics.value.copy(
                readiness = TinyAsrReadiness.LOAD_ERROR,
                wasmRuntimeReady = false,
                message = "WebView WASM host unavailable: ${err.message ?: "unknown error"}"
            )
            publishCapabilities()
        }
    }

    private fun serveLocalAsset(path: String): WebResourceResponse? {
        return runCatching {
            when {
                path == "/host.html" -> {
                    val stream = appContext.assets.open("tinyasr/host.html")
                    WebResourceResponse("text/html", "utf-8", stream)
                }

                path == "/tinyasr.wasm" -> {
                    val stream = appContext.assets.open("tinyasr/tinyasr.wasm")
                    WebResourceResponse("application/wasm", null, stream)
                }

                path == "/silero_vad.onnx" -> {
                    val stream = modelManager.openVadStream()
                    WebResourceResponse("application/octet-stream", null, stream)
                }

                path.startsWith("/models/") -> {
                    val modelName = path.removePrefix("/models/")
                    val stream = modelManager.openModelStream(modelName)
                        ?: return WebResourceResponse(
                            "text/plain", "utf-8", 404, "Not Found", emptyMap(),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    WebResourceResponse("application/octet-stream", null, stream)
                }

                else -> WebResourceResponse(
                    "text/plain", "utf-8", 404, "Not Found", emptyMap(),
                    ByteArrayInputStream(ByteArray(0))
                )
            }
        }.getOrElse { err ->
            WebResourceResponse(
                "text/plain", "utf-8", 500, err.message ?: "Asset Error", emptyMap(),
                ByteArrayInputStream(ByteArray(0))
            )
        }
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onReady() {
            mainHandler.post {
                wasmReady = true
                refreshCapabilities()
                // Pre-load the active bundled INT4 model once into RAM so first tap is instant
                val active = modelManager.findModel(selectedModelName)
                if (active != null && loadedModelName != active.fileName) {
                    val safe = JSONObject.quote(active.fileName)
                    webView?.evaluateJavascript("window.__tinyasr && window.__tinyasr.loadModel($safe)", null)
                }
            }
        }

        @JavascriptInterface
        fun onModelLoaded(fileName: String, loadMs: Long) {
            mainHandler.post {
                loadedModelName = fileName
                val model = modelManager.findModel(fileName)
                _diagnostics.value = _diagnostics.value.copy(
                    readiness = TinyAsrReadiness.READY,
                    wasmRuntimeReady = true,
                    runtimeVersion = "WASM SIMD128 · INT4",
                    activeModelName = fileName,
                    activeModelSizeMb = model?.sizeMegabytes,
                    modelLoadTimeMs = loadMs,
                    message = "TinyASR ready ($fileName · loaded in ${loadMs}ms, 100% offline)."
                )
                publishCapabilities()
            }
        }

        @JavascriptInterface
        fun onSessionStarted(fileName: String, langCode: String) {
            mainHandler.post {
                sessionActive = true
                loadedModelName = fileName
            }
        }

        @JavascriptInterface
        fun onPartial(text: String) {
            val cleaned = text.trim()
            if (cleaned.isEmpty()) return
            mainHandler.post {
                val elapsed = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L
                if (firstPartialMs == null) firstPartialMs = elapsed
                latestPartial = cleaned
                if (_state.value is AsrState.Listening) {
                    _state.value = AsrState.Listening(
                        rmsLevel = currentRms,
                        partialText = cleaned,
                        elapsedMs = elapsed,
                        firstPartialMs = firstPartialMs,
                        mode = AsrMode.TINY_ASR
                    )
                }
            }
        }

        @JavascriptInterface
        fun onFinal(text: String) {
            val best = text.trim().ifEmpty { latestPartial }
            mainHandler.post {
                sessionActive = false
                val totalMs = if (sessionStartMs > 0L) SystemClock.elapsedRealtime() - sessionStartMs else 0L
                if (best.isBlank()) {
                    _state.value = AsrState.Error(
                        code = -15,
                        message = "No speech detected by TinyASR. Speak closer to the mic and try again.",
                        recoverable = true
                    )
                } else {
                    _state.value = AsrState.FinalResult(
                        rawText = best,
                        durationMs = totalMs,
                        firstPartialMs = firstPartialMs ?: totalMs,
                        mode = AsrMode.TINY_ASR
                    )
                }
                latestPartial = ""
            }
        }

        @JavascriptInterface
        fun onError(message: String) {
            mainHandler.post {
                sessionActive = false
                _diagnostics.value = _diagnostics.value.copy(
                    readiness = TinyAsrReadiness.LOAD_ERROR,
                    message = "TinyASR: $message"
                )
                publishCapabilities()
                if (_state.value is AsrState.Listening || _state.value is AsrState.Initializing || _state.value is AsrState.Processing) {
                    _state.value = AsrState.Error(code = -16, message = message, recoverable = true)
                }
            }
        }
    }

    override fun refreshCapabilities(languageTag: String) {
        modelManager.refresh()
        val nativeReady = TinyAsrNativeBridge.isNativeLibraryBundled()
        val activeModel = modelManager.findModel(selectedModelName)
        val hasWasmAssets = modelManager.hasBundledRuntime()

        val readiness = when {
            activeModel == null -> TinyAsrReadiness.MODEL_MISSING
            nativeReady || (wasmReady && loadedModelName == activeModel.fileName) -> TinyAsrReadiness.READY
            hasWasmAssets -> TinyAsrReadiness.LOADING
            else -> TinyAsrReadiness.LOAD_ERROR
        }

        val versionLabel = when {
            nativeReady -> "Native JNI · INT4"
            hasWasmAssets -> "WASM SIMD128 · INT4"
            else -> null
        }

        val detail = when (readiness) {
            TinyAsrReadiness.READY -> {
                val loadMs = _diagnostics.value.modelLoadTimeMs
                val timing = if (loadMs != null) " · warm in ${loadMs}ms" else ""
                "Telegram TinyASR active (${activeModel?.fileName}, ${activeModel?.sizeMegabytes})$timing · Silero VAD · 100% offline."
            }
            TinyAsrReadiness.LOADING ->
                if (wasmReady) {
                    "Loading INT4 pack ${activeModel?.fileName} (${activeModel?.sizeMegabytes}) into RAM…"
                } else {
                    "Initializing bundled Telegram TinyASR WASM engine…"
                }
            TinyAsrReadiness.MODEL_MISSING ->
                "Import a .tzf or .tzf.gz language pack in Settings."
            TinyAsrReadiness.NATIVE_LIB_MISSING ->
                "Using bundled WASM engine."
            TinyAsrReadiness.LOAD_ERROR ->
                _diagnostics.value.message.ifBlank { "TinyASR runtime failed to initialize." }
        }

        _diagnostics.value = _diagnostics.value.copy(
            readiness = readiness,
            nativeLibraryLoaded = nativeReady,
            wasmRuntimeReady = wasmReady,
            runtimeVersion = versionLabel,
            activeModelName = activeModel?.fileName,
            activeModelSizeMb = activeModel?.sizeMegabytes,
            message = detail
        )
        publishCapabilities()
    }

    private fun publishCapabilities() {
        val diag = _diagnostics.value
        val readyOrWarming = diag.readiness == TinyAsrReadiness.READY || diag.readiness == TinyAsrReadiness.LOADING
        _capabilities.value = AsrCapabilities(
            recognitionServiceAvailable = readyOrWarming,
            onDeviceAvailable = readyOrWarming,
            activeMode = if (readyOrWarming) AsrMode.TINY_ASR else AsrMode.UNAVAILABLE,
            apiLevel = Build.VERSION.SDK_INT,
            packStatus = if (modelManager.models.value.isNotEmpty()) OfflinePackStatus.INSTALLED else OfflinePackStatus.AVAILABLE_TO_DOWNLOAD,
            installedLanguages = modelManager.models.value.map { it.fileName },
            downloadableLanguages = modelManager.referencePacks.map { it.fileName },
            statusDetail = diag.message
        )
    }

    @SuppressLint("MissingPermission")
    override fun startListening(config: AsrConfig) {
        modelManager.refresh()
        val model = modelManager.findModel(selectedModelName)
        if (model == null) {
            _state.value = AsrState.Error(-11, "No TinyASR .tzf model pack available.", false)
            return
        }

        mainHandler.post { ensureWebViewInitialized() }

        captureJob?.cancel()
        stopRequested = false
        sessionActive = false
        latestPartial = ""
        firstPartialMs = null
        currentRms = 0f
        _state.value = AsrState.Initializing

        val langCode = modelManager.resolveLanguageCode(model.fileName, config.languageTag)

        captureJob = engineScope.launch {
            var audioRecord: AudioRecord? = null
            try {
                // Wait briefly for WASM runtime to come up on very first cold launch
                var waited = 0
                while (!wasmReady && waited < 80) {
                    delay(100L)
                    waited++
                }
                if (!wasmReady) {
                    _state.value = AsrState.Error(-12, "TinyASR WASM runtime is still loading. Try again in a moment.", true)
                    return@launch
                }

                // Start TinyASR session inside headless WebView
                val safeFile = JSONObject.quote(model.fileName)
                val safeLang = JSONObject.quote(langCode)
                mainHandler.post {
                    webView?.evaluateJavascript("window.__tinyasr.startSession($safeFile, $safeLang)", null)
                }

                // Wait for session initialization (includes one-time model load ~0.5–2s)
                var sWait = 0
                while (!sessionActive && sWait < 150 && !stopRequested) {
                    delay(60L)
                    sWait++
                }
                if (!sessionActive) {
                    if (!stopRequested) {
                        _state.value = AsrState.Error(-13, "TinyASR session timed out starting ${model.fileName}.", true)
                    } else {
                        _state.value = AsrState.Idle
                    }
                    return@launch
                }

                val minBuffer = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferBytes = maxOf(minBuffer, CHUNK_SAMPLES * 4)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    _state.value = AsrState.Error(-14, "Unable to initialize 16kHz microphone recorder.", true)
                    return@launch
                }

                audioRecord.startRecording()
                sessionStartMs = SystemClock.elapsedRealtime()
                _state.value = AsrState.Listening(mode = AsrMode.TINY_ASR)

                val chunk = ShortArray(CHUNK_SAMPLES)
                val floatBuf = ByteBuffer.allocate(CHUNK_SAMPLES * 4).order(ByteOrder.LITTLE_ENDIAN)

                while (isActive && !stopRequested) {
                    val read = audioRecord.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val rms = computeNormalizedRms(chunk, read)
                        currentRms = rms
                        val elapsed = SystemClock.elapsedRealtime() - sessionStartMs
                        if (_state.value is AsrState.Listening) {
                            _state.value = AsrState.Listening(
                                rmsLevel = rms,
                                partialText = latestPartial,
                                elapsedMs = elapsed,
                                firstPartialMs = firstPartialMs,
                                mode = AsrMode.TINY_ASR
                            )
                        }

                        floatBuf.clear()
                        for (i in 0 until read) {
                            floatBuf.putFloat(chunk[i] / 32768f)
                        }
                        val b64 = Base64.encodeToString(floatBuf.array(), 0, read * 4, Base64.NO_WRAP)
                        mainHandler.post {
                            webView?.evaluateJavascript("window.__tinyasr.pushPcm('$b64')", null)
                        }
                    }
                }

                _state.value = AsrState.Processing
                mainHandler.post {
                    webView?.evaluateJavascript("window.__tinyasr.finishSession()", null)
                }
            } catch (t: Throwable) {
                _state.value = AsrState.Error(
                    code = -16,
                    message = t.message ?: "TinyASR audio streaming failed.",
                    recoverable = true
                )
            } finally {
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
            }
        }
    }

    override fun stopListening() {
        stopRequested = true
    }

    override fun cancel() {
        stopRequested = true
        sessionActive = false
        captureJob?.cancel()
        captureJob = null
        mainHandler.post {
            webView?.evaluateJavascript("window.__tinyasr && window.__tinyasr.cancelSession()", null)
        }
        latestPartial = ""
        _state.value = AsrState.Idle
    }

    override fun triggerOfflineModelDownload(languageTag: String, onStatus: (String) -> Unit) {
        onStatus("Use the TinyASR card above to download language packs directly in the app (en-ru-uk is already built in).")
    }

    override fun release() {
        // Keep the shared singleton WebView engine alive across app/IME transitions.
        // Only cancel any active audio recording.
        cancel()
    }

    fun destroyCompletely() {
        cancel()
        mainHandler.post {
            runCatching { webView?.destroy() }
            webView = null
            wasmHostInitialized = false
            wasmReady = false
            loadedModelName = null
        }
        engineScope.cancel()
    }

    private fun computeNormalizedRms(samples: ShortArray, count: Int): Float {
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = samples[i] / 32768.0
            sumSq += v * v
        }
        val rms = sqrt(sumSq / count.coerceAtLeast(1)).toFloat()
        return (rms * 5.2f).coerceIn(0f, 1f)
    }
}
