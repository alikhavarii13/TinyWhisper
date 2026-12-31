package com.example.core.asr.tinyasr

/**
 * Kotlin JNI bridge to Telegram's TinyASR v10 C API (`libtinyasr_jni.so` linked against
 * `libtinyasr.a` compiled from `github.com/dkaraush/tinyasr` with `--features c-api`).
 *
 * Strictly loaded from bundled build-time `jniLibs` — never downloads executable code at runtime.
 */
object TinyAsrNativeBridge {

    private const val LIB_NAME = "tinyasr_jni"

    @Volatile
    private var loadAttempted = false

    @Volatile
    private var nativeLoaded = false

    @Volatile
    private var lastLoadError: String? = null

    fun isNativeLibraryBundled(): Boolean {
        ensureLoaded()
        return nativeLoaded
    }

    fun loadErrorMessage(): String? {
        ensureLoaded()
        return lastLoadError
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loadAttempted) return
        loadAttempted = true
        try {
            System.loadLibrary(LIB_NAME)
            nativeLoaded = true
            lastLoadError = null
        } catch (t: UnsatisfiedLinkError) {
            nativeLoaded = false
            lastLoadError = "Native library lib$LIB_NAME.so is not bundled in this APK."
        } catch (t: Throwable) {
            nativeLoaded = false
            lastLoadError = t.message ?: "Failed to load TinyASR native bridge."
        }
    }

    // Native entry points matching native/tinyasr_android/tinyasr_jni.cpp & tinyasr.h v10
    external fun nativeVersion(): String
    external fun nativeLoadModel(modelPath: String, vadPath: String, numThreads: Int): Long
    external fun nativeFreeModel(modelHandle: Long)
    external fun nativeCreateSession(modelHandle: Long, languageCode: String): Long
    external fun nativePushPcm16(sessionHandle: Long, samples: ShortArray, count: Int): String
    external fun nativeFinishSession(sessionHandle: Long): String
    external fun nativeFreeSession(sessionHandle: Long)
}
