#include "jni_common.h"
#include "jni_devices.h"

#include "ggml.h"
#include "ggml-backend.h"
#include "llama.h"
#include "whisper.h"

#include <atomic>
#include <cstring>
#include <filesystem>
#include <mutex>
#include <string>
#include <vector>

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <dlfcn.h>
#endif

namespace spraakie {

static void android_log_callback(ggml_log_level level, const char * text, void * /*user_data*/) {
    int prio = ANDROID_LOG_DEBUG;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR: prio = ANDROID_LOG_ERROR; break;
        case GGML_LOG_LEVEL_WARN:  prio = ANDROID_LOG_WARN;  break;
        case GGML_LOG_LEVEL_INFO:  prio = ANDROID_LOG_INFO;  break;
        default: break;
    }
    if (prio >= ANDROID_LOG_INFO) {
        __android_log_print(prio, SPRAAKIE_TAG, "%s", text);
    }
}

// whisper reports a loaded Core ML encoder only in its log; remember it for the model being loaded.
static std::atomic<bool> g_coreml_loaded{false};

static void whisper_log_callback(ggml_log_level level, const char * text, void * user_data) {
    if (text != nullptr && std::strstr(text, "Core ML model loaded") != nullptr) {
        g_coreml_loaded = true;
    }
    android_log_callback(level, text, user_data);
}

bool take_coreml_loaded() {
    return g_coreml_loaded.exchange(false);
}

// Loads only the best CPU backend from `dir`, the same way ggml_backend_load_all_from_path picks
// one (highest ggml_backend_score), but without touching any GPU backend. Used when acceleration
// is off, so a broken GPU driver cannot affect the app at all.
static void load_cpu_backend_only(const std::string & dir) {
    namespace fs = std::filesystem;
#ifdef _WIN32
    const std::string prefix = "ggml-cpu", ext = ".dll";
    auto open = [](const fs::path & p) { return (void *) LoadLibraryW(p.wstring().c_str()); };
    auto sym = [](void * h, const char * n) { return (void *) GetProcAddress((HMODULE) h, n); };
    auto close = [](void * h) { FreeLibrary((HMODULE) h); };
#else
    const std::string prefix = "libggml-cpu", ext = ".so";
    auto open = [](const fs::path & p) { return dlopen(p.string().c_str(), RTLD_NOW | RTLD_LOCAL); };
    auto sym = [](void * h, const char * n) { return dlsym(h, n); };
    auto close = [](void * h) { dlclose(h); };
#endif
    int best_score = 0;
    fs::path best;
    std::error_code ec;
    for (const auto & entry : fs::directory_iterator(fs::u8path(dir), ec)) {
        const std::string name = entry.path().filename().u8string();
        if (name.rfind(prefix + "-", 0) != 0 || entry.path().extension().u8string() != ext) continue;
        void * h = open(entry.path());
        if (h == nullptr) continue;
        using score_fn = int (*)();
        if (auto score = (score_fn) sym(h, "ggml_backend_score")) {
            const int s = score();
            if (s > best_score) { best_score = s; best = entry.path(); }
        }
        close(h);
    }
    if (best.empty()) best = fs::u8path(dir) / fs::u8path(prefix + ext); // single CPU backend build
    LOGI("CPU only: loading %s", best.u8string().c_str());
    if (ggml_backend_load(best.u8string().c_str()) == nullptr) {
        LOGW("CPU only: could not load %s, loading all backends", best.u8string().c_str());
        ggml_backend_load_all_from_path(dir.c_str());
    }
}

// Loads the backend library `name` (e.g. "ggml-vulkan") from `dir` when this build has it.
static void load_backend(const std::string & dir, const char * name) {
    namespace fs = std::filesystem;
#ifdef _WIN32
    const fs::path path = fs::u8path(dir) / fs::u8path(std::string(name) + ".dll");
#else
    const fs::path path = fs::u8path(dir) / fs::u8path("lib" + std::string(name) + ".so");
#endif
    std::error_code ec;
    if (!fs::exists(path, ec)) return;
    LOGI("Loading %s", path.u8string().c_str());
    if (ggml_backend_load(path.u8string().c_str()) == nullptr) {
        LOGW("%s did not load (no suitable device or driver)", name);
    }
}

// The Hexagon NPU registers itself as a GPU-type device; Spraakie treats it separately.
static bool is_npu(ggml_backend_dev_t dev) {
    ggml_backend_reg_t reg = ggml_backend_dev_backend_reg(dev);
    const char * name = reg != nullptr ? ggml_backend_reg_name(reg) : nullptr;
    return name != nullptr && std::strcmp(name, "HTP") == 0;
}

static bool is_gpu(ggml_backend_dev_t dev) {
    const auto t = ggml_backend_dev_type(dev);
    return (t == GGML_BACKEND_DEVICE_TYPE_GPU || t == GGML_BACKEND_DEVICE_TYPE_IGPU) && !is_npu(dev);
}

std::vector<ggml_backend_dev_t> gpu_devices() {
    // As llama.cpp chooses by default: every dedicated GPU, else the first integrated one.
    std::vector<ggml_backend_dev_t> gpus;
    ggml_backend_dev_t integrated = nullptr;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (!is_gpu(dev)) continue;
        if (ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_GPU) gpus.push_back(dev);
        else if (integrated == nullptr) integrated = dev;
    }
    if (gpus.empty() && integrated != nullptr) gpus.push_back(integrated);
    return gpus;
}

