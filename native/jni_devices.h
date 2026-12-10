#pragma once

// Choosing the devices (GPU, NPU) for llama.cpp. Only for code that links against ggml.

#include "ggml-backend.h"

#include <string>
#include <vector>

namespace spraakie {

// The GPUs llama should use (as llama.cpp picks by default, without the NPU); empty when none.
std::vector<ggml_backend_dev_t> gpu_devices();

// The NPU (Hexagon on Snapdragon phones, Intel NPU via OpenVINO) when it was loaded and a session
// on it opens; else nullptr.
ggml_backend_dev_t npu_device();

// The folder with the native libraries (as given to nativeInit).
std::string native_dir();

// Whether OpenVINO found an Intel NPU (only looked for when the NPU is switched on).
bool openvino_npu();

// whisper's OpenVINO encoder (whisper_openvino_bridge.cpp): the number of mel bands of the model
// whose encoder is set up next, and whether an encoding failed since the last call.
void openvino_encoder_set_mels(int n_mels);
bool openvino_encoder_take_failed();

} // namespace spraakie
