package com.example.core.asr

import kotlinx.coroutines.flow.StateFlow

enum class EngineProfile(
    val id: String,
    val label: String,
    val subtitle: String,
    val maxSilenceMs: Long,
    val partialWindowHint: String
) {
    LOW_LATENCY(
        id = "LOW_LATENCY",
        label = "Tiny · Low Latency",
        subtitle = "Instant partials, fast endpointing",
        maxSilenceMs = 950L,
        partialWindowHint = "~180ms frame"
    ),
    BALANCED(
        id = "BALANCED",
        label = "Balanced",
        subtitle = "Natural pauses with crisp punctuation",
        maxSilenceMs = 1500L,
        partialWindowHint = "~320ms frame"
    ),
    HIGH_ACCURACY(
        id = "HIGH_ACCURACY",
        label = "Long Form",
        subtitle = "Extended pauses for full paragraphs",
        maxSilenceMs = 2400L,
        partialWindowHint = "~500ms frame"
    );

    companion object {
        fun fromId(id: String): EngineProfile = entries.firstOrNull { it.id == id } ?: LOW_LATENCY
    }
}

enum class AsrMode(val label: String, val isStrictlyOnDevice: Boolean) {
    TINY_ASR("TinyASR INT4", true),
    ON_DEVICE("On-Device Engine", true),
    OFFLINE_PREFERRED("Offline Preferred", false),
    UNAVAILABLE("No Recognizer", false)
}

enum class EngineBackend(val id: String, val label: String, val subtitle: String) {
    AUTO("AUTO", "Auto (TinyASR INT4)", "Uses built-in Telegram TinyASR WASM, falls back to OS if needed"),
    TINY_ASR("TINY_ASR", "TinyASR Only", "Built-in Telegram INT4 Zipformer + Silero VAD (offline)"),
    ANDROID_ON_DEVICE("ANDROID_ON_DEVICE", "Android On-Device", "System SpeechRecognizer offline engine");

    companion object {
        fun fromId(id: String?): EngineBackend =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class OfflinePackStatus {
    UNKNOWN,
    CHECKING,
    INSTALLED,
    AVAILABLE_TO_DOWNLOAD,
    UNSUPPORTED_API
}

data class LanguageOption(
    val tag: String,
    val label: String,
    val shortCode: String
)

object SupportedLanguages {
    val all: List<LanguageOption> = listOf(
        LanguageOption("en-US", "English (Built-in)", "EN"),
        LanguageOption("ru-RU", "Russian (Built-in)", "RU"),
        LanguageOption("uk-UA", "Ukrainian (Built-in)", "UK"),
        LanguageOption("fa-IR", "Persian (Farsi)", "FA"),
        LanguageOption("ar", "Arabic", "AR"),
        LanguageOption("es-ES", "Spanish", "ES"),
        LanguageOption("fr-FR", "French", "FR"),
        LanguageOption("de-DE", "German", "DE"),
        LanguageOption("it-IT", "Italian", "IT"),
        LanguageOption("pt-BR", "Portuguese (BR)", "PT"),
        LanguageOption("tr-TR", "Turkish", "TR"),
        LanguageOption("ku-Kurmanji", "Kurdish (Kurmanji)", "KU"),
        LanguageOption("ku-Sorani", "Kurdish (Sorani)", "KU"),
        LanguageOption("hi-IN", "Hindi", "HI"),
        LanguageOption("ur-PK", "Urdu", "UR"),
        LanguageOption("ja-JP", "Japanese", "JA"),
        LanguageOption("ko-KR", "Korean", "KO"),
        LanguageOption("zh-CN", "Chinese (Mandarin)", "ZH"),
        LanguageOption("yue-HK", "Cantonese", "YUE"),
        LanguageOption("pl-PL", "Polish", "PL"),
        LanguageOption("nl-NL", "Dutch", "NL"),
        LanguageOption("vi-VN", "Vietnamese", "VI"),
        LanguageOption("id-ID", "Indonesian", "ID"),
        LanguageOption("he-IL", "Hebrew", "HE"),
        LanguageOption("el-GR", "Greek", "EL"),
        LanguageOption("th-TH", "Thai", "TH")
    )

    fun byTag(tag: String): LanguageOption = all.firstOrNull { it.tag == tag } ?: all.first()
}

data class AsrConfig(
    val languageTag: String = "en-US",
    val profile: EngineProfile = EngineProfile.LOW_LATENCY,
    val preferOffline: Boolean = true,
    val enablePartialResults: Boolean = true
)

data class AsrCapabilities(
    val recognitionServiceAvailable: Boolean = false,
    val onDeviceAvailable: Boolean = false,
    val activeMode: AsrMode = AsrMode.UNAVAILABLE,
    val apiLevel: Int = 0,
    val packStatus: OfflinePackStatus = OfflinePackStatus.UNKNOWN,
    val installedLanguages: List<String> = emptyList(),
    val downloadableLanguages: List<String> = emptyList(),
    val statusDetail: String = "Checking device speech capabilities..."
)

sealed interface AsrState {
    data object Idle : AsrState
    data object Initializing : AsrState
    data class Listening(
        val rmsLevel: Float = 0f,
        val partialText: String = "",
        val elapsedMs: Long = 0L,
        val firstPartialMs: Long? = null,
        val mode: AsrMode = AsrMode.OFFLINE_PREFERRED
    ) : AsrState
    data object Processing : AsrState
    data class FinalResult(
        val rawText: String,
        val durationMs: Long,
        val firstPartialMs: Long?,
        val mode: AsrMode,
        val timestampMs: Long = System.currentTimeMillis()
    ) : AsrState
    data class Error(
        val code: Int,
        val message: String,
        val recoverable: Boolean = true
    ) : AsrState
}

/**
 * Portable contract mirroring a cross-platform EventChannel / MethodChannel bridge
 * (e.g., Flutter plugin integration) while keeping the Android runtime native for
 * minimal InputMethodService cold-start latency.
 */
object WhisperBridgeContract {
    const val METHOD_CHANNEL = "com.whisperkey/asr_control"
    const val EVENT_CHANNEL = "com.whisperkey/asr_events"
    const val METHOD_START = "startListening"
    const val METHOD_STOP = "stopListening"
    const val METHOD_CANCEL = "cancel"
    const val METHOD_CHECK_CAPABILITIES = "checkCapabilities"
    const val METHOD_DOWNLOAD_MODEL = "downloadOfflineModel"
}

interface AsrEngine {
    val state: StateFlow<AsrState>
    val capabilities: StateFlow<AsrCapabilities>

    fun refreshCapabilities(languageTag: String = "en-US")
    fun startListening(config: AsrConfig)
    fun stopListening()
    fun cancel()
    fun triggerOfflineModelDownload(languageTag: String, onStatus: (String) -> Unit)
    fun release()
}
