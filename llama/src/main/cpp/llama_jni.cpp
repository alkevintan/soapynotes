#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <cmath>
#include <string>
#include <thread>
#include <vector>
#include "llama.h"

#define TAG "LlamaJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {
long now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}

/**
 * One loaded model with one long-lived context. The KV cache is kept between calls,
 * and [kv] records which tokens it holds, so a new prompt only evaluates the part
 * that differs from the previous one (the fixed system prompt is shared by every note).
 */
struct Session {
    llama_model *model = nullptr;
    const llama_vocab *vocab = nullptr;
    llama_context *ctx = nullptr;
    llama_batch_ext *batch = nullptr;
    int n_batch = 512;
    std::vector<llama_token> kv;
    std::atomic<bool> cancel{false};
};

int default_threads() {
    unsigned n = std::thread::hardware_concurrency();
    return n >= 8 ? 4 : (n > 1 ? (int) n - 1 : 1);
}

void throw_java(JNIEnv *env, const char *msg) {
    jclass cls = env->FindClass("com/docnotes/llama/GenerationException");
    if (cls) env->ThrowNew(cls, msg);
}

std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text, bool add_special) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, add_special, true);
    if (n <= 0) return {};
    std::vector<llama_token> toks(n);
    if (llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), toks.data(), n, add_special, true) < 0) toks.clear();
    return toks;
}

std::string apply_template(const llama_model *model, const std::string &system, const std::string &user) {
    const char *tmpl = llama_model_chat_template(model, nullptr);
    llama_chat_message msgs[2] = {{"system", system.c_str()}, {"user", user.c_str()}};
    std::vector<char> buf(system.size() + user.size() + 1024);
    int n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size());
    if (n > (int) buf.size()) {
        buf.resize(n);
        n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size());
    }
    if (n < 0) return {};
    return {buf.data(), (size_t) n};
}

/**
 * Tokens for a system+user turn. The text before the user message is tokenized on its
 * own, so the system-prompt prefix tokenizes identically for every note (cache hits).
 */
std::vector<llama_token> prompt_tokens(Session *s, const std::string &system, const std::string &user) {
    static const std::string kMark = "\x1f@@USER@@\x1f";
    std::string full = apply_template(s->model, system, kMark);
    size_t at = full.find(kMark);
    if (full.empty() || at == std::string::npos) return {};
    std::vector<llama_token> toks = tokenize(s->vocab, full.substr(0, at), true);
    std::vector<llama_token> rest = tokenize(s->vocab, user + full.substr(at + kMark.size()), false);
    if (toks.empty() || rest.empty()) return {};
    toks.insert(toks.end(), rest.begin(), rest.end());
    return toks;
}

void reset_kv(Session *s) {
    llama_memory_clear(llama_get_memory(s->ctx), true);
    s->kv.clear();
}