ggml_backend_dev_t npu_device() {
    // Opening the first session on the NPU loads the NPU program; on a phone without a supported
    // Snapdragon this fails (with an exception). Tried once; the session is then kept for use.
    static std::once_flag once;
    static ggml_backend_dev_t usable = nullptr;
    std::call_once(once, [] {
        for (size_t i = 0; i < ggml_backend_dev_count() && usable == nullptr; ++i) {
            ggml_backend_dev_t dev = ggml_backend_dev_get(i);
            if (!is_npu(dev)) continue;
            try {
                ggml_backend_t backend = ggml_backend_dev_init(dev, nullptr);
                if (backend != nullptr) {
                    ggml_backend_free(backend);
                    usable = dev;
                    LOGI("NPU ready: %s (%s)", ggml_backend_dev_name(dev), ggml_backend_dev_description(dev));
                }
            } catch (const std::exception & e) {
                LOGW("NPU %s not usable: %s", ggml_backend_dev_name(dev), e.what());
            } catch (...) {
                LOGW("NPU %s not usable", ggml_backend_dev_name(dev));
            }
        }
    });
    return usable;
}

bool gpu_available() {
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        if (is_gpu(ggml_backend_dev_get(i))) return true;
    }
    return false;
}

int whisper_gpu_index() {
    // whisper counts every GPU-type device, the NPU included, but should never pick the NPU.
    int index = 0, integrated = -1;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        const auto t = ggml_backend_dev_type(dev);
        if (t != GGML_BACKEND_DEVICE_TYPE_GPU && t != GGML_BACKEND_DEVICE_TYPE_IGPU) continue;
        if (!is_npu(dev)) {
            if (t == GGML_BACKEND_DEVICE_TYPE_GPU) return index;
            if (integrated < 0) integrated = index;
        }
        ++index;
    }
    return integrated;
}

} // namespace spraakie

static std::atomic<bool> g_initialized{false};

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeInit(JNIEnv * env, jobject /*thiz*/, jstring native_lib_dir, jboolean load_gpu,
                                                 jboolean load_npu, jstring npu_program_dir) {
    if (g_initialized.exchange(true)) {
        return;
    }
    llama_log_set(spraakie::android_log_callback, nullptr);
    whisper_log_set(spraakie::whisper_log_callback, nullptr);

    const std::string dir = spraakie::to_utf8(env, native_lib_dir);
    // Only what is switched on is loaded, so a broken GPU or NPU driver cannot affect the app otherwise.
    spraakie::load_cpu_backend_only(dir);
    if (load_gpu) {
        for (const char * name : {"ggml-vulkan", "ggml-opencl", "ggml-metal"}) {
            spraakie::load_backend(dir, name);
        }
    }
    if (load_npu) {
        // Where the NPU driver finds the programs that run on the NPU itself (Android: app files).
        const std::string programs = npu_program_dir != nullptr ? spraakie::to_utf8(env, npu_program_dir) : "";
        if (!programs.empty()) {
#ifdef _WIN32
            SetEnvironmentVariableA("GGML_HEXAGON_LIBHTP_DIR", programs.c_str());
#else
            setenv("GGML_HEXAGON_LIBHTP_DIR", programs.c_str(), 1);
#endif
        }
        spraakie::load_backend(dir, "ggml-hexagon");
    }
    llama_backend_init();

    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        LOGI("ggml device %zu: %s (%s)", i, ggml_backend_dev_name(dev), ggml_backend_dev_description(dev));
    }
}

// Whether this build can use a Core ML encoder (macOS on an Apple chip): the Neural Engine.
extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeHasCoreMl(JNIEnv * /*env*/, jobject /*thiz*/) {
#ifdef SPRAAKIE_COREML
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

// Whether this build can use the Hexagon NPU of Snapdragon phones.
extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeHasHexagon(JNIEnv * /*env*/, jobject /*thiz*/) {
#ifdef SPRAAKIE_HEXAGON
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

// The NPU Spraakie can use (opens a first session on it): "name<TAB>description", or "" when none.
extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeNpuDevice(JNIEnv * env, jobject /*thiz*/) {
    ggml_backend_dev_t dev = spraakie::npu_device();
    std::string out;
    if (dev != nullptr) {
        out = std::string(ggml_backend_dev_name(dev)) + "\t" + ggml_backend_dev_description(dev);
    }
    return env->NewStringUTF(out.c_str());
}

// The GPUs ggml can use, one per line: "gpu|igpu<TAB>backend device name<TAB>description<TAB>total MiB".
extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeGpuDevices(JNIEnv * env, jobject /*thiz*/) {
    std::string out;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (!spraakie::is_gpu(dev)) continue;
        size_t free = 0, total = 0;
        ggml_backend_dev_memory(dev, &free, &total);
        out += ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_GPU ? "gpu" : "igpu";
        out += "\t"; out += ggml_backend_dev_name(dev);
        out += "\t"; out += ggml_backend_dev_description(dev);
        out += "\t"; out += std::to_string(total / (1024 * 1024));
        out += "\n";
    }
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeLlamaVersion(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(SPRAAKIE_LLAMA_VERSION);
}

extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeWhisperVersion(JNIEnv * env, jobject /*thiz*/) {
    return env->NewStringUTF(SPRAAKIE_WHISPER_VERSION);
}
