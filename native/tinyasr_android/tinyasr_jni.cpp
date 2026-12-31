#include <jni.h>
#include <string>
#include <vector>
#include <cstdint>
#include <ctime>
#include <android/log.h>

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

double monotonicSeconds() {
    struct timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<double>(ts.tv_sec) + static_cast<double>(ts.tv_nsec) * 1e-9;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeVersion(
    JNIEnv* env,
    jobject /* thiz */
) {
    const uint32_t ver = tinyasr_version();
    const std::string label = "tinyasr-v" + std::to_string(ver) + "-neon";
    return env->NewStringUTF(label.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeLoadModel(
    JNIEnv* env,
    jobject /* thiz */,
    jstring modelPath,
    jstring vadPath,
    jint numThreads
) {
    const std::string asr = jstringToUtf8(env, modelPath);
    const std::string vad = jstringToUtf8(env, vadPath);
    if (asr.empty() || vad.empty()) {
        LOGE("Empty model or VAD path passed to nativeLoadModel");
        return 0;
    }

    char err[512] = {0};
    tinyasr_models* handle = tinyasr_load_file(asr.c_str(), vad.c_str(), err, sizeof(err));
    if (!handle) {
        LOGE("tinyasr_load_file failed: %s (asr=%s, vad=%s)", err, asr.c_str(), vad.c_str());
        return 0;
    }
    if (numThreads > 1) {
        tinyasr_set_threads(handle, static_cast<uint32_t>(numThreads));
    }
    LOGI("Loaded TinyASR model: %s (threads=%d, version=%u)", asr.c_str(), numThreads, tinyasr_version());
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeModel(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong modelHandle
) {
    if (modelHandle == 0) return;
    tinyasr_free(reinterpret_cast<tinyasr_models*>(modelHandle));
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeCreateSession(
    JNIEnv* env,
    jobject /* thiz */,
    jlong modelHandle,
    jstring languageCode
) {
    if (modelHandle == 0) return 0;
    const std::string lang = jstringToUtf8(env, languageCode);
    const char* langPtr = lang.empty() ? "en" : lang.c_str();

    char err[512] = {0};
    auto* models = reinterpret_cast<tinyasr_models*>(modelHandle);
    tinyasr_session* session = tinyasr_session_new(
        models,
        langPtr,
        &monotonicSeconds,
        /* beam = */ 1,
        /* low_cpu = */ 0,
        err,
        sizeof(err)
    );
    if (!session) {
        LOGE("tinyasr_session_new failed for lang=%s: %s", langPtr, err);
        return 0;
    }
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
        return env->NewStringUTF("[]");
    }

    jshort* pcm = env->GetShortArrayElements(samples, nullptr);
    if (!pcm) return env->NewStringUTF("[]");

    std::vector<float> audio(static_cast<size_t>(count));
    for (jint i = 0; i < count; ++i) {
        audio[i] = static_cast<float>(pcm[i]) / 32768.0f;
    }
    env->ReleaseShortArrayElements(samples, pcm, JNI_ABORT);

    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    const char* eventsJson = tinyasr_session_push(session, audio.data(), audio.size());
    if (!eventsJson) return env->NewStringUTF("[]");
    return env->NewStringUTF(eventsJson);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFinishSession(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionHandle
) {
    if (sessionHandle == 0) return env->NewStringUTF("[]");
    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    const char* eventsJson = tinyasr_session_finish(session);
    if (!eventsJson) return env->NewStringUTF("[]");
    return env->NewStringUTF(eventsJson);
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeSession(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionHandle
) {
    if (sessionHandle == 0) return;
    tinyasr_session_free(reinterpret_cast<tinyasr_session*>(sessionHandle));
}

} // extern "C"
