#include "jni_common.h"
#include "jni_devices.h"

#include "ggml.h"
#include "ggml-backend.h"
#include "llama.h"
#include "whisper.h"

#include <atomic>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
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

// Messages are also kept in a file, written straight through, so that after a crash the next start
// can show what the engines were doing (crash report). Limited in size; emptied at each start.
static std::mutex g_log_mutex;
static std::FILE * g_log_file = nullptr;
static size_t g_log_bytes = 0;
static constexpr size_t kMaxLogBytes = 2u << 20;

static void open_log_file(const std::string & path) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    if (g_log_file != nullptr || path.empty()) return;
#ifdef _WIN32
    g_log_file = _wfopen(std::filesystem::u8path(path).wstring().c_str(), L"w");
#else
    g_log_file = std::fopen(path.c_str(), "w");
#endif
    if (g_log_file != nullptr) std::setvbuf(g_log_file, nullptr, _IONBF, 0);
}

static void log_to_file(int prio, const char * text) {
    if (text == nullptr || *text == '\0') return;
    std::lock_guard<std::mutex> lock(g_log_mutex);
    if (g_log_file == nullptr || g_log_bytes > kMaxLogBytes) return;
    const char level = prio >= ANDROID_LOG_ERROR ? 'E' : prio >= ANDROID_LOG_WARN ? 'W' : 'I';
    const size_t len = std::strlen(text);
    const bool newline = text[len - 1] == '\n';
    const int n = std::fprintf(g_log_file, "%c %s%s", level, text, newline ? "" : "\n");
    if (n > 0) g_log_bytes += (size_t) n;
}

void log_printf(int prio, const char * fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    std::vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);
    __android_log_print(prio, SPRAAKIE_TAG, "%s", buf);
    log_to_file(prio, buf);
}

// ggml stops the app with a message (GGML_ASSERT, GGML_ABORT); keep that message for the crash report.
static void on_ggml_abort(const char * message) {
    log_printf(ANDROID_LOG_ERROR, "ggml abort: %s", message != nullptr ? message : "?");
}

// An exception nobody catches (e.g. from an NPU driver) ends the app; keep what it said.
static void on_terminate() {
    const char * what = "unknown";
    try {
        if (auto e = std::current_exception()) std::rethrow_exception(e);
    } catch (const std::exception & e) {
        log_printf(ANDROID_LOG_ERROR, "uncaught exception: %s", e.what());
        std::abort();
    } catch (...) {
    }
    log_printf(ANDROID_LOG_ERROR, "terminate: %s exception", what);
    std::abort();
}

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
        log_to_file(prio, text);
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

// Sets an environment variable that the backends read with getenv (on Windows the C runtime keeps
// its own copy of the environment, which SetEnvironmentVariable does not update).
static void set_env(const char * name, const std::string & value) {
#ifdef _WIN32
    _putenv_s(name, value.c_str());
#else
    setenv(name, value.c_str(), 1);
#endif
}

static const char * reg_name(ggml_backend_dev_t dev) {
    ggml_backend_reg_t reg = ggml_backend_dev_backend_reg(dev);
    const char * name = reg != nullptr ? ggml_backend_reg_name(reg) : nullptr;
    return name != nullptr ? name : "";
}

// The NPU backends register their devices as GPU-type devices; Spraakie treats them separately.
// Hexagon (Snapdragon phones): "HTP". OpenVINO (Intel Core Ultra): "OPENVINO", which also lists the
// processor and the GPU for discovery; only the selected device (the NPU) has the GPU type.
static bool is_hexagon(ggml_backend_dev_t dev) { return std::strcmp(reg_name(dev), "HTP") == 0; }
static bool is_openvino(ggml_backend_dev_t dev) { return std::strcmp(reg_name(dev), "OPENVINO") == 0; }

static bool is_npu(ggml_backend_dev_t dev) {
    return is_hexagon(dev) || is_openvino(dev);
}

