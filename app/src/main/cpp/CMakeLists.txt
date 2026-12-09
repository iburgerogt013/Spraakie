cmake_minimum_required(VERSION 3.22.1)
project(spraakie LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

# ---------------------------------------------------------------------------
# Pinned upstream sources. Both are fetched with git at configure time.
# llama.cpp provides ggml; whisper.cpp is compiled against that same ggml so
# the app ships a single copy of the inference runtime.
# ---------------------------------------------------------------------------
set(SPRAAKIE_LLAMA_TAG   "v1.1.1")
set(SPRAAKIE_WHISPER_TAG "v1.9.6")

FetchContent_Declare(llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG        ${SPRAAKIE_LLAMA_TAG}
    GIT_SHALLOW    TRUE
    GIT_PROGRESS   TRUE)

FetchContent_Declare(whisper_cpp
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG        ${SPRAAKIE_WHISPER_TAG}
    GIT_SHALLOW    TRUE
    GIT_PROGRESS   TRUE)

# OpenMP gives the best thread scheduling on ARM phones; the emulator ABI uses ggml's own threadpool.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_OPENMP ON CACHE BOOL "" FORCE)
else()
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
endif()

# llama.cpp (+ ggml): builds libllama.so, libggml*.so and the CPU backend variants.
FetchContent_MakeAvailable(llama_cpp)

# whisper.cpp: only the sources are needed, it is built below against llama.cpp's ggml.
FetchContent_GetProperties(whisper_cpp)
if(NOT whisper_cpp_POPULATED)
    if(POLICY CMP0169)
        cmake_policy(SET CMP0169 OLD)
    endif()
    FetchContent_Populate(whisper_cpp)
endif()

add_library(whisper STATIC
    ${whisper_cpp_SOURCE_DIR}/src/whisper.cpp
    ${whisper_cpp_SOURCE_DIR}/src/aneforge/whisper-aneforge.cpp)
target_include_directories(whisper PUBLIC
    ${whisper_cpp_SOURCE_DIR}/include
    ${whisper_cpp_SOURCE_DIR}/src)
target_compile_definitions(whisper PRIVATE WHISPER_VERSION="${SPRAAKIE_WHISPER_TAG}")
set_target_properties(whisper PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_compile_options(whisper PRIVATE -O3 -w)
target_link_libraries(whisper PUBLIC ggml)

# ---------------------------------------------------------------------------
# JNI bridge
# ---------------------------------------------------------------------------
add_library(spraakie SHARED
    jni_common.cpp
    jni_strings.cpp
    whisper_jni.cpp
    llama_jni.cpp)

target_compile_definitions(spraakie PRIVATE
    SPRAAKIE_LLAMA_VERSION="${SPRAAKIE_LLAMA_TAG}"
    SPRAAKIE_WHISPER_VERSION="${SPRAAKIE_WHISPER_TAG}")

target_link_libraries(spraakie PRIVATE whisper llama ggml android log)
target_link_options(spraakie PRIVATE "-Wl,-z,max-page-size=16384")

# ---------------------------------------------------------------------------
# Speaker diarization (who spoke when): a separate library on top of the prebuilt
# sherpa-onnx C API (+ onnxruntime). Gradle downloads those prebuilt libraries and passes
# their directory in SPRAAKIE_SHERPA_LIB_DIR. Kept apart from libspraakie so that speech
# recognition and summaries keep working even if this runtime fails to load.
# ---------------------------------------------------------------------------
if(NOT SPRAAKIE_SHERPA_LIB_DIR)
    message(FATAL_ERROR "SPRAAKIE_SHERPA_LIB_DIR is not set (Gradle passes it)")
endif()
add_library(sherpa_onnx_c_api SHARED IMPORTED)
set_target_properties(sherpa_onnx_c_api PROPERTIES
    IMPORTED_LOCATION ${SPRAAKIE_SHERPA_LIB_DIR}/${ANDROID_ABI}/libsherpa-onnx-c-api.so)

add_library(spraakie-diarize SHARED diarize_jni.cpp jni_strings.cpp)
target_link_libraries(spraakie-diarize PRIVATE sherpa_onnx_c_api log)
target_link_options(spraakie-diarize PRIVATE "-Wl,-z,max-page-size=16384")
