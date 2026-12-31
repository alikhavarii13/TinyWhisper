#include <jni.h>
#include <string>
#include <vector>
#include <cstdint>
#include <android/log.h>

// Header generated when building https://github.com/dkaraush/tinyasr with:
//   cargo ndk -t arm64-v8a -o jniLibs build --release --features c-api
// Copy `include/tinyasr.h` into this directory before uncommenting externalNativeBuild.
#include "tinyasr.h"

#define LOG_TAG "WhisperKeyTinyASR"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::string jstringToUtf8(JNIEnv* env, jstring input) {
    if (!input) return {};
    const char* chars = env->GetStringUTFChars(input, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(input, chars);
    return result;
}
} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeVersion(
    JNIEnv* env,
    jobject /* thiz */
) {
    return env->NewStringUTF("tinyasr-c-api");
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeLoadModel(
    JNIEnv* env,
    jobject /* thiz */,
    jstring modelPath,
    jint numThreads
) {
    const std::string path = jstringToUtf8(env, modelPath);
    if (path.empty()) {
        LOGE("Empty model path passed to nativeLoadModel");
        return 0;
    }

    // Align struct/function arguments with your exact commit's `include/tinyasr.h`.
    // In dkaraush/tinyasr, `tinyasr_load` loads an INT4 `.tzf` model pack into RAM (~46 MB).
    void* handle = reinterpret_cast<void*>(tinyasr_load(path.c_str()));
    if (!handle) {
        LOGE("tinyasr_load failed for %s (threads=%d)", path.c_str(), numThreads);
        return 0;
    }
    LOGI("Loaded TinyASR model: %s (threads=%d)", path.c_str(), numThreads);
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeModel(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong modelHandle
) {
    if (modelHandle == 0) return;
    tinyasr_models_free(reinterpret_cast<TinyAsrModels*>(modelHandle));
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeCreateSession(
    JNIEnv* env,
    jobject /* thiz */,
    jlong modelHandle,
    jstring languageTag
) {
    if (modelHandle == 0) return 0;
    const std::string lang = jstringToUtf8(env, languageTag);
    // Align session configuration with `include/tinyasr.h` in your checked-out version.
    auto* models = reinterpret_cast<TinyAsrModels*>(modelHandle);
    auto* session = tinyasr_session_new(models, lang.c_str());
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativePushPcm16(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionHandle,
    jshortArray samples,
    jint count
) {
    if (sessionHandle == 0 || !samples || count <= 0) {
        return env->NewStringUTF("");
    }

    jshort* pcm = env->GetShortArrayElements(samples, nullptr);
    if (!pcm) return env->NewStringUTF("");

    std::vector<float> audio(static_cast<size_t>(count));
    for (jint i = 0; i < count; ++i) {
        audio[i] = static_cast<float>(pcm[i]) / 32768.0f;
    }
    env->ReleaseShortArrayElements(samples, pcm, JNI_ABORT);

    auto* session = reinterpret_cast<TinyAsrSession*>(sessionHandle);
    // Push 16 kHz mono float32 chunk and retrieve latest partial text.
    // Match exact signature from your checked-out `include/tinyasr.h`.
    const char* partial = tinyasr_session_feed(session, audio.data(), audio.size());
    if (!partial) return env->NewStringUTF("");
    return env->NewStringUTF(partial);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFinishSession(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionHandle
) {
    if (sessionHandle == 0) return env->NewStringUTF("");
    auto* session = reinterpret_cast<TinyAsrSession*>(sessionHandle);
    const char* finalText = tinyasr_session_finish(session);
    if (!finalText) return env->NewStringUTF("");
    return env->NewStringUTF(finalText);
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeSession(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionHandle
) {
    if (sessionHandle == 0) return;
    tinyasr_session_free(reinterpret_cast<TinyAsrSession*>(sessionHandle));
}

} // extern "C"
