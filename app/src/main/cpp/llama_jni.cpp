// PRAVIX GPT - JNI bridge to llama.cpp (v1.2.0)
#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <mutex>
#include <random>
#include <string>
#include <thread>
#include <vector>

#include "llama.h"
#include "common.h"
#include "chat.h"
#include "sampling.h"
#include "json.h"

#define LOG_TAG "PRAVIX-native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex        g_lock;
llama_model *     g_model   = nullptr;
llama_context *   g_ctx     = nullptr;
common_chat_templates_ptr g_tmpls;
std::atomic<bool> g_cancel{false};
std::atomic<bool> g_running{false};

// Tokens currently resident in the KV cache (seq 0), in position order:
// prompt tokens decoded so far plus every generated token actually fed back
// into decode. Lets the next turn prefill only the new suffix instead of
// clearing + re-decoding the whole history. Only mutated by generate() while
// g_running is set (load/unload reject in that state), cleared on unload.
std::vector<llama_token> g_kvTokens;

// Model file path; the KV state is persisted next to it as "<path>.kvstate"
// so a fresh process can resume the conversation without re-prefilling.
std::string g_modelPath;

struct JniCache {
    jclass    listenerClass = nullptr;
    jmethodID onToken       = nullptr;
    jmethodID onComplete    = nullptr;
    jmethodID onError       = nullptr;
    jclass    stringClass   = nullptr;
    jmethodID stringCtor    = nullptr;
    jmethodID getBytes      = nullptr;
    jstring   utf8          = nullptr;
};
JniCache g_jni;

void ensureJniCache(JNIEnv * env) {
    if (g_jni.listenerClass != nullptr) {
        return;
    }
    jclass lc = env->FindClass("com/pravix/gpt/llm/TokenListener");
    g_jni.listenerClass = (jclass) env->NewGlobalRef(lc);
    g_jni.onToken    = env->GetMethodID(g_jni.listenerClass, "onToken", "(Ljava/lang/String;)V");
    g_jni.onComplete = env->GetMethodID(g_jni.listenerClass, "onComplete", "(IIF)V");
    g_jni.onError    = env->GetMethodID(g_jni.listenerClass, "onError", "(Ljava/lang/String;)V");

    jclass sc = env->FindClass("java/lang/String");
    g_jni.stringClass = (jclass) env->NewGlobalRef(sc);
    g_jni.stringCtor  = env->GetMethodID(g_jni.stringClass, "<init>", "([BLjava/lang/String;)V");
    g_jni.getBytes    = env->GetMethodID(g_jni.stringClass, "getBytes", "(Ljava/lang/String;)[B");
    jstring u = env->NewStringUTF("UTF-8");
    g_jni.utf8 = (jstring) env->NewGlobalRef(u);
    env->DeleteLocalRef(u);
    env->DeleteLocalRef(sc);
    env->DeleteLocalRef(lc);
}

// build a java.lang.String from raw UTF-8 bytes (safe for 4-byte sequences)
jstring toJString(JNIEnv * env, const std::string & s) {
    jbyteArray arr = env->NewByteArray((jsize) s.size());
    if (!s.empty()) {
        env->SetByteArrayRegion(arr, 0, (jsize) s.size(), (const jbyte *) s.data());
    }
    auto out = (jstring) env->NewObject(g_jni.stringClass, g_jni.stringCtor, arr, g_jni.utf8);
    env->DeleteLocalRef(arr);
    return out;
}

// read a java.lang.String as UTF-8 bytes (avoids modified-UTF8 pitfalls)
std::string fromJString(JNIEnv * env, jstring js) {
    if (js == nullptr) {
        return "";
    }
    auto arr = (jbyteArray) env->CallObjectMethod(js, g_jni.getBytes, g_jni.utf8);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return "";
    }
    const jsize len = env->GetArrayLength(arr);
    std::string out((size_t) len, '\0');
    if (len > 0) {
        env->GetByteArrayRegion(arr, 0, len, (jbyte *) out.data());
    }
    env->DeleteLocalRef(arr);
    return out;
}

struct Listener {
    JNIEnv * env;
    jobject  obj;

    void token(const std::string & s) const {
        jstring js = toJString(env, s);
        env->CallVoidMethod(obj, g_jni.onToken, js);
        env->DeleteLocalRef(js);
    }

    void done(int promptTokens, int genTokens, float tps) const {
        env->CallVoidMethod(obj, g_jni.onComplete, promptTokens, genTokens, tps);
    }

