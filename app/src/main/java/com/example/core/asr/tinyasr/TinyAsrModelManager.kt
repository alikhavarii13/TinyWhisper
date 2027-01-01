package com.example.core.asr.tinyasr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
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
    val langCodes: List<String>,
    val compressedBytes: Long,
    val isBuiltInDefault: Boolean = false
) {
    val localFileName: String get() = "$id.tzf"
    val downloadUrl: String get() = "${TinyAsrModelCatalog.REPO_BASE_URL}/$fileName"
    val approxSize: String
        get() = String.format("%.1f MB", compressedBytes / (1024f * 1024f))
}

enum class DownloadPhase {
    DOWNLOADING,
    EXTRACTING
}

sealed interface PackDownloadState {
    data class InProgress(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val phase: DownloadPhase = DownloadPhase.DOWNLOADING
    ) : PackDownloadState {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Failed(val message: String) : PackDownloadState
}

/**
 * Manages Telegram TinyASR quantized INT4 model packs (`.tzf` / `.tzf.gz`).
 *
 * - Exposes the built-in bundled `en-ru-uk.tzf.gz` pack out of the box.
 * - Downloads any official Telegram TinyASR `.tzf.gz` data pack directly from Hugging Face
 *   inside the app with real byte-level progress, cancellation, gzip extraction, and `TZF`
 *   magic-header integrity validation.
 * - Supports offline importing via Android's zero-permission Storage Access Framework.
 */
class TinyAsrModelManager(context: Context) {

    companion object {
        const val BUNDLED_MODEL_NAME = "en-ru-uk.tzf"
        private const val BUNDLED_ASSET_MODEL = "tinyasr/en-ru-uk.tzf"
        private const val BUNDLED_ASSET_GZ = "tinyasr/en-ru-uk.tzf.gz"
        private const val BUNDLED_ASSET_VAD = "tinyasr/silero_vad.onnx"
        private const val BUNDLED_ASSET_VAD_GZ = "tinyasr/silero_vad.onnx.gz"
        private const val BUNDLED_MODEL_BYTES = 38_257_705L
        private const val MIN_VALID_MODEL_BYTES = 1_000_000L
        private const val MAX_REDIRECTS = 6
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }

    private val appContext = context.applicationContext
    private val modelsDir: File = File(appContext.filesDir, "tinyasr_models").apply {
        if (!exists()) mkdirs()
    }

    private val _models = MutableStateFlow<List<LocalTinyAsrModel>>(emptyList())
    val models: StateFlow<List<LocalTinyAsrModel>> = _models.asStateFlow()

    private val _downloadStates = MutableStateFlow<Map<String, PackDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, PackDownloadState>> = _downloadStates.asStateFlow()

    private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    /** Official downloadable catalog (excluding the built-in pack shown in Installed). */
    val referencePacks: List<TinyAsrPackInfo> =
        TinyAsrModelCatalog.allPacks.filterNot { it.isBuiltInDefault }

    init {
        refresh()
    }

    fun hasBundledRuntime(): Boolean {
        return runCatching {
            val entries = appContext.assets.list("tinyasr").orEmpty()
            val hasVad = entries.contains("silero_vad.onnx") || entries.contains("silero_vad.onnx.gz")
            entries.contains("tinyasr.wasm") && entries.contains("host.html") && hasVad
        }.getOrDefault(false)
    }

    fun refresh() {
        val result = mutableListOf<LocalTinyAsrModel>()

        val hasBundledModel = runCatching {
            val entries = appContext.assets.list("tinyasr").orEmpty()
            entries.contains("en-ru-uk.tzf") || entries.contains("en-ru-uk.tzf.gz")
        }.getOrDefault(false)
        if (hasBundledModel) {
            result.add(
                LocalTinyAsrModel(
                    fileName = BUNDLED_MODEL_NAME,
                    absolutePath = "asset://$BUNDLED_ASSET_MODEL",
                    sizeBytes = BUNDLED_MODEL_BYTES,
                    importedAtMs = 0L,
                    isBundled = true,
                    supportedLangCodes = listOf("en", "ru", "uk"),
                    displayTitle = "English · Russian · Ukrainian"
                )
            )
        }

        val installed = modelsDir.listFiles()
            .orEmpty()
            .filter {
                it.isFile && (it.name.endsWith(".tzf", ignoreCase = true) || it.name.endsWith(".bin", ignoreCase = true))
            }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val baseId = file.name.substringBefore('.')
                val catalogEntry = TinyAsrModelCatalog.byId(baseId)
                LocalTinyAsrModel(
                    fileName = file.name,
                    absolutePath = file.absolutePath,
                    sizeBytes = file.length(),
                    importedAtMs = file.lastModified(),
                    isBundled = false,
                    supportedLangCodes = catalogEntry?.langCodes ?: inferLanguagesFromName(file.name),
                    displayTitle = catalogEntry?.title ?: file.name
                )
            }
        result.addAll(installed)
        _models.value = result
    }

