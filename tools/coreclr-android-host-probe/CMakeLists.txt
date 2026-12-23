cmake_minimum_required(VERSION 3.22.1)
project(coreclr_android_host_probe LANGUAGES CXX)

add_library(coreclr_host_probe SHARED
    app/src/main/cpp/host_jni.cpp
    ../coreclr-native-probe/host_runtime.cpp
)
target_include_directories(coreclr_host_probe PRIVATE ../coreclr-native-probe)
target_compile_features(coreclr_host_probe PRIVATE cxx_std_20)
target_compile_options(coreclr_host_probe PRIVATE -Wall -Wextra -Wpedantic -Werror)
target_link_libraries(coreclr_host_probe PRIVATE dl log)