    void error(const std::string & s) const {
        jstring js = toJString(env, s);
        env->CallVoidMethod(obj, g_jni.onError, js);
        env->DeleteLocalRef(js);
    }

    bool failed() const {
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return true;
        }
        return false;
    }
};

void unloadLocked() {
    g_kvTokens.clear();
    g_modelPath.clear();
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_tmpls.reset();
}

// Persist seq-0 KV + the exact token ids resident in it, next to the model
// file. On the next launch the first turn then only prefills genuinely new
// tokens instead of re-decoding the whole history. Any mismatch (different
// model / context size) or failure falls back to a normal full prefill.
void savePersistedKv(llama_context * ctx) {
    if (g_modelPath.empty() || g_kvTokens.empty() || ctx == nullptr || g_model == nullptr) {
        return;
    }
    const size_t stateSize = llama_state_seq_get_size(ctx, 0);
    if (stateSize == 0) {
        return;
    }
    std::vector<uint8_t> buf(stateSize);
    if (llama_state_seq_get_data(ctx, buf.data(), buf.size(), 0) != stateSize) {
        return;
    }
    FILE * f = fopen((g_modelPath + ".kvstate").c_str(), "wb");
    if (f == nullptr) {
        return;
    }
    const uint32_t magic  = 0x50564B56; // 'PVKV'
    const uint32_t nTok   = (uint32_t) g_kvTokens.size();
    const uint32_t nCtx   = llama_n_ctx(ctx);
    const uint64_t nParams = llama_model_n_params(g_model);
    fwrite(&magic,   sizeof(magic),   1, f);
    fwrite(&nTok,    sizeof(nTok),    1, f);
    fwrite(&nCtx,    sizeof(nCtx),    1, f);
    fwrite(&nParams, sizeof(nParams), 1, f);
    fwrite(g_kvTokens.data(), sizeof(llama_token), nTok, f);
    fwrite(buf.data(), 1, buf.size(), f);
    fclose(f);
    LOGI("KV state saved: %u tokens, %zu bytes", nTok, stateSize);
}

