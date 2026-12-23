cmake_minimum_required(VERSION 3.22.1)
project(coreclr_native_probe LANGUAGES CXX)

add_executable(coreclr_native_probe main.cpp)
target_compile_features(coreclr_native_probe PRIVATE cxx_std_20)
target_compile_options(coreclr_native_probe PRIVATE -Wall -Wextra -Wpedantic -Werror)
target_link_libraries(coreclr_native_probe PRIVATE dl)

add_executable(coreclr_managed_host_probe host_main.cpp host_runtime.cpp)
target_compile_features(coreclr_managed_host_probe PRIVATE cxx_std_20)
target_compile_options(coreclr_managed_host_probe PRIVATE -Wall -Wextra -Wpedantic -Werror)
target_link_libraries(coreclr_managed_host_probe PRIVATE dl)
