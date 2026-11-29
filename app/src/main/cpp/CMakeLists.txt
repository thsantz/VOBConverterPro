cmake_minimum_required(VERSION 3.22.1)
project(ai_upscale_native LANGUAGES CXX)

add_library(ai_upscale_native SHARED native-lib.cpp vulkan-probe.cpp)
target_compile_features(ai_upscale_native PRIVATE cxx_std_17)
# The JNI bridge catches allocation and inference exceptions; NCNN itself remains built with its upstream flags.
target_compile_options(ai_upscale_native PRIVATE -fexceptions)

find_library(dl-lib dl)
find_library(vulkan-lib vulkan)
find_library(android-lib android)
find_library(log-lib log)
target_link_libraries(ai_upscale_native PRIVATE ${dl-lib} ${vulkan-lib} ${android-lib} ${log-lib})

# The workflow stages the checksum-pinned NCNN Android Vulkan SDK here.
set(NCNN_ROOT "${CMAKE_CURRENT_LIST_DIR}/third_party/ncnn/${ANDROID_ABI}")
set(ncnn_DIR "${NCNN_ROOT}/lib/cmake/ncnn")
if(NOT EXISTS "${ncnn_DIR}/ncnnConfig.cmake")
    message(FATAL_ERROR "NCNN CMake package missing: ${ncnn_DIR}/ncnnConfig.cmake")
endif()
find_package(ncnn CONFIG REQUIRED NO_DEFAULT_PATH)
# The packaged NCNN target propagates -fno-exceptions to consumers. Remove only
# that inherited flag so the JNI boundary can catch allocation/inference errors.
get_target_property(NCNN_CONSUMER_OPTIONS ncnn INTERFACE_COMPILE_OPTIONS)
if(NCNN_CONSUMER_OPTIONS)
    list(FILTER NCNN_CONSUMER_OPTIONS EXCLUDE REGEX "^-fno-exceptions$")
    set_target_properties(ncnn PROPERTIES INTERFACE_COMPILE_OPTIONS "${NCNN_CONSUMER_OPTIONS}")
endif()

set(NCNN_INCLUDE_DIR "${NCNN_ROOT}/include/ncnn")
if(NOT EXISTS "${NCNN_INCLUDE_DIR}/gpu.h")
    message(FATAL_ERROR "NCNN headers missing from ${NCNN_INCLUDE_DIR}")
endif()
message(STATUS "VOBConverterPro NCNN_ROOT=${NCNN_ROOT}")
message(STATUS "VOBConverterPro NCNN imported target: ncnn")

if(TARGET ncnn AND NCNN_INCLUDE_DIR)
    find_program(GLSLANGVALIDATOR_EXECUTABLE glslangValidator REQUIRED)
    set(REALESRGAN_DIR "${CMAKE_CURRENT_LIST_DIR}/third_party/realesrgan")
    set(REALESRGAN_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/realesrgan_shaders")
    file(MAKE_DIRECTORY "${REALESRGAN_GENERATED_DIR}")
    set(REALESRGAN_SHADER_OUTPUTS)

    function(compile_realesrgan_shader shader_name variant_suffix)
        set(shader_source "${REALESRGAN_DIR}/${shader_name}.comp")
        set(output_file "${REALESRGAN_GENERATED_DIR}/${shader_name}${variant_suffix}.spv.hex.h")
        if(variant_suffix STREQUAL "")
            add_custom_command(OUTPUT "${output_file}"
                COMMAND "${GLSLANGVALIDATOR_EXECUTABLE}" -V -s -x -o "${output_file}" "${shader_source}"
                DEPENDS "${shader_source}" VERBATIM)
        elseif(variant_suffix STREQUAL "_fp16s")
            add_custom_command(OUTPUT "${output_file}"
                COMMAND "${GLSLANGVALIDATOR_EXECUTABLE}" -DNCNN_fp16_storage=1 -V -s -x -o "${output_file}" "${shader_source}"
                DEPENDS "${shader_source}" VERBATIM)
        else()
            add_custom_command(OUTPUT "${output_file}"
                COMMAND "${GLSLANGVALIDATOR_EXECUTABLE}" -DNCNN_fp16_storage=1 -DNCNN_int8_storage=1 -V -s -x -o "${output_file}" "${shader_source}"
                DEPENDS "${shader_source}" VERBATIM)
        endif()
        set(REALESRGAN_SHADER_OUTPUTS ${REALESRGAN_SHADER_OUTPUTS} "${output_file}" PARENT_SCOPE)
    endfunction()

    foreach(shader realesrgan_preproc realesrgan_postproc realesrgan_preproc_tta realesrgan_postproc_tta)
        compile_realesrgan_shader(${shader} "")
        compile_realesrgan_shader(${shader} "_fp16s")
        compile_realesrgan_shader(${shader} "_int8s")
    endforeach()

    add_custom_target(realesrgan_shaders DEPENDS ${REALESRGAN_SHADER_OUTPUTS})
    add_library(realesrgan_core STATIC "${REALESRGAN_DIR}/realesrgan.cpp")
    add_dependencies(realesrgan_core realesrgan_shaders)
    target_include_directories(realesrgan_core PRIVATE
        "${REALESRGAN_DIR}"
        "${REALESRGAN_GENERATED_DIR}"
    )
    target_compile_features(realesrgan_core PRIVATE cxx_std_17)
    target_link_libraries(realesrgan_core PUBLIC ncnn)

    target_include_directories(ai_upscale_native PRIVATE
        "${REALESRGAN_DIR}"
    )
    target_link_libraries(ai_upscale_native PRIVATE ncnn realesrgan_core)
    target_compile_definitions(ai_upscale_native PRIVATE VOB_NCNN_LINKED=1 VOB_REALESRGAN_CORE_COMPILED=1)
    message(STATUS "VOBConverterPro: NCNN and Real-ESRGAN core linked for ${ANDROID_ABI}")
else()
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        message(FATAL_ERROR "NCNN SDK missing for arm64-v8a; AI backend must not silently fall back.")
    endif()
    message(STATUS "VOBConverterPro: NCNN SDK unavailable for ${ANDROID_ABI}; Vulkan probe only")
endif()
