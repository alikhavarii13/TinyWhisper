package com.example.core.asr.tinyasr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

data class LocalTinyAsrModel(
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val importedAtMs: Long,
    val isBundled: Boolean = false,
    val supportedLangCodes: List<String> = emptyList(),
    val displayTitle: String = fileName
) {
    val sizeMegabytes: String
        get() = String.format("%.1f MB", sizeBytes / (1024f * 1024f))
}

data class TinyAsrPackInfo(
    val id: String,
    val fileName: String,
    val title: String,
    val languages: String,
    val approxSize: String,
    val cliCommand: String
)

/**
 * Manages Telegram TinyASR quantized INT4 model packs (`.tzf` / `.tzf.gz`).
 * Automatically exposes the **built-in bundled** `en-ru-uk.tzf.gz` pack (English, Russian,
 * Ukrainian) right out of the box, plus any additional packs imported offline via Android's
 * zero-permission Storage Access Framework.
 */
class TinyAsrModelManager(context: Context) {

    companion object {
        const val BUNDLED_MODEL_NAME = "en-ru-uk.tzf"
        private const val BUNDLED_ASSET_GZ = "tinyasr/en-ru-uk.tzf.gz"
        private const val BUNDLED_ASSET_VAD_GZ = "tinyasr/silero_vad.onnx.gz"
        private const val BUNDLED_GZ_BYTES = 33_380_000L
    }

    private val appContext = context.applicationContext
    private val modelsDir: File = File(appContext.filesDir, "tinyasr_models").apply {
        if (!exists()) mkdirs()
    }

    private val _models = MutableStateFlow<List<LocalTinyAsrModel>>(emptyList())
    val models: StateFlow<List<LocalTinyAsrModel>> = _models.asStateFlow()

    val referencePacks: List<TinyAsrPackInfo> = listOf(
        TinyAsrPackInfo(
            id = "en-es-it-pt",
            fileName = "en-es-it-pt.tzf.gz",
            title = "Spanish · Italian · Portuguese",
            languages = "ES, IT, PT",
            approxSize = "32.2 MiB",
            cliCommand = "huggingface-cli download TelegramMessenger/TinyASR models/en-es-it-pt.tzf.gz --local-dir ."
        ),
        TinyAsrPackInfo(
            id = "fr-de",
            fileName = "fr-de.tzf.gz",
            title = "French · German",
            languages = "FR, DE",
            approxSize = "32.3 MiB",
            cliCommand = "huggingface-cli download TelegramMessenger/TinyASR models/fr-de.tzf.gz --local-dir ."
        ),
        TinyAsrPackInfo(
            id = "ar",
            fileName = "ar.tzf.gz",
            title = "Arabic (MSA + 11 dialects)",
            languages = "AR",
            approxSize = "31.3 MiB",
            cliCommand = "huggingface-cli download TelegramMessenger/TinyASR models/ar.tzf.gz --local-dir ."
        ),
        TinyAsrPackInfo(
            id = "hi-mr-ur",
            fileName = "hi-mr-ur.tzf.gz",
            title = "Hindi · Marathi · Urdu",
            languages = "HI, MR, UR",
            approxSize = "31.8 MiB",
            cliCommand = "huggingface-cli download TelegramMessenger/TinyASR models/hi-mr-ur.tzf.gz --local-dir ."
        ),
        TinyAsrPackInfo(
            id = "ja",
            fileName = "ja.tzf.gz",
            title = "Japanese",
            languages = "JA",
            approxSize = "~35 MiB",
            cliCommand = "huggingface-cli download TelegramMessenger/TinyASR models/ja.tzf.gz --local-dir ."
        )
    )

    init {
        refresh()
    }

    fun hasBundledRuntime(): Boolean {
        return runCatching {
            val entries = appContext.assets.list("tinyasr").orEmpty()
            entries.contains("tinyasr.wasm") && entries.contains("host.html") && entries.contains("silero_vad.onnx.gz")
        }.getOrDefault(false)
    }

