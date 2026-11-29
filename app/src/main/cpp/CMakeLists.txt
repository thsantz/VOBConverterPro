cmake_minimum_required(VERSION 3.22.1)
project(ai_upscale_native LANGUAGES CXX)

add_library(ai_upscale_native SHARED native-lib.cpp)
target_compile_features(ai_upscale_native PRIVATE cxx_std_17)

find_library(dl-lib dl)
target_link_libraries(ai_upscale_native PRIVATE ${dl-lib})
