cmake_minimum_required(VERSION 3.22.1)
project(ai_upscale_native LANGUAGES CXX)

add_library(ai_upscale_native SHARED native-lib.cpp)
target_compile_features(ai_upscale_native PRIVATE cxx_std_17)

find_library(dl-lib dl)
find_library(vulkan-lib vulkan)
find_library(android-lib android)
find_library(log-lib log)
target_link_libraries(ai_upscale_native PRIVATE ${dl-lib} ${vulkan-lib} ${android-lib} ${log-lib})

# The CI pipeline stages the checksum-pinned Android NCNN SDK here.
# Keep non-ARM64 builds functional without claiming NCNN support.
set(NCNN_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/ncnn/${ANDROID_ABI}")
if(EXISTS "${NCNN_ROOT}/lib/cmake/ncnn/ncnnConfig.cmake")
    find_package(ncnn CONFIG REQUIRED PATHS "${NCNN_ROOT}/lib/cmake/ncnn" NO_DEFAULT_PATH)
    target_link_libraries(ai_upscale_native PRIVATE ncnn)
    target_compile_definitions(ai_upscale_native PRIVATE VOB_NCNN_LINKED=1)
    message(STATUS "VOBConverterPro: NCNN linked for ${ANDROID_ABI}")
else()
    message(STATUS "VOBConverterPro: NCNN SDK unavailable for ${ANDROID_ABI}; Vulkan probe only")
endif()
