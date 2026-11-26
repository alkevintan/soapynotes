#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <string>
#include <thread>
#include "whisper.h"

#define TAG "WhisperJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {
struct Session {
    whisper_context *ctx = nullptr;
    std::atomic<bool> cancel{false};
};

bool abort_cb(void *user) { return static_cast<Session *>(user)->cancel.load(); }

int default_threads() {
    unsigned n = std::thread::hardware_concurrency();
    // Use the big cores only; little cores slow ggml down.
    return n >= 8 ? 4 : (n > 1 ? (int) n - 1 : 1);
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_docnotes_whisper_WhisperNative_init(JNIEnv *env, jobject, jstring jpath) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);
    env->ReleaseStringUTFChars(jpath, path);
    if (!ctx) {
        LOGE("failed to load whisper model");
        return 0;
    }
    auto *s = new Session();
    s->ctx = ctx;
    return reinterpret_cast<jlong>(s);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_docnotes_whisper_WhisperNative_transcribe(JNIEnv *env, jobject, jlong handle,
                                                    jfloatArray jsamples, jstring jprompt,
                                                    jint threads) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return nullptr;
    s->cancel = false;

    jsize n = env->GetArrayLength(jsamples);
    jfloat *samples = env->GetFloatArrayElements(jsamples, nullptr);

    const char *prompt = jprompt ? env->GetStringUTFChars(jprompt, nullptr) : nullptr;

    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
    p.beam_search.beam_size = 3;
    p.n_threads = threads > 0 ? threads : default_threads();
    p.language = "en";
    p.translate = false;
    p.no_context = true;
    p.single_segment = false;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_special = false;
    p.print_timestamps = false;
    p.suppress_blank = true;
    p.suppress_nst = true;
    p.initial_prompt = prompt;  // medical vocabulary hint
    p.abort_callback = abort_cb;
    p.abort_callback_user_data = s;

    int rc = whisper_full(s->ctx, p, samples, n);

    env->ReleaseFloatArrayElements(jsamples, samples, JNI_ABORT);
    if (prompt) env->ReleaseStringUTFChars(jprompt, prompt);

    if (rc != 0) {
        LOGE("whisper_full failed: %d", rc);
        return nullptr;
    }
    std::string out;
    int segs = whisper_full_n_segments(s->ctx);
    for (int i = 0; i < segs; ++i) out += whisper_full_get_segment_text(s->ctx, i);
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_docnotes_whisper_WhisperNative_cancel(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s) s->cancel = true;
}

extern "C" JNIEXPORT void JNICALL
Java_com_docnotes_whisper_WhisperNative_free(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return;
    whisper_free(s->ctx);
    delete s;
}