void loadPersistedKv(llama_context * ctx) {
    if (g_modelPath.empty() || ctx == nullptr || g_model == nullptr) {
        return;
    }
    FILE * f = fopen((g_modelPath + ".kvstate").c_str(), "rb");
    if (f == nullptr) {
        return;
    }
    uint32_t magic = 0, nTok = 0, nCtx = 0;
    uint64_t nParams = 0;
    const bool headerOk =
        fread(&magic,   sizeof(magic),   1, f) == 1 && magic == 0x50564B56 &&
        fread(&nTok,    sizeof(nTok),    1, f) == 1 &&
        fread(&nCtx,    sizeof(nCtx),    1, f) == 1 &&
        fread(&nParams, sizeof(nParams), 1, f) == 1;
    if (!headerOk || nTok == 0 || nTok > llama_n_ctx(ctx) ||
        nCtx != llama_n_ctx(ctx) || nParams != llama_model_n_params(g_model)) {
        fclose(f);
        LOGI("KV state ignored (header/model/ctx mismatch)");
        return;
    }
    std::vector<llama_token> toks(nTok);
    if (fread(toks.data(), sizeof(llama_token), nTok, f) != nTok) {
        fclose(f);
        return;
    }
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f);
        return;
    }
    const long fileSize = ftell(f);
    const long stateSize = fileSize - (long) (sizeof(magic) + sizeof(nTok) + sizeof(nCtx) +
                                             sizeof(nParams) + nTok * sizeof(llama_token));
    if (stateSize <= 0) {
        fclose(f);
        return;
    }
    if (fseek(f, -(long) stateSize, SEEK_END) != 0) {
        fclose(f);
        return;
    }
    std::vector<uint8_t> buf((size_t) stateSize);
    const size_t read = fread(buf.data(), 1, buf.size(), f);
    fclose(f);
    if (read != buf.size() ||
        llama_state_seq_set_data(ctx, buf.data(), buf.size(), 0) != buf.size()) {
        LOGE("KV state load failed; falling back to full prefill");
        g_kvTokens.clear();
        llama_memory_clear(llama_get_memory(ctx), true);
        return;
    }
    g_kvTokens = toks;
    LOGI("KV state restored: %u tokens", nTok);
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeLoad(
        JNIEnv * env, jobject /*thiz*/,
        jstring jpath, jint nCtx, jint nThreads) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (g_running.load()) {
        LOGE("load rejected: generation in progress");
        return JNI_FALSE;
    }
    unloadLocked();

    const char * pathChars = env->GetStringUTFChars(jpath, nullptr);
    if (pathChars == nullptr) {
        return JNI_FALSE;
    }
    const std::string path(pathChars);
    env->ReleaseStringUTFChars(jpath, pathChars);

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0; // CPU: works on every device

    g_model = llama_model_load_from_file(path.c_str(), mp);
    if (g_model == nullptr) {
        LOGE("failed to load model: %s", path.c_str());
        return JNI_FALSE;
    }

    llama_context_params cp = llama_context_default_params();
    cp.no_perf = false; // otherwise llama_perf_context() times stay 0 (counts still increment)
    cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED; // faster attention on long contexts
    cp.n_ctx   = (uint32_t) (nCtx > 0 ? nCtx : 2048);
    cp.n_batch = (uint32_t) (nCtx > 0 ? (nCtx < 512 ? nCtx : 512) : 512);

    g_ctx = llama_init_from_model(g_model, cp);
    if (g_ctx == nullptr) {
        LOGE("failed to create context");
        unloadLocked();
        return JNI_FALSE;
    }

    const int threads = nThreads > 0 ? nThreads : 4;
    // Prefill (batch) parallelizes well even on little cores; decode does not
    // (each step barrier-waits on the slowest thread). Use all cores for
    // batch processing, big cores only for token generation.
    const int batchThreads = (int) std::thread::hardware_concurrency();
    const int effectiveBatch = batchThreads > threads ? batchThreads : threads;
    llama_set_n_threads(g_ctx, threads, effectiveBatch);

    g_tmpls = common_chat_templates_init(g_model, "", "", "");
    g_modelPath = path;
    loadPersistedKv(g_ctx);
    g_cancel.store(false);

    LOGI("model loaded: %s | ctx=%u threads=%d/%d params=%.2fB",
         path.c_str(), llama_n_ctx(g_ctx), threads, effectiveBatch,
         (double) llama_model_n_params(g_model) / 1e9);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (g_running.load()) {
        LOGE("unload rejected: generation in progress");
        return;
    }
    unloadLocked();
    LOGI("model unloaded");
}

