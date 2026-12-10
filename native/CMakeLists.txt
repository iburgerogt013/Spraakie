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

# OpenMP gives the best thread scheduling on ARM phones; elsewhere (emulator, desktop) ggml's own
# threadpool is used, so no OpenMP runtime has to be shipped with the desktop app.
if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_OPENMP ON CACHE BOOL "" FORCE)
else()
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
endif()

if(NOT ANDROID)
    # Desktop: one build runs on every CPU of the architecture. ggml builds CPU variants (from old
    # SSE4.2/armv8.0 up to AVX-512/armv9) as separate libraries and picks the best one at runtime.
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
    if(WIN32 AND CMAKE_SYSTEM_PROCESSOR MATCHES "^(ARM64|arm64|aarch64)$")
        # ggml has no CPU variant list for Windows on ARM: build one backend for the baseline that
        # every Windows ARM laptop has (Snapdragon 8cx/SQ1 onwards: ARMv8.2 with dot product).
        set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
        set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod" CACHE STRING "" FORCE)
    endif()
    if(APPLE)
        set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE) # not supported for Apple targets
    endif()
    # Libraries find each other next to themselves.
    if(APPLE)
        set(CMAKE_INSTALL_RPATH "@loader_path")
    else()
        set(CMAKE_INSTALL_RPATH "$ORIGIN")
    endif()
    set(CMAKE_BUILD_WITH_INSTALL_RPATH ON)
    # One file per library (no libfoo.1.dylib / libfoo.so.1 version links) to keep the packages small.
    set(CMAKE_PLATFORM_NO_VERSIONED_SONAME ON)
    find_package(JNI REQUIRED)
endif()

# ---------------------------------------------------------------------------
# GPU backends. Each is a separate library that ggml loads at startup; when a computer has no
# suitable GPU or driver, that library simply does not load and the CPU is used.
#   macOS (Apple chip):           Metal
#   Windows x64, Linux:           Vulkan (NVIDIA, AMD, Intel)
#   Windows ARM64, Android arm64: OpenCL with the Adreno-optimised kernels (Snapdragon)
# -DSPRAAKIE_GPU=OFF builds without (e.g. on a machine without the Vulkan SDK).
# ---------------------------------------------------------------------------
option(SPRAAKIE_GPU "Build the GPU backends" ON)
set(SPRAAKIE_OPENCL OFF)
if(SPRAAKIE_GPU)
    string(TOLOWER "${CMAKE_SYSTEM_PROCESSOR}" SPRAAKIE_CPU)
    if(APPLE)
        # Metal, with the shaders embedded. Intel Macs: their GPUs are usually slower than the CPU here.
        if(CMAKE_OSX_ARCHITECTURES MATCHES "arm64" OR (NOT CMAKE_OSX_ARCHITECTURES AND SPRAAKIE_CPU MATCHES "^(arm64|aarch64)$"))
            set(GGML_METAL ON CACHE BOOL "" FORCE)
            set(GGML_METAL_EMBED_LIBRARY ON CACHE BOOL "" FORCE)
        else()
            set(GGML_METAL OFF CACHE BOOL "" FORCE)
        endif()
    elseif(ANDROID)
        if(ANDROID_ABI STREQUAL "arm64-v8a")
            set(SPRAAKIE_OPENCL ON)
        endif()
    elseif(WIN32 AND SPRAAKIE_CPU MATCHES "^(arm64|aarch64)$")
        set(SPRAAKIE_OPENCL ON)
    else()
        set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    endif()
elseif(APPLE)
    set(GGML_METAL OFF CACHE BOOL "" FORCE)
endif()

# ---------------------------------------------------------------------------
# NPU on x64 Windows and Linux: the NPU of Intel Core Ultra processors via ggml-openvino. Needs the
# OpenVINO runtime at build time (-DOpenVINO_DIR=<openvino>/cmake, e.g. from the openvino package
# on PyPI); the app ships the OpenVINO core, its C API (used to find the NPU) and the NPU plugin.
# ---------------------------------------------------------------------------
option(SPRAAKIE_NPU "Build the NPU support" ON)
set(SPRAAKIE_OPENVINO OFF)
string(TOLOWER "${CMAKE_SYSTEM_PROCESSOR}" SPRAAKIE_CPU_ARCH)
if(SPRAAKIE_NPU AND OpenVINO_DIR AND (WIN32 OR (UNIX AND NOT APPLE AND NOT ANDROID))
        AND SPRAAKIE_CPU_ARCH MATCHES "^(x86_64|amd64)$")
    set(SPRAAKIE_OPENVINO ON)
    set(GGML_OPENVINO ON CACHE BOOL "" FORCE)
    message(STATUS "Intel NPU: OpenVINO from ${OpenVINO_DIR}")
