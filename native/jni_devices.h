#pragma once

// Choosing the devices (GPU, NPU) for llama.cpp. Only for code that links against ggml.

#include "ggml-backend.h"

#include <vector>

namespace spraakie {

// The GPUs llama should use (as llama.cpp picks by default, without the NPU); empty when none.
std::vector<ggml_backend_dev_t> gpu_devices();

// The NPU (Hexagon on Snapdragon phones) when it was loaded and a session on it opens; else nullptr.
ggml_backend_dev_t npu_device();

} // namespace spraakie