    fun findModel(fileName: String?): LocalTinyAsrModel? {
        if (fileName.isNullOrBlank()) return _models.value.firstOrNull()
        return _models.value.firstOrNull { it.fileName == fileName } ?: _models.value.firstOrNull()
    }

    fun isPackInstalled(packId: String): Boolean {
        return _models.value.any { it.fileName.equals("$packId.tzf", ignoreCase = true) }
    }

    fun openVadStream(): InputStream {
        return openBundledAssetStream(BUNDLED_ASSET_VAD, BUNDLED_ASSET_VAD_GZ, 32 * 1024)
    }

    fun openModelStream(fileName: String): InputStream? {
        if (fileName == BUNDLED_MODEL_NAME) {
            return runCatching {
                openBundledAssetStream(BUNDLED_ASSET_MODEL, BUNDLED_ASSET_GZ, 64 * 1024)
            }.getOrNull()
        }
        val file = File(modelsDir, fileName)
        return if (file.exists() && file.isFile) file.inputStream().buffered(64 * 1024) else null
    }

    /**
     * AAPT2 automatically gunzips `.gz` files in `assets/` and strips the `.gz` suffix
     * when packaging the APK. Open the uncompressed asset directly, or fall back to `.gz`
     * with [GZIPInputStream] if the asset was packaged still-compressed.
     */
    private fun openBundledAssetStream(plainPath: String, gzPath: String, bufferBytes: Int): InputStream {
        return runCatching {
            appContext.assets.open(plainPath).buffered(bufferBytes)
        }.getOrElse {
            GZIPInputStream(appContext.assets.open(gzPath), bufferBytes)
        }
    }

    fun resolveLanguageCode(modelFileName: String, bcp47Tag: String): String {
        val model = findModel(modelFileName)
        val supported = model?.supportedLangCodes.orEmpty()
        val short = bcp47Tag.substringBefore('-').lowercase()
        if (supported.isEmpty()) return short.ifBlank { "en" }
        return supported.firstOrNull { it.equals(bcp47Tag, ignoreCase = true) }
            ?: supported.firstOrNull { it.equals(short, ignoreCase = true) }
            ?: supported.firstOrNull { it.substringBefore('-').equals(short, ignoreCase = true) }
            ?: supported.first()
    }

