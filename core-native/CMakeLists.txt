cmake_minimum_required(VERSION 3.22.1)
project(emberfrost_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

option(EMBERFROST_BUILD_ANDROID "Build Android JNI shared library" OFF)
option(EMBERFROST_BUILD_TESTS "Build host C++20 unit tests" OFF)

set(CORE_SOURCES
    src/main/cpp/alignment/intrinsics.cpp
    src/main/cpp/alignment/gyro_integrator.cpp
    src/main/cpp/alignment/rolling_shutter.cpp
    src/main/cpp/alignment/tile_aligner.cpp
    src/main/cpp/hdr/raw_linearize.cpp
    src/main/cpp/hdr/radiance_merge.cpp
    src/main/cpp/color/oklab_lut.cpp
    src/main/cpp/color/color_calibration.cpp
    src/main/cpp/color/lateral_ca.cpp
    src/main/cpp/color/camera_dng_profile.cpp
    src/main/cpp/bayer/malvar_demosaic.cpp
    src/main/cpp/bayer/bayer_kernel_merge.cpp
    src/main/cpp/bayer/hot_pixel_filter.cpp
    src/main/cpp/bayer/dark_frame_sub.cpp
    src/main/cpp/math/guided_filter.cpp
    src/main/cpp/nature/virtual_gnd.cpp
    src/main/cpp/nature/focus_stack.cpp
    src/main/cpp/nature/virtual_nd.cpp
    src/main/cpp/nature/panorama_stitcher.cpp
    src/main/cpp/search/neon_vector_search.cpp
    src/main/cpp/darkroom/patchmatch_heal.cpp
    src/main/cpp/darkroom/darkroom_color_ops.cpp
    src/main/cpp/video/smpte_timecode.cpp
    src/main/cpp/video/isobmff_muxer_patcher.cpp
    src/main/cpp/video/audio_dsp.cpp
    src/main/cpp/jni/computational_bridge.cpp
)

add_library(emberfrost_core STATIC ${CORE_SOURCES})
target_include_directories(emberfrost_core PUBLIC src/main/cpp)
target_compile_features(emberfrost_core PUBLIC cxx_std_20)

if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
    target_compile_options(emberfrost_core PRIVATE -O3 -ffast-math -fno-finite-math-only)
else()
    target_compile_options(emberfrost_core PRIVATE -O2 -Wall -Wextra -Wpedantic)
endif()

if(EMBERFROST_BUILD_ANDROID OR ANDROID)
    add_library(emberfrost_native SHARED
        src/main/cpp/jni/emberfrost_jni.cpp
    )
    target_link_libraries(emberfrost_native PRIVATE emberfrost_core log android)
    target_link_options(emberfrost_native PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,relro" "-Wl,-z,now")
    target_compile_features(emberfrost_native PRIVATE cxx_std_20)
endif()

if(EMBERFROST_BUILD_TESTS)
    enable_testing()
    add_executable(emberfrost_native_tests
        tests/test_main.cpp
    )
    target_link_libraries(emberfrost_native_tests PRIVATE emberfrost_core)
    target_compile_features(emberfrost_native_tests PRIVATE cxx_std_20)
    add_test(NAME emberfrost_native_tests COMMAND emberfrost_native_tests)
endif()
