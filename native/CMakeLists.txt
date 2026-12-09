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
        # Apple GPUs via Metal, with the shaders embedded in the library.
        set(GGML_METAL ON CACHE BOOL "" FORCE)
        set(GGML_METAL_EMBED_LIBRARY ON CACHE BOOL "" FORCE)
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
if(MSVC)
    target_compile_options(whisper PRIVATE /O2 /w)
else()
    target_compile_options(whisper PRIVATE -O3 -w)
endif()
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