    fun refresh() {
        val result = mutableListOf<LocalTinyAsrModel>()

        // Expose built-in bundled English/Russian/Ukrainian pack first
        val hasBundledModel = runCatching {
            appContext.assets.list("tinyasr").orEmpty().contains("en-ru-uk.tzf.gz")
        }.getOrDefault(false)
        if (hasBundledModel) {
            result.add(
                LocalTinyAsrModel(
                    fileName = BUNDLED_MODEL_NAME,
                    absolutePath = "asset://$BUNDLED_ASSET_GZ",
                    sizeBytes = BUNDLED_GZ_BYTES,
                    importedAtMs = 0L,
                    isBundled = true,
                    supportedLangCodes = listOf("en", "ru", "uk"),
                    displayTitle = "English · Russian · Ukrainian (Built-in)"
                )
            )
        }

        // Append user-imported packs from app-private storage
        val imported = modelsDir.listFiles()
            .orEmpty()
            .filter {
                it.isFile && (it.name.endsWith(".tzf", ignoreCase = true) || it.name.endsWith(".bin", ignoreCase = true))
            }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                LocalTinyAsrModel(
                    fileName = file.name,
                    absolutePath = file.absolutePath,
                    sizeBytes = file.length(),
                    importedAtMs = file.lastModified(),
                    isBundled = false,
                    supportedLangCodes = inferLanguagesFromName(file.name),
                    displayTitle = file.name
                )
            }
        result.addAll(imported)
        _models.value = result
    }

    fun findModel(fileName: String?): LocalTinyAsrModel? {
        if (fileName.isNullOrBlank()) return _models.value.firstOrNull()
        return _models.value.firstOrNull { it.fileName == fileName } ?: _models.value.firstOrNull()
    }

    /**
     * Returns an uncompressed byte stream for `silero_vad.onnx` straight from bundled assets.
     */
    fun openVadStream(): InputStream {
        return GZIPInputStream(appContext.assets.open(BUNDLED_ASSET_VAD_GZ), 32 * 1024)
    }

    /**
     * Returns an uncompressed byte stream for a TinyASR `.tzf` model pack (either bundled asset
     * or user-imported local file).
     */
    fun openModelStream(fileName: String): InputStream? {
        if (fileName == BUNDLED_MODEL_NAME) {
            return runCatching {
                GZIPInputStream(appContext.assets.open(BUNDLED_ASSET_GZ), 64 * 1024)
            }.getOrNull()
        }
        val file = File(modelsDir, fileName)
        return if (file.exists() && file.isFile) file.inputStream().buffered(64 * 1024) else null
    }

    /**
     * Maps BCP-47 Android language tags (e.g. "en-US", "ru-RU") to the exact short language code
     * supported by the selected TinyASR `.tzf` pack.
     */
    fun resolveLanguageCode(modelFileName: String, bcp47Tag: String): String {
        val model = findModel(modelFileName)
        val supported = model?.supportedLangCodes.orEmpty()
        val short = bcp47Tag.substringBefore('-').lowercase()
        if (supported.isEmpty()) return short.ifBlank { "en" }
        return supported.firstOrNull { it.equals(bcp47Tag, ignoreCase = true) }
            ?: supported.firstOrNull { it.equals(short, ignoreCase = true) }
            ?: supported.first()
    }

    suspend fun importModel(uri: Uri): Result<LocalTinyAsrModel> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = queryDisplayName(uri) ?: "model_${System.currentTimeMillis()}.tzf"
            val sanitized = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val isGzip = sanitized.endsWith(".gz", ignoreCase = true)
            val targetName = if (isGzip) {
                sanitized.removeSuffix(".gz").removeSuffix(".GZ").ifBlank { "model.tzf" }
            } else {
                sanitized
            }

            require(
                targetName.endsWith(".tzf", ignoreCase = true) ||
                    targetName.endsWith(".bin", ignoreCase = true)
            ) {
                "Select a TinyASR .tzf, .tzf.gz, or .bin model file."
            }

            val destFile = File(modelsDir, targetName)
            val tempFile = File(modelsDir, "$targetName.tmp")

            val input = appContext.contentResolver.openInputStream(uri)
                ?: error("Could not read selected file.")

            input.use { stream ->
                val source = if (isGzip) GZIPInputStream(stream, 64 * 1024) else stream
                FileOutputStream(tempFile).use { out ->
                    source.copyTo(out, bufferSize = 64 * 1024)
                }
            }

            if (tempFile.length() < 1024L) {
                tempFile.delete()
                error("Selected model file is unexpectedly empty or corrupted.")
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            refresh()
            LocalTinyAsrModel(
                fileName = destFile.name,
                absolutePath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                importedAtMs = destFile.lastModified(),
                isBundled = false,
                supportedLangCodes = inferLanguagesFromName(destFile.name),
                displayTitle = destFile.name
            )
        }
    }

    fun deleteModel(fileName: String): Boolean {
        if (fileName == BUNDLED_MODEL_NAME) return false // Built-in pack cannot be deleted
        val target = File(modelsDir, fileName)
        val deleted = if (target.exists()) target.delete() else false
        refresh()
        return deleted
    }

    private fun inferLanguagesFromName(fileName: String): List<String> {
        val base = fileName.substringBefore('.').lowercase()
        return when (base) {
            "en-ru-uk" -> listOf("en", "ru", "uk")
            "en-es-it-pt" -> listOf("es", "it", "pt")
            "fr-de" -> listOf("fr", "de")
            "hi-mr-ur" -> listOf("hi", "mr", "ur")
            "id-ms" -> listOf("id", "ms")
            "tr-az" -> listOf("tr", "az")
            "zh" -> listOf("zh-Hans", "zh-Hant")
            else -> base.split('-').filter { it.length in 2..4 }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}