endif()

if(SPRAAKIE_OPENCL OR SPRAAKIE_OPENVINO)
    # OpenCL headers + the Khronos ICD loader (Apache 2.0), built with the same toolchain. ggml links
    # against the loader; Windows ships it as OpenCL.dll next to the app (it finds the Qualcomm driver),
    # Android uses the phone's own libOpenCL.so instead (the loader is left out of the app).
    # ggml-openvino links OpenCL too (for Intel GPUs); the loader is shipped with it.
    FetchContent_Declare(opencl_headers
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-Headers.git
        GIT_TAG        v2026.05.29
        GIT_SHALLOW    TRUE)
    FetchContent_Declare(opencl_icd_loader
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-ICD-Loader.git
        GIT_TAG        v2026.05.29
        GIT_SHALLOW    TRUE)
    set(OPENCL_HEADERS_BUILD_TESTING OFF CACHE BOOL "" FORCE)
    set(OPENCL_ICD_LOADER_BUILD_TESTING OFF CACHE BOOL "" FORCE)
    set(OPENCL_ICD_LOADER_BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
    set(ENABLE_OPENCL_LAYERINFO OFF CACHE BOOL "" FORCE)
    FetchContent_MakeAvailable(opencl_headers opencl_icd_loader)
    # Point ggml's find_package(OpenCL) at these: it then links the loader target directly.
    set(OpenCL_INCLUDE_DIR "${opencl_headers_SOURCE_DIR}" CACHE PATH "" FORCE)
    set(OpenCL_LIBRARY OpenCL CACHE STRING "" FORCE)
endif()
if(SPRAAKIE_OPENVINO)
    # OpenVINO's GPU headers, included by ggml-openvino, need the OpenCL C++ bindings (header only).
    FetchContent_Declare(opencl_clhpp
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-CLHPP.git
        GIT_TAG        v2026.05.29
        GIT_SHALLOW    TRUE
        SOURCE_SUBDIR  headers-only) # no such folder: only download, do not build its tests and docs
    FetchContent_MakeAvailable(opencl_clhpp)
endif()
if(SPRAAKIE_OPENCL)
    set(GGML_OPENCL ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_EMBED_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_USE_ADRENO_KERNELS ON CACHE BOOL "" FORCE)
    # Qualcomm's precompiled kernel library has its own licence: not used.
    set(GGML_OPENCL_USE_ADRENO_BIN_KERNELS OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL_ADRENO_BIN_KERNELS_FETCH OFF CACHE BOOL "" FORCE)
endif()

# ---------------------------------------------------------------------------
# NPU on Android: the Hexagon NPU of Snapdragon phones (8 Gen 2 and newer) via ggml-hexagon. Needs
# Qualcomm's Hexagon SDK at build time (-DHEXAGON_SDK_ROOT=...; without it the app is built without
# NPU support). Builds libggml-hexagon.so (loaded only when the NPU is switched on) and the programs
# that run on the NPU itself (libggml-htp-v73…v85.so, one per Hexagon generation), which the app
# ships as assets and hands to the NPU driver at runtime.
# ---------------------------------------------------------------------------
set(SPRAAKIE_HEXAGON OFF)
if(SPRAAKIE_NPU AND ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a" AND HEXAGON_SDK_ROOT)
    set(SPRAAKIE_HEXAGON ON)
    set(GGML_HEXAGON ON CACHE BOOL "" FORCE)
    set(PREBUILT_LIB_DIR "android_aarch64" CACHE STRING "" FORCE)
    if(NOT HEXAGON_TOOLS_ROOT)
        file(GLOB SPRAAKIE_HEXAGON_TOOLS LIST_DIRECTORIES true "${HEXAGON_SDK_ROOT}/tools/HEXAGON_Tools/*")
        list(GET SPRAAKIE_HEXAGON_TOOLS 0 SPRAAKIE_HEXAGON_TOOLS_DIR)
        set(HEXAGON_TOOLS_ROOT "${SPRAAKIE_HEXAGON_TOOLS_DIR}" CACHE PATH "" FORCE)
    endif()
    message(STATUS "Hexagon NPU: SDK ${HEXAGON_SDK_ROOT}, tools ${HEXAGON_TOOLS_ROOT}")
endif()

# llama.cpp (+ ggml): builds libllama.so, libggml*.so and the CPU and GPU backends.
FetchContent_MakeAvailable(llama_cpp)

if(SPRAAKIE_OPENVINO)
    target_include_directories(ggml-openvino PRIVATE "${opencl_clhpp_SOURCE_DIR}/include")
    target_compile_definitions(ggml-openvino PRIVATE CL_HPP_TARGET_OPENCL_VERSION=300 CL_HPP_MINIMUM_OPENCL_VERSION=120)
endif()

if(SPRAAKIE_HEXAGON)
    # Copy the NPU programs to where Gradle picks them up as assets (SPRAAKIE_HTP_OUT_DIR).
    set(SPRAAKIE_HTP_DIR "${llama_cpp_BINARY_DIR}/ggml/src/ggml-hexagon")
    set(SPRAAKIE_HTP_VERSIONS v73 v75 v79 v81 v85)
    set(SPRAAKIE_HTP_FILES)
    foreach(V ${SPRAAKIE_HTP_VERSIONS})
        list(APPEND SPRAAKIE_HTP_FILES "${SPRAAKIE_HTP_DIR}/libggml-htp-${V}.so")
    endforeach()
    add_custom_target(spraakie_htp ALL
        COMMAND ${CMAKE_COMMAND} -E make_directory "${SPRAAKIE_HTP_OUT_DIR}"
        COMMAND ${CMAKE_COMMAND} -E copy_if_different ${SPRAAKIE_HTP_FILES} "${SPRAAKIE_HTP_OUT_DIR}"
        COMMENT "Copying the Hexagon NPU programs to ${SPRAAKIE_HTP_OUT_DIR}")
    foreach(V ${SPRAAKIE_HTP_VERSIONS})
        add_dependencies(spraakie_htp htp-${V})
    endforeach()
    add_dependencies(spraakie_htp ggml-hexagon)
endif()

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
if(MSVC)
    target_compile_options(whisper PRIVATE /O2 /w)
else()
    target_compile_options(whisper PRIVATE -O3 -w)
endif()
target_link_libraries(whisper PUBLIC ggml)

# ---------------------------------------------------------------------------
# NPU: on Macs with an Apple chip whisper can run its audio encoder with Core ML, which uses the
# Neural Engine. It does so only when a converted encoder (ggml-<model>-encoder.mlmodelc, an
# optional download in the app) sits next to the model; otherwise it uses the normal encoder.
# (SPRAAKIE_NPU, see above).
# ---------------------------------------------------------------------------
set(SPRAAKIE_COREML OFF)
if(SPRAAKIE_NPU AND APPLE AND NOT IOS)
    string(TOLOWER "${CMAKE_SYSTEM_PROCESSOR}" SPRAAKIE_HOST_CPU)
    if(CMAKE_OSX_ARCHITECTURES MATCHES "arm64" OR (NOT CMAKE_OSX_ARCHITECTURES AND SPRAAKIE_HOST_CPU MATCHES "^(arm64|aarch64)$"))
        set(SPRAAKIE_COREML ON)
    endif()
endif()
if(SPRAAKIE_COREML)
    # No enable_language(OBJC OBJCXX): CMake then builds .m files with the C rules and .mm files with
    # the C++ rules, as for ggml-metal's .m files, and clang recognises Objective-C(++) by the
    # extension. Enabling OBJC here, after llama.cpp was added, would leave ggml-metal's .m files
    # without compile rules ("CMAKE_OBJC_COMPILE_OBJECT" missing).
    set(SPRAAKIE_COREML_SOURCES
        ${whisper_cpp_SOURCE_DIR}/src/coreml/whisper-compat.m
        ${whisper_cpp_SOURCE_DIR}/src/coreml/whisper-encoder.mm
        ${whisper_cpp_SOURCE_DIR}/src/coreml/whisper-encoder-impl.m)
    add_library(whisper_coreml STATIC ${SPRAAKIE_COREML_SOURCES})
    target_include_directories(whisper_coreml PUBLIC ${whisper_cpp_SOURCE_DIR}/src)
    target_compile_options(whisper_coreml PRIVATE -fobjc-arc -w)
    set_target_properties(whisper_coreml PROPERTIES POSITION_INDEPENDENT_CODE ON)
    target_link_libraries(whisper_coreml PUBLIC "-framework Foundation" "-framework CoreML")
    target_compile_definitions(whisper PRIVATE WHISPER_USE_COREML WHISPER_COREML_ALLOW_FALLBACK)
    target_link_libraries(whisper PRIVATE whisper_coreml)
endif()

# ---------------------------------------------------------------------------
# JNI bridge
# ---------------------------------------------------------------------------
add_library(spraakie SHARED
    jni_common.cpp
    jni_strings.cpp
    whisper_jni.cpp
    llama_jni.cpp)

target_compile_definitions(spraakie PRIVATE
    SPRAAKIE_FILE_LOG
    SPRAAKIE_LLAMA_VERSION="${SPRAAKIE_LLAMA_TAG}"
    SPRAAKIE_WHISPER_VERSION="${SPRAAKIE_WHISPER_TAG}")
if(SPRAAKIE_COREML)
    target_compile_definitions(spraakie PRIVATE SPRAAKIE_COREML)
endif()
if(SPRAAKIE_OPENVINO)
    target_compile_definitions(spraakie PRIVATE SPRAAKIE_OPENVINO)
    add_dependencies(spraakie ggml-openvino spraakie-openvino)
    # whisper's encoder on the Intel NPU: whisper.cpp's OpenVINO hooks, implemented in the bridge,
    # which loads libspraakie-openvino (linked against OpenVINO) only when the NPU is used.
    target_compile_definitions(whisper PRIVATE WHISPER_USE_OPENVINO)
    target_sources(spraakie PRIVATE whisper_openvino_bridge.cpp)
    target_include_directories(spraakie PRIVATE ${whisper_cpp_SOURCE_DIR}/src)
    find_package(OpenVINO REQUIRED COMPONENTS Runtime)
    add_library(spraakie-openvino SHARED openvino_encoder.cpp)
    target_link_libraries(spraakie-openvino PRIVATE openvino::runtime)
endif()
if(SPRAAKIE_HEXAGON)
    target_compile_definitions(spraakie PRIVATE SPRAAKIE_HEXAGON)
    add_dependencies(spraakie spraakie_htp)
endif()

target_link_libraries(spraakie PRIVATE whisper llama ggml)
if(ANDROID)
    target_link_libraries(spraakie PRIVATE android log)
    target_link_options(spraakie PRIVATE "-Wl,-z,max-page-size=16384")
else()
    target_include_directories(spraakie PRIVATE ${JNI_INCLUDE_DIRS})

    # Desktop audio file decoding (Android uses MediaCodec): miniaudio + the OS decoders.
    FetchContent_Declare(miniaudio
        GIT_REPOSITORY https://github.com/mackron/miniaudio.git
        GIT_TAG        0.11.26
        GIT_SHALLOW    TRUE)
    FetchContent_GetProperties(miniaudio)
    if(NOT miniaudio_POPULATED)
        FetchContent_Populate(miniaudio)
    endif()
    target_sources(spraakie PRIVATE audio_decode.cpp)
    target_include_directories(spraakie PRIVATE ${miniaudio_SOURCE_DIR})
    if(MSVC)
        set_source_files_properties(audio_decode.cpp PROPERTIES COMPILE_OPTIONS "/w")
    else()
        set_source_files_properties(audio_decode.cpp PROPERTIES COMPILE_OPTIONS "-w")
    endif()
    if(WIN32)
        target_link_libraries(spraakie PRIVATE mfplat mfreadwrite mfuuid ole32)
    elseif(APPLE)
        target_link_libraries(spraakie PRIVATE "-framework AudioToolbox" "-framework CoreFoundation")
    endif()
endif()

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
if(ANDROID)
    set_target_properties(sherpa_onnx_c_api PROPERTIES
        IMPORTED_LOCATION ${SPRAAKIE_SHERPA_LIB_DIR}/${ANDROID_ABI}/libsherpa-onnx-c-api.so)
elseif(WIN32)
    set_target_properties(sherpa_onnx_c_api PROPERTIES
        IMPORTED_LOCATION ${SPRAAKIE_SHERPA_LIB_DIR}/sherpa-onnx-c-api.dll
        IMPORTED_IMPLIB ${SPRAAKIE_SHERPA_LIB_DIR}/sherpa-onnx-c-api.lib)
elseif(APPLE)
    set_target_properties(sherpa_onnx_c_api PROPERTIES
        IMPORTED_LOCATION ${SPRAAKIE_SHERPA_LIB_DIR}/libsherpa-onnx-c-api.dylib)
else()
    set_target_properties(sherpa_onnx_c_api PROPERTIES
        IMPORTED_LOCATION ${SPRAAKIE_SHERPA_LIB_DIR}/libsherpa-onnx-c-api.so)
endif()

add_library(spraakie-diarize SHARED diarize_jni.cpp jni_strings.cpp)
target_link_libraries(spraakie-diarize PRIVATE sherpa_onnx_c_api)
if(ANDROID)
    target_link_libraries(spraakie-diarize PRIVATE log)
    target_link_options(spraakie-diarize PRIVATE "-Wl,-z,max-page-size=16384")
else()
    target_include_directories(spraakie-diarize PRIVATE ${JNI_INCLUDE_DIRS})
endif()
