#include <jni.h>
#include <android/log.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cerrno>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <memory>
#include <sstream>
#include <string>

#ifdef HAS_MNN
#include <llm/llm.hpp>
#endif

#define LOG_TAG "AI_SPORT_JNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

std::string JStringToStdString(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return "";
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return "";
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::string JsonEscape(const std::string& input) {
    std::string escaped;
    escaped.reserve(input.size() + 16);
    for (char ch : input) {
        switch (ch) {
            case '\\':
                escaped += "\\\\";
                break;
            case '"':
                escaped += "\\\"";
                break;
            case '\n':
                escaped += "\\n";
                break;
            case '\r':
                escaped += "\\r";
                break;
            case '\t':
                escaped += "\\t";
                break;
            default:
                escaped += ch;
                break;
        }
    }
    return escaped;
}

std::string BuildErrorJson(const std::string& error) {
    return std::string("{\"sport_type\":\"\",\"summary_title\":\"分析失败\",\"repetition_count\":0,") +
           "\"pose_quality\":\"unknown\",\"highlight\":\"\",\"risk_tip\":\"\",\"confidence\":0.0,\"error\":\"" +
           JsonEscape(error) + "\"}";
}

// 退化输出检测：采样异常时模型会刷同一 token（整屏 '!'）或输出无效字节流
// （ASCII 符号 + 0xA1~0xF9 非法起始字节）。后者会让 NewStringUTF 触发
// CheckJNI abort 直接崩进程，必须严格校验 UTF-8 合法性；另用单字节占比拦
// 重复型乱码。正常中文回复 UTF-8 字节分布分散，不会误伤。
bool IsDegenerateText(const std::string& text) {
    if (text.size() >= 48) {
        size_t count[256] = {0};
        unsigned char most = 0;
        for (unsigned char c : text) {
            if (++count[c] > count[most]) most = c;
        }
        if (count[most] * 2 > text.size()) return true;
    }
    // 严格 UTF-8 逐字节校验（拒绝 C0/80 超长编码与非法续字节）。
    size_t i = 0;
    const size_t n = text.size();
    while (i < n) {
        const unsigned char c = static_cast<unsigned char>(text[i]);
        int extra;
        if (c < 0x80) {
            extra = 0;
        } else if ((c & 0xE0) == 0xC0) {
            if (c < 0xC2) return true;
            extra = 1;
        } else if ((c & 0xF0) == 0xE0) {
            extra = 2;
        } else if ((c & 0xF8) == 0xF0) {
            if (c > 0xF4) return true;
            extra = 3;
        } else {
            return true;
        }
        if (i + extra >= n) return true;
        for (int k = 1; k <= extra; ++k) {
            const unsigned char b = static_cast<unsigned char>(text[i + k]);
            if ((b & 0xC0) != 0x80) return true;
        }
        i += extra + 1;
    }
    return false;
}

// 模型输出转 jstring 的安全通道：自行解码 UTF-8 并用 NewString（UTF-16）返回，
// 彻底绕开 NewStringUTF 的 Modified UTF-8 校验（无效字节会触发 CheckJNI abort
// 直接崩进程）；4 字节辅助平面字符（emoji）转代理对，无效字节替换为 U+FFFD。
jstring SafeNewString(JNIEnv* env, const std::string& text) {
    std::u16string utf16;
    utf16.reserve(text.size());
    size_t i = 0;
    const size_t n = text.size();
    while (i < n) {
        const unsigned char c = static_cast<unsigned char>(text[i]);
        uint32_t cp = 0;
        int extra = 0;
        if (c < 0x80) {
            cp = c;
        } else if ((c & 0xE0) == 0xC0) {
            cp = c & 0x1F;
            extra = 1;
        } else if ((c & 0xF0) == 0xE0) {
            cp = c & 0x0F;
            extra = 2;
        } else if ((c & 0xF8) == 0xF0) {
            cp = c & 0x07;
            extra = 3;
        } else {
            utf16.push_back(0xFFFD);
            ++i;
            continue;
        }
        if (i + extra >= n) {
            utf16.push_back(0xFFFD);
            break;
        }
        bool valid = true;
        for (int k = 1; k <= extra; ++k) {
            const unsigned char b = static_cast<unsigned char>(text[i + k]);
            if ((b & 0xC0) != 0x80) {
                valid = false;
                break;
            }
            cp = (cp << 6) | (b & 0x3F);
        }
        if (!valid || cp > 0x10FFFF || (cp >= 0xD800 && cp <= 0xDFFF)) {
            utf16.push_back(0xFFFD);
            ++i;
            continue;
        }
        if (cp < 0x10000) {
            utf16.push_back(static_cast<char16_t>(cp));
        } else {
            cp -= 0x10000;
            utf16.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            utf16.push_back(static_cast<char16_t>(0xDC00 + (cp & 0x3FF)));
        }
        i += extra + 1;
    }
    return env->NewString(reinterpret_cast<const jchar*>(utf16.data()),
                          static_cast<jsize>(utf16.size()));
}

std::string GetParentDir(const std::string& path) {
    const auto pos = path.find_last_of('/');
    if (pos == std::string::npos) {
        return "";
    }
    return path.substr(0, pos);
}

bool EnsureDirectory(const std::string& path) {
    if (path.empty()) {
        return false;
    }
    std::string current;
    current.reserve(path.size());
    for (size_t i = 0; i < path.size(); ++i) {
        current.push_back(path[i]);
        if (path[i] != '/' || current.size() == 1) {
            continue;
        }
        if (::mkdir(current.c_str(), 0755) != 0 && errno != EEXIST) {
            return false;
        }
    }
    return ::mkdir(path.c_str(), 0755) == 0 || errno == EEXIST;
}

#ifdef HAS_MNN
bool ApplyConfig(MNN::Transformer::Llm* llm, const std::string& configJson) {
    const bool ok = llm->set_config(configJson);
    LOGI("set_config(%s) => %d", configJson.c_str(), ok ? 1 : 0);
    return ok;
}

// 决赛核心优化: 完整下发运行时性能 + SME2 调度参数。
// dynamic_option=8 开启动态量化(decode 加速核心, 默认0关闭);
// power=high 高性能模式(默认normal);
// backend_type 为正确字段名(旧 "backend" 字段无效);
// cpu_sme_core_num / cpu_sme2_neon_division_ratio 为 SME2 调度参数。
bool ApplyRuntimeConfig(MNN::Transformer::Llm* llm, const std::string& tmpPath) {
    bool ok = true;
    ok &= ApplyConfig(llm, "{\"tmp_path\":\"" + JsonEscape(tmpPath) + "\"}");
    ok &= ApplyConfig(llm, "{\"async\":false}");
    ok &= ApplyConfig(llm, "{\"reuse_kv\":false}");
    ok &= ApplyConfig(llm, "{\"backend_type\":\"cpu\"}");
    ok &= ApplyConfig(llm, "{\"thread_num\":4}");
    
    ok &= ApplyConfig(llm, "{\"precision\":\"low\"}");
    ok &= ApplyConfig(llm, "{\"memory\":\"low\"}");
    ok &= ApplyConfig(llm, "{\"power\":\"high\"}");
    ok &= ApplyConfig(llm, "{\"dynamic_option\":8}");
    ok &= ApplyConfig(llm, "{\"attention_mode\":9}");  // 8(flash attention) + 1(Int8 Q,K)，decode +4~5%、prefill +15~40%（2026-08-06 A/B 实测）
    ok &= ApplyConfig(llm, "{\"cpu_sme2_neon_division_ratio\":41}");
    ok &= ApplyConfig(llm, "{\"cpu_sme_core_num\":2}");
    // 确定性解码 + 防退化循环：默认 mixed 采样（temperature=0.7 随机）会让 int4
    // 模型概率性生成不出终止 token；纯 greedy 又无重复惩罚，实测会陷入同一
    // token 死循环顶满上限输出乱码。mixed 仅取 [penalty, greedy]：先重复惩罚
    // 再 argmax，无随机性且能打破循环（见 sampler.cpp configMixed）。
    ok &= ApplyConfig(llm, "{\"sampler_type\":\"mixed\"}");
    ok &= ApplyConfig(llm, "{\"mixed_samplers\":[\"penalty\",\"greedy\"]}");
    // 2026-08-15 实测：1.5 反而让重试两次全部退化，回退 1.2（重试可命中）。
    ok &= ApplyConfig(llm, "{\"repetition_penalty\":1.2}");
    ok &= ApplyConfig(llm, "{\"enable_debug\":false}");
    ok &= ApplyConfig(llm, "{\"use_mmap\":false}");
    return ok;
}

std::string BuildImagePrompt(const std::string& imagePath, const std::string& prompt) {
    std::ostringstream oss;
    oss << "<img>" << imagePath << "</img>\n" << prompt;
    return oss.str();
}

int64_t NowMs() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

long ReadVmKb(const char* key) {
    FILE* fp = ::fopen("/proc/self/status", "r");
    if (fp == nullptr) {
        return -1;
    }
    char line[256];
    long value = -1;
    const size_t keyLen = __builtin_strlen(key);
    while (::fgets(line, sizeof(line), fp) != nullptr) {
        if (__builtin_strncmp(line, key, keyLen) == 0) {
            value = ::atol(line + keyLen);
            break;
        }
    }
    ::fclose(fp);
    return value;
}

// 决赛性能埋点: 每次推理输出结构化 PERF 日志, 供 logcat 采集汇报数据
// (TTFT/耗时/内存/token 吞吐), 不影响业务返回值。
void LogPerfSummary(MNN::Transformer::Llm* llm, int64_t callStartMs, bool ok) {
    const long rssKb = ReadVmKb("VmRSS:");
    const long peakKb = ReadVmKb("VmHWM:");
    const int64_t totalMs = NowMs() - callStartMs;
    const auto* c = llm->getContext();
    if (c == nullptr) {
        LOGI("PERF ok=%d total_ms=%lld rss_mb=%.1f peak_rss_mb=%.1f", ok ? 1 : 0,
             static_cast<long long>(totalMs), rssKb / 1024.0, peakKb / 1024.0);
        return;
    }
    const int genLen = c->gen_seq_len > 0 ? c->gen_seq_len : 1;
    const double decodeTps = c->decode_us > 0 ? genLen * 1e6 / static_cast<double>(c->decode_us) : 0.0;
    const double prefillTps = c->prefill_us > 0 ? c->prompt_len * 1e6 / static_cast<double>(c->prefill_us) : 0.0;
    const int64_t ttftMs = static_cast<int64_t>(c->vision_us + c->prefill_us) / 1000;
    LOGI("PERF ok=%d ttft_ms=%lld prompt_len=%d gen_len=%d total_ms=%lld "
         "vision_ms=%.1f prefill_ms=%.1f decode_ms=%.1f prefill_tps=%.1f decode_tps=%.1f "
         "rss_mb=%.1f peak_rss_mb=%.1f",
         ok ? 1 : 0, static_cast<long long>(ttftMs), c->prompt_len, c->gen_seq_len,
         static_cast<long long>(totalMs), c->vision_us / 1000.0, c->prefill_us / 1000.0,
         c->decode_us / 1000.0, prefillTps, decodeTps, rssKb / 1024.0, peakKb / 1024.0);
}
#endif

}  // namespace

