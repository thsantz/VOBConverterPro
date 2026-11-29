cmake_minimum_required(VERSION 3.22.1)
project(ai_upscale_native LANGUAGES CXX)

add_library(ai_upscale_native SHARED native-lib.cpp)
target_compile_features(ai_upscale_native PRIVATE cxx_std_17)

find_library(dl-lib dl)
find_library(vulkan-lib vulkan)
find_library(android-lib android)
find_library(log-lib log)
target_link_libraries(ai_upscale_native PRIVATE ${dl-lib} ${vulkan-lib} ${android-lib} ${log-lib})

# The workflow stages the checksum-pinned NCNN Android Vulkan SDK here.
# Resolve the SDK's headers and archive explicitly instead of depending on
# package-config search behavior in Android's cross-compiling CMake toolchain.
set(NCNN_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/ncnn/${ANDROID_ABI}")
find_path(NCNN_INCLUDE_DIR gpu.h
    PATHS "${NCNN_ROOT}/include/ncnn"
    NO_DEFAULT_PATH
)
find_library(NCNN_LIBRARY ncnn
    PATHS "${NCNN_ROOT}/lib"
    NO_DEFAULT_PATH
)

if(NCNN_INCLUDE_DIR AND NCNN_LIBRARY)
    target_include_directories(ai_upscale_native PRIVATE "${NCNN_INCLUDE_DIR}")
    target_link_libraries(ai_upscale_native PRIVATE ${NCNN_LIBRARY})
    target_compile_definitions(ai_upscale_native PRIVATE VOB_NCNN_LINKED=1)
    message(STATUS "VOBConverterPro: NCNN linked for ${ANDROID_ABI}: ${NCNN_LIBRARY}")
else()
    message(STATUS "VOBConverterPro: NCNN SDK unavailable for ${ANDROID_ABI}; Vulkan probe only")
endif()
