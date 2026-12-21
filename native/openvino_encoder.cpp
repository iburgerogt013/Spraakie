// libspraakie-openvino: whisper's audio encoder on the NPU of Intel Core Ultra processors, through
// OpenVINO. A separate library, loaded only when the NPU is used for speech recognition (see
// whisper_openvino_bridge.cpp), so that the app never loads OpenVINO otherwise.
//
// The encoder is the ONNX export of the whisper model's encoder (onnx-community on Hugging Face):
// input "input_features" [batch, n_mels, frames], output "last_hidden_state" [batch, 1500, n_state],
// the same computation as whisper.cpp's own encoder. The NPU needs fixed shapes, so the input is
// fixed at one 30-second window. Compiled programs are kept in the cache folder.

#include <openvino/openvino.hpp>

#include <cstdio>
#include <cstring>
#include <exception>
#include <string>

#ifdef _WIN32
#define SPRAAKIE_OV_API extern "C" __declspec(dllexport)
#else
#define SPRAAKIE_OV_API extern "C" __attribute__((visibility("default")))
#endif

namespace {

struct Encoder {
    ov::InferRequest request;
    int n_mels = 0;
    int n_frames = 0;
};

void set_error(char * error, size_t error_size, const char * message) {
    if (error != nullptr && error_size > 0) {
        std::snprintf(error, error_size, "%s", message);
    }
}

} // namespace

// Reads and compiles the encoder for `device` (e.g. "NPU"). Returns nullptr on failure, with the
// reason in `error`.
SPRAAKIE_OV_API void * spraakie_ov_encoder_init(const char * model_path, const char * device, const char * cache_dir,
                                                int n_mels, int n_frames, char * error, size_t error_size) {
    try {
        ov::Core core;
        if (cache_dir != nullptr && cache_dir[0] != '\0') {
            core.set_property(ov::cache_dir(cache_dir));
        }
        std::shared_ptr<ov::Model> model = core.read_model(model_path);
        if (model->inputs().size() != 1 || model->outputs().empty()) {
            set_error(error, error_size, "unexpected encoder inputs or outputs");
            return nullptr;
        }
        model->reshape(ov::PartialShape{1, n_mels, n_frames});
        ov::CompiledModel compiled = core.compile_model(model, device);
        auto * encoder = new Encoder();
        encoder->request = compiled.create_infer_request();
        encoder->n_mels = n_mels;
        encoder->n_frames = n_frames;
        return encoder;
    } catch (const std::exception & e) {
        set_error(error, error_size, e.what());
    } catch (...) {
        set_error(error, error_size, "unknown error");
    }
    return nullptr;
}

// mel: [n_mels][n_frames] floats (row-major). out: [n_ctx][n_state] floats. Returns 1 on success.
SPRAAKIE_OV_API int spraakie_ov_encoder_encode(void * handle, const float * mel, int n_mels, int n_frames,
                                               float * out, int n_ctx, int n_state, char * error, size_t error_size) {
    auto * encoder = static_cast<Encoder *>(handle);
    if (encoder == nullptr || mel == nullptr || out == nullptr) return 0;
    if (n_mels != encoder->n_mels || n_frames != encoder->n_frames) {
        set_error(error, error_size, "unexpected mel shape");
        return 0;
    }
    try {
        ov::Tensor input(ov::element::f32, ov::Shape{1, (size_t) n_mels, (size_t) n_frames}, const_cast<float *>(mel));
        encoder->request.set_input_tensor(input);
        encoder->request.infer();
        const ov::Tensor output = encoder->request.get_output_tensor(0);
        const ov::Shape shape = output.get_shape();
        if (output.get_element_type() != ov::element::f32 || shape.size() != 3 || shape[1] != (size_t) n_ctx ||
            shape[2] != (size_t) n_state) {
            set_error(error, error_size, "unexpected encoder output shape");
            return 0;
        }
        std::memcpy(out, output.data<const float>(), sizeof(float) * (size_t) n_ctx * (size_t) n_state);
        return 1;
    } catch (const std::exception & e) {
        set_error(error, error_size, e.what());
    } catch (...) {
        set_error(error, error_size, "unknown error");
    }
    return 0;
}

SPRAAKIE_OV_API void spraakie_ov_encoder_free(void * handle) {
    delete static_cast<Encoder *>(handle);
}