/** Makes the KV cache hold exactly [toks], evaluating only what is not already there. */
const char *sync_kv(Session *s, const std::vector<llama_token> &toks, bool need_logits) {
    size_t common = 0;
    while (common < s->kv.size() && common < toks.size() && s->kv[common] == toks[common]) ++common;
    // Logits for the last prompt token only exist if we evaluate it now.
    if (need_logits && common == toks.size()) --common;
    if (!llama_memory_seq_rm(llama_get_memory(s->ctx), 0, (llama_pos) common, -1)) {
        reset_kv(s);
        common = 0;
    }
    s->kv.resize(common);
    long t0 = now_ms();
    for (size_t i = common; i < toks.size(); i += s->n_batch) {
        size_t end = std::min(toks.size(), i + s->n_batch);
        llama_batch_ext_clear(s->batch);
        for (size_t j = i; j < end; ++j) {
            int32_t idx = llama_batch_ext_add_token(s->batch, 0, toks[j]);
            llama_pos p = (llama_pos) j;
            llama_batch_ext_set_pos(s->batch, idx, &p);
            if (need_logits && j == toks.size() - 1) llama_batch_ext_set_output_logits(s->batch, idx, true);
        }
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch) != 0) { reset_kv(s); return "prompt evaluation failed"; }
        s->kv.insert(s->kv.end(), toks.begin() + i, toks.begin() + end);
        if (s->cancel) return "cancelled";
    }
    LOGI("timing: prompt %zu tokens, %zu cached, %zu evaluated in %ld ms",
         toks.size(), common, toks.size() - common, now_ms() - t0);
    return nullptr;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_docnotes_llama_LlamaNative_load(JNIEnv *env, jobject, jstring jpath, jint n_ctx, jint threads) {
    static bool backend_ready = false;
    if (!backend_ready) {
        llama_log_set([](ggml_log_level level, const char *text, void *) {
            if (level >= GGML_LOG_LEVEL_WARN) __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
        }, nullptr);
        llama_backend_init();
        backend_ready = true;
    }
    std::string path = jstr(env, jpath);
    long t0 = now_ms();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) {
        LOGE("failed to load model %s", path.c_str());
        return 0;
    }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = std::min<int>(n_ctx > 0 ? n_ctx : 8192, llama_model_n_ctx_train(model));
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = threads > 0 ? threads : default_threads();
    cp.n_threads_batch = cp.n_threads;
    cp.no_perf = true;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        LOGE("failed to create context");
        llama_model_free(model);
        return 0;
    }
    auto *s = new Session();
    s->model = model;
    s->vocab = llama_model_get_vocab(model);
    s->ctx = ctx;
    s->n_batch = (int) cp.n_batch;
    s->batch = llama_batch_ext_init(ctx);
    LOGI("timing: model load %ld ms (n_ctx=%u, threads=%d)", now_ms() - t0, cp.n_ctx, cp.n_threads);
    return reinterpret_cast<jlong>(s);
}