// Whether OpenVINO (bundled with the desktop app for x64 Windows and Linux) finds an Intel NPU with a
// working driver. Asked through OpenVINO's C API before ggml-openvino is loaded: that backend stops
// the process when the requested device is missing.
static bool openvino_has_npu(const std::string & dir) {
    namespace fs = std::filesystem;
    fs::path lib;
    std::error_code ec;
    for (const auto & entry : fs::directory_iterator(fs::u8path(dir), ec)) {
        const std::string name = entry.path().filename().u8string();
#ifdef _WIN32
        if (name == "openvino_c.dll") lib = entry.path();
#else
        if (name.rfind("libopenvino_c.so", 0) == 0) lib = entry.path();
#endif
    }
    if (lib.empty()) return false;
    struct devices_t { char ** devices; size_t size; };
    using create_fn = int (*)(void **);
    using get_fn = int (*)(const void *, devices_t *);
    using free_devices_fn = void (*)(devices_t *);
    using free_core_fn = void (*)(void *);
#ifdef _WIN32
    void * h = (void *) LoadLibraryW(lib.wstring().c_str());
    auto sym = [h](const char * n) { return (void *) GetProcAddress((HMODULE) h, n); };
#else
    void * h = dlopen(lib.string().c_str(), RTLD_NOW | RTLD_LOCAL);
    auto sym = [h](const char * n) { return dlsym(h, n); };
#endif
    if (h == nullptr) {
        LOGW("OpenVINO: could not load %s", lib.u8string().c_str());
        return false;
    }
    auto create = (create_fn) sym("ov_core_create");
    auto get = (get_fn) sym("ov_core_get_available_devices");
    auto free_devices = (free_devices_fn) sym("ov_available_devices_free");
    auto free_core = (free_core_fn) sym("ov_core_free");
    if (!create || !get || !free_devices || !free_core) return false;
    // OpenVINO stays loaded (ggml-openvino uses it next); the core made here is only for the question.
    bool npu = false;
    void * core = nullptr;
    if (create(&core) == 0 && core != nullptr) {
        devices_t list{nullptr, 0};
        if (get(core, &list) == 0) {
            for (size_t i = 0; i < list.size; ++i) {
                LOGI("OpenVINO device: %s", list.devices[i]);
                if (std::strcmp(list.devices[i], "NPU") == 0) npu = true;
            }
            free_devices(&list);
        }
        free_core(core);
    }
    return npu;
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

// Why the NPU could not be used, when a device was found but its session did not open.
static std::string g_npu_error;

ggml_backend_dev_t npu_device() {
    // Opening the first session on the NPU loads the NPU program; on a phone without a supported
    // Snapdragon this fails (with an exception). Tried once; the session is then kept for use.
    static std::once_flag once;
    static ggml_backend_dev_t usable = nullptr;
    std::call_once(once, [] {
        for (size_t i = 0; i < ggml_backend_dev_count() && usable == nullptr; ++i) {
            ggml_backend_dev_t dev = ggml_backend_dev_get(i);
            if (!is_npu(dev)) continue;
            if (is_openvino(dev) && ggml_backend_dev_type(dev) != GGML_BACKEND_DEVICE_TYPE_GPU) continue;
            try {
                ggml_backend_t backend = ggml_backend_dev_init(dev, nullptr);
                if (backend != nullptr) {
                    ggml_backend_free(backend);
                    usable = dev;
                    LOGI("NPU ready: %s (%s)", ggml_backend_dev_name(dev), ggml_backend_dev_description(dev));
                }
            } catch (const std::exception & e) {
                LOGW("NPU %s not usable: %s", ggml_backend_dev_name(dev), e.what());
                g_npu_error = std::string(ggml_backend_dev_name(dev)) + ": " + e.what();
            } catch (...) {
                LOGW("NPU %s not usable", ggml_backend_dev_name(dev));
                g_npu_error = std::string(ggml_backend_dev_name(dev)) + ": unknown error";
            }
        }
    });
    return usable;
}

static std::string g_native_dir;
static bool g_openvino_npu = false;

std::string native_dir() { return g_native_dir; }

bool openvino_npu() { return g_openvino_npu; }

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

void prepare_whisper_gpu(int index) {
    // ggml's OpenCL backend sets up its device on first use, but reads that setup when whisper asks
    // for the buffer alignment while loading a model, before anything has used it: a crash (null
    // pointer) on Adreno GPUs. llama.cpp asks the device which operations it supports first, which
    // sets it up; do the same for the device whisper will use.
    int n = 0;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        const auto t = ggml_backend_dev_type(dev);
        if (t != GGML_BACKEND_DEVICE_TYPE_GPU && t != GGML_BACKEND_DEVICE_TYPE_IGPU) continue;
        if (n++ != index) continue;
        ggml_init_params params = { /*.mem_size =*/ 4 * ggml_tensor_overhead(), /*.mem_buffer =*/ nullptr, /*.no_alloc =*/ true };
        ggml_context * ctx = ggml_init(params);
        if (ctx == nullptr) return;
        ggml_tensor * a = ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 16);
        ggml_tensor * b = ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 16);
        ggml_backend_dev_supports_op(dev, ggml_add(ctx, a, b));
        ggml_free(ctx);
        return;
    }
}

} // namespace spraakie

static std::atomic<bool> g_initialized{false};