JNIEXPORT jboolean JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeIsLoaded(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(g_lock);
    return g_model != nullptr && g_ctx != nullptr ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeCancel(JNIEnv *, jobject) {
    g_cancel.store(true);
}

JNIEXPORT jstring JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeModelInfo(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (g_model == nullptr) {
        return toJString(env, "");
    }
    char buf[256];
    snprintf(buf, sizeof(buf),
             "{\"params_b\":%.2f,\"n_ctx\":%u}",
             (double) llama_model_n_params(g_model) / 1e9,
             g_ctx ? llama_n_ctx(g_ctx) : 0u);
    return toJString(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_pravix_gpt_llm_LlamaEngine_nativeGenerate(
        JNIEnv * env, jobject /*thiz*/,
        jstring jMessages,
        jint maxTokens, jfloat temp, jfloat topP, jint topK,
        jfloat minP, jfloat repeatPenalty, jint seed,
        jobject jListener) {

    ensureJniCache(env);
    Listener L{env, jListener};

    // snapshot state under lock, run generation without holding it (so cancel works)
    llama_model *   model = nullptr;
    llama_context * ctx   = nullptr;
    common_chat_templates * tmpls = nullptr;
    {
        std::lock_guard<std::mutex> guard(g_lock);
        if (g_running.load() || g_model == nullptr || g_ctx == nullptr) {
            L.error("Model is not loaded.");
            return toJString(env, "");
        }
        g_running.store(true);
        g_cancel.store(false);
        model  = g_model;
        ctx    = g_ctx;
        tmpls  = g_tmpls.get();
    }

    struct RunGuard {
        ~RunGuard() {
            std::lock_guard<std::mutex> guard(g_lock);
            g_running.store(false);
        }
    } runGuard;

    std::string full;
    try {
        const std::string messagesJson = fromJString(env, jMessages);

        const llama_vocab * vocab = llama_model_get_vocab(model);

        // 1. parse messages (OpenAI style JSON array)
        common_json parsed = common_json::parse(messagesJson);
        std::vector<common_chat_msg> msgs = common_chat_msgs_parse_oaicompat(parsed);
        if (msgs.empty()) {
            L.error("No messages to send.");
            return toJString(env, "");
        }

        // 2. render chat template
        common_chat_templates_inputs inputs;
        inputs.messages            = std::move(msgs);
        inputs.add_generation_prompt = true;
        inputs.use_jinja           = true;
        common_chat_params applied = common_chat_templates_apply(tmpls, inputs);
        std::string prompt = applied.prompt.str();

        // 3. tokenize (parses special tokens emitted by the template)
        // NOTE: common_chat_input.tokens is character-aligned (token id at the
        // first char of each piece, LLAMA_TOKEN_NULL elsewhere), not a real
        // token list. Use common_tokenize for actual token ids.
        llama_tokens toks = common_tokenize(vocab, prompt, false, true);
        if (toks.empty()) {
            L.error("Tokenizer produced no tokens.");
            return toJString(env, "");
        }

        // 4. keep room for generation inside the context window
        const int nCtx = (int) llama_n_ctx(ctx);
        const int maxPrompt = nCtx - 64;
        if (maxPrompt < 64) {
            L.error("Context window is too small.");
            return toJString(env, "");
        }
        if ((int) toks.size() > maxPrompt) {
            toks.erase(toks.begin(), toks.end() - maxPrompt);
        }
        int genBudget = maxTokens > 0 ? maxTokens : 512;
        if (genBudget > nCtx - (int) toks.size()) {
            genBudget = nCtx - (int) toks.size();
        }
        if (genBudget <= 0) {
            L.error("Not enough context left to generate. Start a new chat.");
            return toJString(env, "");
        }

        // 5. incremental KV reuse: keep the longest prefix of the new prompt
        //    already resident in KV and prefill only the suffix, instead of
        //    clearing + re-decoding the whole history every turn. A new chat
        //    or a left-truncated prompt shares ~no prefix, so this degrades
        //    to a full refill automatically.
        llama_perf_context_reset(ctx);

        auto logPerf = [&](const char * tag) {
            const llama_perf_context_data perf = llama_perf_context(ctx);
            const double pps = perf.t_p_eval_ms > 0 ? perf.n_p_eval / (perf.t_p_eval_ms / 1000.0) : 0.0;
            const double dps = perf.t_eval_ms > 0 ? perf.n_eval / (perf.t_eval_ms / 1000.0) : 0.0;
            LOGI("perf[%s]: prompt-eval %.1f tok/s (%d tok, %.1f ms) | decode %.1f tok/s (%d tok, %.1f ms) | prompt=%d kv=%zu",
                 tag, pps, perf.n_p_eval, perf.t_p_eval_ms,
                 dps, perf.n_eval, perf.t_eval_ms,
                 (int) toks.size(), g_kvTokens.size());
        };

        size_t common = 0;
        const size_t cmpLen = std::min(g_kvTokens.size(), toks.size());
        while (common < cmpLen && g_kvTokens[common] == toks[common]) {
            ++common;
        }
        if (common < g_kvTokens.size()) {
            if (!llama_memory_seq_rm(llama_get_memory(ctx), 0, (llama_pos) common, -1)) {
                // Partial-sequence removal unsupported (recurrent/hybrid
                // models): invalidate everything and refill from scratch.
                llama_memory_clear(llama_get_memory(ctx), true);
                common = 0;
            }
        }
        // Nothing new to decode: re-decode the last token so sampling has
        // fresh logits (the ones from when it was first fed are gone).
        if (common == toks.size()) {
            --common;
            llama_memory_seq_rm(llama_get_memory(ctx), 0, (llama_pos) common, -1);
        }
        g_kvTokens.resize(common);
        const size_t prefillStart = common;

        // 6. decode only the new suffix (chunked), last token requests logits
        common_batch batch(ctx);
        for (size_t i = prefillStart; i < toks.size(); ++i) {
            batch.add(toks[i], (llama_pos) i, 0, false);
        }
        const int lastGlobal = batch.size() - 1;
        batch.set_output(lastGlobal, true);

        const int nBatch = (int) llama_n_batch(ctx);
        int lastChunkIdx = 0;
        for (int off = 0; off < batch.size(); off += nBatch) {
            if (g_cancel.load()) {
                g_kvTokens.assign(toks.begin(),
                                  toks.begin() + (std::ptrdiff_t) (prefillStart + (size_t) off));
                logPerf("cancelled-prefill");
                L.error("Cancelled.");
                return toJString(env, full);
            }
            const int n = std::min(nBatch, batch.size() - off);
            const int rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get_sub_batch(off, n));
            if (rc != 0) {
                // KV state is uncertain after a failed chunk: force a full
                // refill next turn rather than risk a corrupt prefix match.
                llama_memory_clear(llama_get_memory(ctx), true);
                g_kvTokens.clear();
                logPerf("prefill-failed");
                LOGE("prompt decode failed: %d", rc);
                L.error("Failed to process the prompt (out of memory?).");
                return toJString(env, "");
            }
            g_kvTokens.assign(toks.begin(),
                              toks.begin() + (std::ptrdiff_t) (prefillStart + (size_t) (off + n)));
            if (off + n >= batch.size()) {
                lastChunkIdx = lastGlobal - off;
            }
            if (env->ExceptionCheck()) {
                L.error("Listener error.");
                return toJString(env, "");
            }
        }

        // 7. sampler
        common_params_sampling sp;
        // seed < 0 must NOT be a fixed value: the app always passes -1, and a
        // constant seed restarts the same RNG sequence every turn, making
        // different questions produce the same generic sampled text.
        if (seed >= 0) {
            sp.seed = (uint32_t) seed;
        } else {
            std::random_device rd;
            sp.seed = rd();
        }
        sp.temp          = temp;
        sp.top_p         = topP;
        sp.top_k         = topK;
        sp.min_p         = minP;
        sp.penalty_repeat = repeatPenalty;
        sp.penalty_last_n = 256;
        common_sampler * smpl = common_sampler_init(model, sp);
        if (smpl == nullptr) {
            L.error("Failed to initialize sampler.");
            return toJString(env, "");
        }
        // Seed the penalty history with the tail of the prompt (which includes
        // the previous assistant reply) so the model is penalized for copying
        // its last answer verbatim instead of answering the new question.
        // is_generated=false: feeds the sampler chain (penalties) only.
        {
            const size_t from = toks.size() > 256 ? toks.size() - 256 : 0;
            for (size_t i = from; i < toks.size(); ++i) {
                common_sampler_accept(smpl, toks[i], false);
            }
        }

        // 8. first token from the prompt's last logits
        const auto t0 = std::chrono::steady_clock::now();
        int genCount = 0;
        llama_token tok = common_sampler_sample(smpl, ctx, lastChunkIdx);
        common_sampler_accept(smpl, tok, true);

        auto emit = [&](llama_token t) {
            const std::string piece = common_token_to_piece(vocab, t, true);
            full += piece;
            L.token(piece);
            ++genCount;
        };

        if (!llama_vocab_is_eog(vocab, tok)) {
            emit(tok);
        }

        // 9. autoregressive loop
        llama_pos pos = (llama_pos) toks.size();
        while (genCount < genBudget && !g_cancel.load()) {
            batch.clear();
            batch.add(tok, pos, 0, true);
            ++pos;
            const int rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get());
            if (rc != 0) {
                llama_memory_clear(llama_get_memory(ctx), true);
                g_kvTokens.clear();
                LOGE("decode failed: %d", rc);
                break;
            }
            g_kvTokens.push_back(tok); // token now resident in KV
            llama_token next = common_sampler_sample(smpl, ctx, 0);
            common_sampler_accept(smpl, next, true);
            if (llama_vocab_is_eog(vocab, next)) {
                break;
            }
            emit(next);
            tok = next;
            if (L.failed()) {
                break;
            }
        }

        common_sampler_free(smpl);

        const auto t1 = std::chrono::steady_clock::now();
        const float secs = std::chrono::duration<float>(t1 - t0).count();
        const float tps  = secs > 0.0f ? genCount / secs : 0.0f;
        L.done((int) toks.size(), genCount, tps);
        LOGI("generate done: prompt=%d gen=%d tps=%.1f cancelled=%d",
             (int) toks.size(), genCount, tps, g_cancel.load() ? 1 : 0);
        logPerf("done");
        savePersistedKv(ctx);
    } catch (const std::exception & e) {
        LOGE("generate exception: %s", e.what());
        L.error(std::string("Generation failed: ") + e.what());
        return toJString(env, "");
    } catch (...) {
        L.error("Generation failed with an unknown error.");
        return toJString(env, "");
    }

    return toJString(env, full);
}

} // extern "C"