#ifdef HAS_MNN
struct MnnContext {
    std::unique_ptr<MNN::Transformer::Llm> llm;
    std::string configPath;
    std::string modelDir;
    std::string tmpDir;
    // 三个调用点（报告 JSON 实测 ~60-70 tokens、教练问答 ~30-55 tokens、
    // 高光文案 ≤80 tokens）均为短输出，96 足够。退化时硬生成顶上限的
    // 最坏等待从 ~15s（160 token）降到 ~9s，演示时问答失败路径更快兜底。
    int maxNewTokens = 96;
};
#else
struct MnnContext {
    bool initialized = false;
};
#endif

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_aisport_engine_MnnEngine_nativeInit(JNIEnv* env, jobject, jstring modelPath) {
    const std::string configPath = JStringToStdString(env, modelPath);
#ifdef HAS_MNN
    if (configPath.empty()) {
        return 0;
    }

    auto* rawLlm = MNN::Transformer::Llm::createLLM(configPath);
    if (rawLlm == nullptr) {
        LOGE("createLLM failed for config: %s", configPath.c_str());
        return 0;
    }

    auto ctx = std::make_unique<MnnContext>();
    ctx->llm.reset(rawLlm);
    ctx->configPath = configPath;
    ctx->modelDir = GetParentDir(configPath);
    ctx->tmpDir = ctx->modelDir + "/tmp";
    EnsureDirectory(ctx->tmpDir);
    if (!ApplyRuntimeConfig(ctx->llm.get(), ctx->tmpDir)) {
        LOGW("Some runtime config failed for: %s", configPath.c_str());
    }
    LOGI("Dumped config before load: %s", ctx->llm->dump_config().c_str());

    const int64_t loadStartMs = NowMs();
    if (!ctx->llm->load()) {
        LOGE("llm->load() failed for config: %s", configPath.c_str());
        return 0;
    }
    const long rssKb = ReadVmKb("VmRSS:");
    const long peakKb = ReadVmKb("VmHWM:");
    LOGI("PERF_INIT load_ms=%lld rss_mb=%.1f peak_rss_mb=%.1f",
         static_cast<long long>(NowMs() - loadStartMs), rssKb / 1024.0, peakKb / 1024.0);
    return reinterpret_cast<jlong>(ctx.release());
#else
    LOGW("Stub native init for config: %s", configPath.c_str());
    return 0;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_aisport_engine_MnnEngine_nativeRunInference(
    JNIEnv* env,
    jobject,
    jlong handle,
    jstring imagePath,
    jstring prompt
) {
    auto* ctx = reinterpret_cast<MnnContext*>(handle);
    if (ctx == nullptr) {
        return env->NewStringUTF(BuildErrorJson("invalid native handle").c_str());
    }

    const std::string image = JStringToStdString(env, imagePath);
    const std::string promptText = JStringToStdString(env, prompt);
#ifdef HAS_MNN
    if (ctx->llm == nullptr) {
        return env->NewStringUTF(BuildErrorJson("llm context not initialized").c_str());
    }
    if (image.empty()) {
        return env->NewStringUTF(BuildErrorJson("image path is empty").c_str());
    }

    try {
        const int64_t callStartMs = NowMs();
        ctx->llm->reset();
        std::ostringstream output;
        ctx->llm->response(BuildImagePrompt(image, promptText), &output, nullptr, ctx->maxNewTokens);
        const std::string result = output.str();
        if (result.empty()) {
            LogPerfSummary(ctx->llm.get(), callStartMs, false);
            return env->NewStringUTF(BuildErrorJson("empty llm response").c_str());
        }
        // 退化守卫：采样异常时模型会刷同一 token 顶满上限（实测出现整屏 "!"），
        // 乱码不得泄露到 UI/TTS；返回错误 JSON 让 Kotlin 层走兜底话术。
        if (IsDegenerateText(result)) {
            __android_log_print(ANDROID_LOG_WARN, "AI_SPORT_JNI",
                                "degenerate llm output rejected (len=%zu)", result.size());
            LogPerfSummary(ctx->llm.get(), callStartMs, false);
            return env->NewStringUTF(BuildErrorJson("degenerate llm output").c_str());
        }
        LogPerfSummary(ctx->llm.get(), callStartMs, true);
        return SafeNewString(env, result);
    } catch (const std::exception& e) {
        return env->NewStringUTF(BuildErrorJson(e.what()).c_str());
    } catch (...) {
        return env->NewStringUTF(BuildErrorJson("unknown native exception").c_str());
    }
#else
    return env->NewStringUTF(BuildErrorJson("MNN native layer unavailable").c_str());
#endif
}

JNIEXPORT void JNICALL
Java_com_aisport_engine_MnnEngine_nativeRelease(JNIEnv*, jobject, jlong handle) {
    auto* ctx = reinterpret_cast<MnnContext*>(handle);
    delete ctx;
}

}