/** Evaluates the fixed part of the prompt ahead of time so the first note starts faster. */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_docnotes_llama_LlamaNative_prepare(JNIEnv *env, jobject, jlong handle, jstring jsystem, jint threads) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return JNI_FALSE;
    s->cancel = false;
    std::string full = apply_template(s->model, jstr(env, jsystem), "\x1f@@USER@@\x1f");
    size_t at = full.find("\x1f@@USER@@\x1f");
    if (at == std::string::npos) return JNI_FALSE;
    std::vector<llama_token> prefix = tokenize(s->vocab, full.substr(0, at), true);
    // Background work: optionally use fewer threads so the UI keeps a big core to itself.
    const int full_t = llama_n_threads(s->ctx), full_tb = llama_n_threads_batch(s->ctx);
    if (threads > 0 && threads < full_tb) llama_set_n_threads(s->ctx, threads, threads);
    const bool ok = sync_kv(s, prefix, false) == nullptr;
    llama_set_n_threads(s->ctx, full_t, full_tb);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/**
 * Runs one chat turn (system + user) and returns the generated text as UTF-8 bytes.
 * Calls callback.onPiece(byte[]) for each token; returning false stops generation.
 */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_docnotes_llama_LlamaNative_generate(JNIEnv *env, jobject, jlong handle,
                                              jstring jsystem, jstring juser, jstring jgrammar,
                                              jint max_tokens, jobject callback) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) { throw_java(env, "model not loaded"); return nullptr; }
    s->cancel = false;

    std::vector<llama_token> toks = prompt_tokens(s, jstr(env, jsystem), jstr(env, juser));
    if (toks.empty()) { throw_java(env, "could not build the prompt"); return nullptr; }

    const int n_ctx = (int) llama_n_ctx(s->ctx);
    const int room = n_ctx - (int) toks.size() - 8;
    if (room < 256) { throw_java(env, "dictation is too long for the model's context window"); return nullptr; }
    max_tokens = std::min<int>(max_tokens, room);

    std::string grammar = jstr(env, jgrammar);
    llama_sampler *gsmpl = grammar.empty() ? nullptr : llama_sampler_init_grammar(s->vocab, grammar.c_str(), "root");
    if (!grammar.empty() && !gsmpl) { throw_java(env, "invalid grammar"); return nullptr; }
    llama_sampler *chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    // DRY: penalises repeating a run of tokens already generated. Stops small models looping
    // ("No chest pain", "No chest pain", …) without the side effects of a plain repeat penalty
    // on JSON punctuation. Settings as tested on the host eval.
    static const char *breakers[] = {"\n", ":", "\"", "*"};
    llama_sampler_chain_add(chain, llama_sampler_init_dry(s->vocab, 0.8f, 1.75f, 2, 1024, breakers, 4));
    llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(chain, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(0.2f));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(1234));

    jclass cbCls = env->GetObjectClass(callback);
    jmethodID onPiece = env->GetMethodID(cbCls, "onPiece", "([B)Z");

    const int n_vocab = llama_vocab_n_tokens(s->vocab);
    std::vector<llama_token_data> cand(n_vocab);
    std::string out;
    const char *error = sync_kv(s, toks, true);

    long t_gen = now_ms();
    int n_generated = 0;
    for (; n_generated < max_tokens && !error; ++n_generated) {
        if (s->cancel) { error = "cancelled"; break; }
        const float *logits = llama_get_logits_ith(s->ctx, -1);
        auto fill = [&]() {
            for (int t = 0; t < n_vocab; ++t) cand[t] = {t, logits[t], 0.0f};
            return llama_token_data_array{cand.data(), (size_t) n_vocab, -1, false};
        };
        llama_token_data_array arr = fill();
        llama_sampler_apply(chain, &arr);
        llama_token tok = arr.data[arr.selected].id;

        if (gsmpl) {
            // Fast path: check the unconstrained pick against the grammar; resample only if rejected.
            llama_token_data one = {tok, 1.0f, 0.0f};
            llama_token_data_array single = {&one, 1, -1, false};
            llama_sampler_apply(gsmpl, &single);
            if (std::isinf(single.data[0].logit)) {
                arr = fill();
                llama_sampler_apply(gsmpl, &arr);
                llama_sampler_apply(chain, &arr);
                tok = arr.data[arr.selected].id;
            }
            llama_sampler_accept(gsmpl, tok);
        }
        llama_sampler_accept(chain, tok);

        if (llama_vocab_is_eog(s->vocab, tok)) break;

        char buf[256];
        int len = llama_token_to_piece(s->vocab, tok, buf, sizeof(buf), 0, false);
        if (len < 0) { error = "detokenization failed"; break; }
        out.append(buf, len);

        jbyteArray piece = env->NewByteArray(len);
        env->SetByteArrayRegion(piece, 0, len, reinterpret_cast<jbyte *>(buf));
        jboolean keep = env->CallBooleanMethod(callback, onPiece, piece);
        env->DeleteLocalRef(piece);
        if (env->ExceptionCheck() || !keep) { error = "cancelled"; break; }

        llama_batch_ext_clear(s->batch);
        int32_t idx = llama_batch_ext_add_token(s->batch, 0, tok);
        llama_pos p = (llama_pos) s->kv.size();
        llama_batch_ext_set_pos(s->batch, idx, &p);
        llama_batch_ext_set_output_logits(s->batch, idx, true);
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch) != 0) { reset_kv(s); error = "decode failed"; break; }
        s->kv.push_back(tok);
    }
    LOGI("timing: generated %d tokens in %ld ms", n_generated, now_ms() - t_gen);

    llama_sampler_free(chain);
    if (gsmpl) llama_sampler_free(gsmpl);

    if (error) {
        if (!env->ExceptionCheck()) throw_java(env, error);
        return nullptr;
    }
    jbyteArray result = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(result, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_docnotes_llama_LlamaNative_cancel(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s) s->cancel = true;
}

extern "C" JNIEXPORT void JNICALL
Java_com_docnotes_llama_LlamaNative_free(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return;
    llama_batch_ext_free(s->batch);
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}
