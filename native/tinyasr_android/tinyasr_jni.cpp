#include <jni.h>
#include <string>
#include <vector>
#include <cstdint>
#include <fstream>
#include <iterator>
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

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream file(path, std::ios::binary);
    if (!file) return {};
    return std::vector<uint8_t>(std::istreambuf_iterator<char>(file),
                                std::istreambuf_iterator<char>());
}
} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("tinyasr-c-api-v10");
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeLoadModel(
    JNIEnv* env, jobject, jstring modelPath, jint numThreads) {
    const std::string path = jstringToUtf8(env, modelPath);
    if (path.empty()) {
        LOGE("Empty model path passed to nativeLoadModel");
        return 0;
    }

    // The app passes the recognizer .tzf path. The matching Silero VAD file
    // must be available beside it as silero_vad.onnx.
    const std::string vadPath = path.substr(0, path.find_last_of('/') + 1) + "silero_vad.onnx";
    auto asr = readFile(path);
    auto vad = readFile(vadPath);
    if (asr.empty() || vad.empty()) {
        LOGE("Could not read model files: asr=%s vad=%s", path.c_str(), vadPath.c_str());
        return 0;
    }

    char err[512] = {};
    tinyasr_models* models = tinyasr_load(asr.data(), asr.size(), vad.data(), vad.size(),
                                          err, sizeof(err));
    if (!models) {
        LOGE("tinyasr_load failed: %s", err);
        return 0;
    }
    tinyasr_set_threads(models, numThreads > 0 ? static_cast<uint32_t>(numThreads) : 1);
    LOGI("Loaded TinyASR model: %s", path.c_str());
    return reinterpret_cast<jlong>(models);
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeModel(
    JNIEnv*, jobject, jlong modelHandle) {
    if (modelHandle == 0) return;
    tinyasr_free(reinterpret_cast<tinyasr_models*>(modelHandle));
}

JNIEXPORT jlong JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeCreateSession(
    JNIEnv* env, jobject, jlong modelHandle, jstring languageTag) {
    if (modelHandle == 0) return 0;
    const std::string lang = jstringToUtf8(env, languageTag);
    char err[512] = {};
    auto* session = tinyasr_session_new(
        reinterpret_cast<tinyasr_models*>(modelHandle), lang.c_str(),
        nullptr, 0, 0, err, sizeof(err));
    if (!session) LOGE("tinyasr_session_new failed: %s", err);
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativePushPcm16(
    JNIEnv* env, jobject, jlong sessionHandle, jshortArray samples, jint count) {
    if (sessionHandle == 0 || !samples || count <= 0) return env->NewStringUTF("");
    jshort* pcm = env->GetShortArrayElements(samples, nullptr);
    if (!pcm) return env->NewStringUTF("");

    std::vector<float> audio(static_cast<size_t>(count));
    for (jint i = 0; i < count; ++i) audio[i] = static_cast<float>(pcm[i]) / 32768.0f;
    env->ReleaseShortArrayElements(samples, pcm, JNI_ABORT);

    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    const char* partial = tinyasr_session_push(session, audio.data(), audio.size());
    return env->NewStringUTF(partial ? partial : "");
}

JNIEXPORT jstring JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFinishSession(
    JNIEnv* env, jobject, jlong sessionHandle) {
    if (sessionHandle == 0) return env->NewStringUTF("");
    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    const char* finalText = tinyasr_session_finish(session);
    return env->NewStringUTF(finalText ? finalText : "");
}

JNIEXPORT void JNICALL
Java_com_example_core_asr_tinyasr_TinyAsrNativeBridge_nativeFreeSession(
    JNIEnv*, jobject, jlong sessionHandle) {
    if (sessionHandle == 0) return;
    tinyasr_session_free(reinterpret_cast<tinyasr_session*>(sessionHandle));
}

} // extern "C"
