// whisper.cpp's OpenVINO encoder hooks (WHISPER_USE_OPENVINO), implemented by loading
// libspraakie-openvino on first use. whisper.cpp calls these; the app decides with
// whisper_ctx_init_openvino_encoder whether a model uses them at all.

#include "jni_common.h"
#include "jni_devices.h"

#include "ggml.h"
#include "ggml-backend.h"
#include "openvino/whisper-openvino-encoder.h"

#include <atomic>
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

namespace {

using init_fn = void * (*)(const char *, const char *, const char *, int, int, char *, size_t);
using encode_fn = int (*)(void *, const float *, int, int, float *, int, int, char *, size_t);
using free_fn = void (*)(void *);

struct Api {
    init_fn init = nullptr;
    encode_fn encode = nullptr;
    free_fn free = nullptr;
};

const Api * api() {
    static std::once_flag once;
    static Api loaded;
    static bool ok = false;
    std::call_once(once, [] {
        namespace fs = std::filesystem;
#ifdef _WIN32
        const fs::path path = fs::u8path(spraakie::native_dir()) / "spraakie-openvino.dll";
        void * h = (void *) LoadLibraryW(path.wstring().c_str());
        auto sym = [h](const char * n) { return (void *) GetProcAddress((HMODULE) h, n); };
#else
        const fs::path path = fs::u8path(spraakie::native_dir()) / "libspraakie-openvino.so";
        void * h = dlopen(path.string().c_str(), RTLD_NOW | RTLD_LOCAL);
        auto sym = [h](const char * n) { return dlsym(h, n); };
#endif
        if (h == nullptr) {
            LOGW("OpenVINO encoder: could not load %s", path.u8string().c_str());
            return;
        }
        loaded.init = (init_fn) sym("spraakie_ov_encoder_init");
        loaded.encode = (encode_fn) sym("spraakie_ov_encoder_encode");
        loaded.free = (free_fn) sym("spraakie_ov_encoder_free");
        ok = loaded.init && loaded.encode && loaded.free;
    });
    return ok ? &loaded : nullptr;
}

thread_local int g_next_mels = 80;
std::atomic<bool> g_failed{false};

} // namespace

namespace spraakie {

void openvino_encoder_set_mels(int n_mels) { g_next_mels = n_mels; }

bool openvino_encoder_take_failed() { return g_failed.exchange(false); }

} // namespace spraakie

struct whisper_openvino_context {
    void * encoder = nullptr;
};

whisper_openvino_context * whisper_openvino_init(const char * path_model, const char * device, const char * cache_dir) {
    const Api * a = api();
    if (a == nullptr) return nullptr;
    char error[512] = {0};
    // One 30-second window: 3000 mel frames (whisper.cpp's encoder input without audio_ctx).
    void * encoder = a->init(path_model, device, cache_dir, g_next_mels, 3000, error, sizeof(error));
    if (encoder == nullptr) {
        LOGW("OpenVINO encoder: %s on %s failed: %s", path_model, device, error);
        return nullptr;
    }
    return new whisper_openvino_context{encoder};
}

void whisper_openvino_free(whisper_openvino_context * ctx) {
    if (ctx == nullptr) return;
    if (const Api * a = api()) a->free(ctx->encoder);
    delete ctx;
}

int whisper_openvino_encode(whisper_openvino_context * ctx, ggml_tensor * mel, ggml_tensor * out) {
    const Api * a = api();
    // whisper.cpp ignores the result, so a failure is also remembered for the app to see.
    if (ctx == nullptr || a == nullptr || mel == nullptr || out == nullptr || mel->type != GGML_TYPE_F32 ||
        out->type != GGML_TYPE_F32 || !ggml_is_contiguous(mel) || !ggml_is_contiguous(out)) {
        g_failed = true;
        return 0;
    }
    char error[512] = {0};
    // The tensors may live in GPU memory: copied through host memory. ggml: ne[0] is the fastest
    // dimension, so mel is [n_mels][frames] and out is [n_ctx][n_state].
    std::vector<float> in((size_t) ggml_nelements(mel));
    std::vector<float> result((size_t) ggml_nelements(out));
    ggml_backend_tensor_get(mel, in.data(), 0, ggml_nbytes(mel));
    const int ok = a->encode(ctx->encoder, in.data(), (int) mel->ne[1], (int) mel->ne[0],
                             result.data(), (int) out->ne[1], (int) out->ne[0], error, sizeof(error));
    if (!ok) {
        LOGW("OpenVINO encoder: encoding failed: %s", error);
        g_failed = true;
        return 0;
    }
    ggml_backend_tensor_set(out, result.data(), 0, ggml_nbytes(out));
    return ok;
}
