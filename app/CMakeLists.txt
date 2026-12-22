cmake_minimum_required(VERSION 3.22.1)
project(songai_node_runtime)

add_library(node SHARED IMPORTED)
set_target_properties(node PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/libnode/bin/${ANDROID_ABI}/libnode.so")

add_library(songai-node SHARED src/main/cpp/node-runtime.cpp)
target_include_directories(songai-node PRIVATE libnode/include/node)
target_compile_features(songai-node PRIVATE cxx_std_20)
find_library(log-lib log)
find_library(android-lib android)
target_link_libraries(songai-node node ${log-lib} ${android-lib})
