// Thin JNI bridge for the prebuilt voxnexus-mt Android package (v0.1.3).
// Kotlin: dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusNativeBridge

#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>

#include "voxnexus-mt.h"

#if defined(VOXNEXUS_HAS_GGML_HEADERS)
#include "ggml-backend.h"
#endif

namespace {

constexpr const char * TAG = "NoaVoxNexus";

jclass g_stringClass = nullptr;
jmethodID g_stringFromBytes = nullptr;
jmethodID g_stringGetBytes = nullptr;
jstring g_utf8 = nullptr;
jclass g_exceptionClass = nullptr;
jmethodID g_exceptionCtor = nullptr;

std::string utf8Of(JNIEnv * env, jstring value) {
    if (!value) return {};
    auto bytes = (jbyteArray) env->CallObjectMethod(value, g_stringGetBytes, g_utf8);
    if (!bytes) return {};
    const jsize length = env->GetArrayLength(bytes);
    std::string out((size_t) length, '\0');
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte *>(out.data()));
    env->DeleteLocalRef(bytes);
    return out;
}

jstring javaString(JNIEnv * env, const char * text) {
    if (!text) text = "";
    const jsize length = (jsize) strlen(text);
    jbyteArray bytes = env->NewByteArray(length);
    if (!bytes) return nullptr;
    env->SetByteArrayRegion(bytes, 0, length, reinterpret_cast<const jbyte *>(text));
    auto out = (jstring) env->NewObject(g_stringClass, g_stringFromBytes, bytes, g_utf8);
    env->DeleteLocalRef(bytes);
    return out;
}

void throwError(JNIEnv * env, int status, const std::string & message) {
    if (env->ExceptionCheck()) return;
    jstring detail = javaString(env, message.c_str());
    if (!detail) return;
    auto exception = (jthrowable) env->NewObject(g_exceptionClass, g_exceptionCtor, (jint) status, detail);
    env->DeleteLocalRef(detail);
    if (exception) env->Throw(exception);
}

voxnexus_mt_context * contextOf(jlong handle) {
    return reinterpret_cast<voxnexus_mt_context *>(handle);
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM * vm, void *) {
    JNIEnv * env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;

    jstring utf8 = env->NewStringUTF("UTF-8");
    auto stringClass = env->FindClass("java/lang/String");
    auto exceptionClass = env->FindClass(
        "dev/anilbeesetti/nextplayer/feature/player/ai/VoxNexusMtException");
    if (!utf8 || !stringClass || !exceptionClass) return JNI_ERR;

    g_utf8 = (jstring) env->NewGlobalRef(utf8);
    g_stringClass = (jclass) env->NewGlobalRef(stringClass);
    g_exceptionClass = (jclass) env->NewGlobalRef(exceptionClass);
    g_stringFromBytes = env->GetMethodID(stringClass, "<init>", "([BLjava/lang/String;)V");
    g_stringGetBytes = env->GetMethodID(stringClass, "getBytes", "(Ljava/lang/String;)[B");
    g_exceptionCtor = env->GetMethodID(exceptionClass, "<init>", "(ILjava/lang/String;)V");
    env->DeleteLocalRef(utf8);
    env->DeleteLocalRef(stringClass);
    env->DeleteLocalRef(exceptionClass);

    if (!g_stringFromBytes || !g_stringGetBytes || !g_exceptionCtor) return JNI_ERR;
    voxnexus_mt_set_log_level(VOXNEXUS_MT_LOG_WARN);
    return JNI_VERSION_1_6;
}

JNIEXPORT jlong JNICALL
Java_dev_anilbeesetti_nextplayer_feature_player_ai_VoxNexusNativeBridge_nativeInit(
    JNIEnv * env, jclass, jstring libDir, jstring modelPath, jint threads) {
    const std::string dir = utf8Of(env, libDir);
    const std::string path = utf8Of(env, modelPath);
    if (env->ExceptionCheck()) return 0;

#if defined(VOXNEXUS_HAS_GGML_HEADERS)
    // GGML_BACKEND_DL modules must be loaded from the extracted native library directory.
    ggml_backend_load_all_from_path(dir.c_str());
#endif

    voxnexus_mt_params params = voxnexus_mt_default_params();
    if (threads > 0) {
        params.n_threads = threads;
        params.n_threads_batch = threads;
    }
    voxnexus_mt_context * ctx = nullptr;
    const voxnexus_mt_status status = voxnexus_mt_init(path.c_str(), &params, &ctx);
    if (status != VOXNEXUS_MT_OK) {
        std::string message = voxnexus_mt_status_str(status);
        const char * detail = voxnexus_mt_last_error();
        if (detail && *detail) {
            message += ": ";
            message += detail;
        }
        throwError(env, (int) status, message);
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_dev_anilbeesetti_nextplayer_feature_player_ai_VoxNexusNativeBridge_nativeFree(
    JNIEnv *, jclass, jlong handle) {
    if (handle != 0) voxnexus_mt_free(contextOf(handle));
}

JNIEXPORT jstring JNICALL
Java_dev_anilbeesetti_nextplayer_feature_player_ai_VoxNexusNativeBridge_nativeTranslate(
    JNIEnv * env, jclass, jlong handle, jstring text, jstring source, jstring target) {
    if (handle == 0) {
        throwError(env, VOXNEXUS_MT_ERROR_INVALID_ARGUMENT, "engine is closed");
        return nullptr;
    }
    const std::string input = utf8Of(env, text);
    const std::string src = utf8Of(env, source);
    const std::string tgt = utf8Of(env, target);
    if (env->ExceptionCheck()) return nullptr;

    voxnexus_mt_result result{};
    const voxnexus_mt_status status = voxnexus_mt_translate(
        contextOf(handle), input.c_str(), src.c_str(), tgt.c_str(), &result);
    if (status != VOXNEXUS_MT_OK) {
        voxnexus_mt_result_free(&result);
        std::string message = voxnexus_mt_status_str(status);
        const char * detail = voxnexus_mt_last_error();
        if (detail && *detail) {
            message += ": ";
            message += detail;
        }
        throwError(env, (int) status, message);
        return nullptr;
    }
    jstring output = javaString(env, result.text ? result.text : "");
    voxnexus_mt_result_free(&result);
    return output;
}

JNIEXPORT void JNICALL
Java_dev_anilbeesetti_nextplayer_feature_player_ai_VoxNexusNativeBridge_nativeCancel(
    JNIEnv *, jclass, jlong handle) {
    if (handle != 0) voxnexus_mt_cancel(contextOf(handle));
}

JNIEXPORT jstring JNICALL
Java_dev_anilbeesetti_nextplayer_feature_player_ai_VoxNexusNativeBridge_nativeVersion(
    JNIEnv * env, jclass) {
    return javaString(env, voxnexus_mt_version());
}

}  // extern "C"
