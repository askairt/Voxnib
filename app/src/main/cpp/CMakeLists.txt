cmake_minimum_required(VERSION 3.22.1)
project(voxnib_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(voxnib_engine SHARED
    engine/voxel_document.cpp
    engine/voxel_mesher.cpp
    engine/voxel_tools.cpp
    engine/vox_io.cpp
    engine/voxel_pathtracer.cpp
    engine/jni_bridge.cpp
)

target_include_directories(voxnib_engine PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/engine
)

find_library(log-lib log)
target_link_libraries(voxnib_engine ${log-lib})
target_link_options(voxnib_engine PRIVATE "-Wl,-z,max-page-size=16384")