extern "C" JNIEXPORT void JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeInit(JNIEnv * env, jobject /*thiz*/, jstring native_lib_dir, jboolean load_gpu,
                                                 jboolean load_npu, jstring npu_program_dir, jstring log_file) {
    if (g_initialized.exchange(true)) {
        return;
    }
    if (log_file != nullptr) spraakie::open_log_file(spraakie::to_utf8(env, log_file));
    ggml_set_abort_callback(spraakie::on_ggml_abort);
    std::set_terminate(spraakie::on_terminate);
    LOGI("Spraakie native start: GPU %s, NPU %s", load_gpu ? "on" : "off", load_npu ? "on" : "off");
    llama_log_set(spraakie::android_log_callback, nullptr);
    whisper_log_set(spraakie::whisper_log_callback, nullptr);

    const std::string dir = spraakie::to_utf8(env, native_lib_dir);
    spraakie::g_native_dir = dir;
#ifdef _WIN32
    // Backends loaded from here find the libraries they need (OpenVINO, OpenCL) next to themselves.
    SetDllDirectoryW(std::filesystem::u8path(dir).wstring().c_str());
#endif
    // Only what is switched on is loaded, so a broken GPU or NPU driver cannot affect the app otherwise.
    spraakie::load_cpu_backend_only(dir);
    if (load_gpu) {
        for (const char * name : {"ggml-vulkan", "ggml-opencl", "ggml-metal"}) {
            spraakie::load_backend(dir, name);
        }
    }
    if (load_npu) {
        // Android: where the NPU driver finds the programs that run on the NPU itself (app files).
        // Desktop: where OpenVINO keeps the compiled NPU programs, so only the first use is slow.
        const std::string programs = npu_program_dir != nullptr ? spraakie::to_utf8(env, npu_program_dir) : "";
        if (!programs.empty()) {
            spraakie::set_env("GGML_HEXAGON_LIBHTP_DIR", programs);
            spraakie::set_env("GGML_OPENVINO_CACHE_DIR", programs);
        }
        spraakie::load_backend(dir, "ggml-hexagon");
        if (spraakie::openvino_has_npu(dir)) {
            spraakie::g_openvino_npu = true;
            spraakie::set_env("GGML_OPENVINO_DEVICE", "NPU");
            spraakie::load_backend(dir, "ggml-openvino");
        }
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

// Whether this build can use the NPU of Intel Core Ultra processors (OpenVINO, x64 Windows and Linux).
extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeHasOpenVino(JNIEnv * /*env*/, jobject /*thiz*/) {
#ifdef SPRAAKIE_OPENVINO
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

// Whether OpenVINO found an Intel NPU (speech recognition can then use an OpenVINO encoder).
extern "C" JNIEXPORT jboolean JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeHasOpenVinoNpu(JNIEnv * /*env*/, jobject /*thiz*/) {
    // SPRAAKIE_OPENVINO_ENCODER_DEVICE (tests only, e.g. CPU): the encoder path without an NPU.
#ifdef SPRAAKIE_OPENVINO
    if (std::getenv("SPRAAKIE_OPENVINO_ENCODER_DEVICE") != nullptr) return JNI_TRUE;
#endif
    return spraakie::openvino_npu() ? JNI_TRUE : JNI_FALSE;
}

// The NPU Spraakie can use (opens a first session on it), as shown to the user, e.g.
// "Qualcomm Hexagon (HTP0)" or "Intel(R) AI Boost (OpenVINO)"; "" when none.
extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeNpuDevice(JNIEnv * env, jobject /*thiz*/) {
    ggml_backend_dev_t dev = spraakie::npu_device();
    std::string out;
    if (dev != nullptr && spraakie::is_hexagon(dev)) {
        const std::string description = ggml_backend_dev_description(dev);
        out = "Qualcomm " + (description.empty() ? std::string("NPU") : description) + " (" + ggml_backend_dev_name(dev) + ")";
    } else if (dev != nullptr) {
        // "GGML_OPENVINO_DEVICE=NPU (selected) - Intel(R) AI Boost": the part after " - " is the NPU.
        std::string description = ggml_backend_dev_description(dev);
        const size_t dash = description.find(" - ");
        description = dash != std::string::npos ? description.substr(dash + 3) : std::string("Intel NPU");
        out = description + " (OpenVINO)";
    }
    return env->NewStringUTF(out.c_str());
}

// Why the NPU found could not be used (its session did not open); empty when it works or there is none.
extern "C" JNIEXPORT jstring JNICALL
Java_nl_spraakie_engine_NativeRuntime_nativeNpuError(JNIEnv * env, jobject /*thiz*/) {
    spraakie::npu_device();
    return env->NewStringUTF(spraakie::g_npu_error.c_str());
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