    /**
     * Streams a TinyASR `.tzf.gz` pack directly from Hugging Face over HTTPS into app-private
     * storage, verifies its `TZF` magic header after decompression, and atomically installs it.
     */
    suspend fun downloadPack(pack: TinyAsrPackInfo): Result<LocalTinyAsrModel> =
        withContext(Dispatchers.IO) {
            val currentJob = coroutineContext[Job]
            if (currentJob != null) {
                activeJobs[pack.id] = currentJob
            }

            val gzTemp = File(modelsDir, "${pack.id}.tzf.gz.part")
            val tzfTemp = File(modelsDir, "${pack.id}.tzf.tmp")
            val destFile = File(modelsDir, pack.localFileName)

            try {
                _downloadStates.update {
                    it + (pack.id to PackDownloadState.InProgress(0L, pack.compressedBytes, DownloadPhase.DOWNLOADING))
                }

                // Step 1: Download .tzf.gz over HTTPS with redirect handling & real byte progress
                val connection = openFollowingRedirects(pack.downloadUrl)
                activeConnections[pack.id] = connection

                val contentLength = connection.contentLengthLong
                val totalExpected = if (contentLength > 0L) contentLength else pack.compressedBytes
                var downloaded = 0L
                var lastEmitTime = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(gzTemp).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 120L || downloaded == totalExpected) {
                                lastEmitTime = now
                                _downloadStates.update {
                                    it + (pack.id to PackDownloadState.InProgress(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalExpected,
                                        phase = DownloadPhase.DOWNLOADING
                                    ))
                                }
                            }
                        }
                    }
                }
                connection.disconnect()
                activeConnections.remove(pack.id)

                coroutineContext.ensureActive()

                // Step 2: Decompress .tzf.gz -> .tzf.tmp
                _downloadStates.update {
                    it + (pack.id to PackDownloadState.InProgress(
                        downloadedBytes = totalExpected,
                        totalBytes = totalExpected,
                        phase = DownloadPhase.EXTRACTING
                    ))
                }

                GZIPInputStream(FileInputStream(gzTemp), 64 * 1024).use { gzIn ->
                    FileOutputStream(tzfTemp).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = gzIn.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                gzTemp.delete()

                // Step 3: Validate TZF magic header & minimum size before committing
                validateTzfFile(tzfTemp)

                if (destFile.exists()) destFile.delete()
                if (!tzfTemp.renameTo(destFile)) {
                    tzfTemp.copyTo(destFile, overwrite = true)
                    tzfTemp.delete()
                }

                refresh()
                _downloadStates.update { it - pack.id }

                val installed = LocalTinyAsrModel(
                    fileName = destFile.name,
                    absolutePath = destFile.absolutePath,
                    sizeBytes = destFile.length(),
                    importedAtMs = destFile.lastModified(),
                    isBundled = false,
                    supportedLangCodes = pack.langCodes,
                    displayTitle = pack.title
                )
                Result.success(installed)
            } catch (ce: CancellationException) {
                gzTemp.delete()
                tzfTemp.delete()
                _downloadStates.update { it - pack.id }
                throw ce
            } catch (t: Throwable) {
                gzTemp.delete()
                tzfTemp.delete()
                val friendly = when {
                    t is java.net.UnknownHostException -> "No internet connection. Connect and try again."
                    t is java.net.SocketTimeoutException -> "Download timed out. Please retry."
                    else -> t.message ?: "Download failed."
                }
                _downloadStates.update { it + (pack.id to PackDownloadState.Failed(friendly)) }
                Result.failure(Exception(friendly, t))
            } finally {
                activeConnections.remove(pack.id)?.disconnect()
                activeJobs.remove(pack.id)
            }
        }

    fun cancelDownload(packId: String) {
        activeConnections.remove(packId)?.let { conn ->
            runCatching { conn.disconnect() }
        }
        activeJobs.remove(packId)?.cancel()
        File(modelsDir, "$packId.tzf.gz.part").delete()
        File(modelsDir, "$packId.tzf.tmp").delete()
        _downloadStates.update { it - packId }
    }

    fun dismissDownloadError(packId: String) {
        _downloadStates.update { current ->
            if (current[packId] is PackDownloadState.Failed) current - packId else current
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val parsed = URL(currentUrl)
            require(parsed.protocol.equals("https", ignoreCase = true)) {
                "Refusing non-HTTPS model download URL."
            }
            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "WhisperKey-Android/1.0")
            }
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> return conn
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307, 308 -> {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    require(!location.isNullOrBlank()) { "Redirect response missing Location header." }
                    currentUrl = URL(parsed, location).toString()
                    redirects++
                }
                else -> {
                    conn.disconnect()
                    error("Server returned HTTP $code while downloading model.")
                }
            }
        }
        error("Too many redirects while contacting model host.")
    }

    private fun validateTzfFile(file: File) {
        require(file.exists() && file.length() >= MIN_VALID_MODEL_BYTES) {
            "Downloaded model file is incomplete or corrupted."
        }
        val header = ByteArray(4)
        val read = FileInputStream(file).use { it.read(header) }
        val isTzf = read >= 3 && header[0] == 'T'.code.toByte() &&
            header[1] == 'Z'.code.toByte() && header[2] == 'F'.code.toByte()
        require(isTzf) { "Downloaded file is not a valid TinyASR (.tzf) model pack." }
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

            if (targetName.endsWith(".tzf", ignoreCase = true)) {
                validateTzfFile(tempFile)
            } else if (tempFile.length() < 1024L) {
                tempFile.delete()
                error("Selected model file is unexpectedly empty or corrupted.")
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            refresh()
            val baseId = destFile.name.substringBefore('.')
            val catalogEntry = TinyAsrModelCatalog.byId(baseId)
            LocalTinyAsrModel(
                fileName = destFile.name,
                absolutePath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                importedAtMs = destFile.lastModified(),
                isBundled = false,
                supportedLangCodes = catalogEntry?.langCodes ?: inferLanguagesFromName(destFile.name),
                displayTitle = catalogEntry?.title ?: destFile.name
            )
        }
    }

    fun deleteModel(fileName: String): Boolean {
        if (fileName == BUNDLED_MODEL_NAME) return false
        val target = File(modelsDir, fileName)
        val deleted = if (target.exists()) target.delete() else false
        refresh()
        return deleted
    }

    private fun inferLanguagesFromName(fileName: String): List<String> {
        val base = fileName.substringBefore('.').lowercase()
        return TinyAsrModelCatalog.byId(base)?.langCodes
            ?: base.split('-').filter { it.length in 2..4 }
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
