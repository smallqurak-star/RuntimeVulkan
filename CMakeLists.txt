cmake_minimum_required(VERSION 3.25)
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/version.properties" RUNTIME_ENGINE_VERSION_LINE REGEX "^engineVersion=")
string(REGEX REPLACE "^engineVersion=" "" RUNTIME_ENGINE_VERSION "${RUNTIME_ENGINE_VERSION_LINE}")
project(RuntimeVulkan VERSION ${RUNTIME_ENGINE_VERSION} LANGUAGES CXX)

option(RUNTIME_BUILD_EDITOR "Build the Vulkan desktop editor host" ON)
option(RUNTIME_BUILD_TESTS "Build headless runtime tests" ON)
find_package(Threads REQUIRED)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(runtime_core STATIC
    runtime/src/animation.cpp
    runtime/src/assets.cpp
    runtime/src/audio.cpp
    runtime/src/diagnostics.cpp
    runtime/src/input.cpp
    runtime/src/math.cpp
    runtime/src/physics.cpp
    runtime/src/render.cpp
    runtime/src/scene.cpp
    runtime/src/scheduler.cpp
    runtime/src/world.cpp
)
target_include_directories(runtime_core PUBLIC runtime/include)
target_link_libraries(runtime_core PUBLIC Threads::Threads)
if(MSVC)
    target_compile_options(runtime_core PRIVATE /W4 /permissive- /Zc:preprocessor /utf-8)
    target_compile_definitions(runtime_core PUBLIC UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN)
else()
    target_compile_options(runtime_core PRIVATE -Wall -Wextra -Wpedantic -Wconversion -Wshadow)
endif()

if(RUNTIME_BUILD_TESTS)
    include(CTest)
    add_executable(runtime_core_tests tests/runtime_core_tests.cpp)
    target_link_libraries(runtime_core_tests PRIVATE runtime_core Threads::Threads)
    target_compile_definitions(runtime_core_tests PRIVATE RUNTIME_TEST_SOURCE_DIR="${CMAKE_CURRENT_SOURCE_DIR}")
    add_test(NAME runtime.core COMMAND runtime_core_tests)

    add_executable(vulkan_api_version_tests
        tests/vulkan_api_version_tests.cpp
        editor/src/vulkan_version.cpp
    )
    target_include_directories(vulkan_api_version_tests PRIVATE editor/include)
    add_test(NAME editor.vulkan_api_version COMMAND vulkan_api_version_tests)

    add_executable(window_text_decoder_tests tests/window_text_decoder_tests.cpp)
    if(MSVC)
        target_compile_options(window_text_decoder_tests PRIVATE /UNDEBUG)
    else()
        target_compile_options(window_text_decoder_tests PRIVATE -UNDEBUG)
    endif()
    add_test(NAME editor.window_text_decoder COMMAND window_text_decoder_tests)
endif()

if(RUNTIME_BUILD_EDITOR)
    if(NOT WIN32)
        message(FATAL_ERROR "EditorHost currently requires Windows; runtime_core remains platform-neutral.")
    endif()
    find_path(VULKAN_INCLUDE_DIR vulkan/vulkan.h
        HINTS "$ENV{VULKAN_SDK}/Include"
              "D:/UE_5.8/Engine/Source/ThirdParty/Vulkan/Include"
              "D:/toolchains/android-ndk-r30/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/include"
        DOC "Vulkan-Headers include directory")
    if(NOT VULKAN_INCLUDE_DIR)
        message(FATAL_ERROR "Vulkan headers were not found. Install the Vulkan SDK or configure -DVULKAN_INCLUDE_DIR=<Vulkan include directory>.")
    endif()
    find_program(RUNTIME_GLSLC NAMES glslc
        HINTS "$ENV{VULKAN_SDK}/Bin"
              "D:/toolchains/android-ndk-r30/shader-tools/windows-x86_64"
        DOC "glslc GLSL-to-SPIR-V shader compiler")
    if(NOT RUNTIME_GLSLC)
        message(FATAL_ERROR "glslc was not found. Install the Vulkan SDK or configure -DRUNTIME_GLSLC=<path to glslc.exe>.")
    endif()

    add_executable(runtime_editor WIN32
        editor/src/application.cpp
        editor/src/main.cpp
        editor/src/platform_win32.cpp
        editor/src/vulkan_renderer.cpp
        editor/src/xaudio2_audio.cpp
    )
    target_include_directories(runtime_editor PRIVATE editor/include "${VULKAN_INCLUDE_DIR}")
    target_link_libraries(runtime_editor PRIVATE runtime_core user32 gdi32 imm32 xaudio2)
    target_compile_definitions(runtime_editor PRIVATE
        RUNTIME_ASSET_ROOT=L"${CMAKE_CURRENT_SOURCE_DIR}/assets"
        RUNTIME_SHADER_ROOT=L"${CMAKE_CURRENT_BINARY_DIR}/shaders"
        VK_USE_PLATFORM_WIN32_KHR
    )
    if(MSVC)
        target_compile_options(runtime_editor PRIVATE /W4 /permissive- /Zc:preprocessor /utf-8)
        target_link_options(runtime_editor PRIVATE /SUBSYSTEM:WINDOWS)
    endif()
    file(MAKE_DIRECTORY "${CMAKE_CURRENT_BINARY_DIR}/shaders")
    foreach(shader ui.vert ui.frag)
        add_custom_command(
            OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/shaders/${shader}.spv"
            COMMAND "${RUNTIME_GLSLC}" "${CMAKE_CURRENT_SOURCE_DIR}/assets/shaders/${shader}.glsl"
                    -o "${CMAKE_CURRENT_BINARY_DIR}/shaders/${shader}.spv"
                    --target-env=vulkan1.0
            DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/assets/shaders/${shader}.glsl"
            VERBATIM
            COMMENT "Compile ${shader}.glsl to Vulkan 1.0 SPIR-V")
        list(APPEND RUNTIME_SHADER_OUTPUTS "${CMAKE_CURRENT_BINARY_DIR}/shaders/${shader}.spv")
    endforeach()
    add_custom_target(runtime_shaders DEPENDS ${RUNTIME_SHADER_OUTPUTS})
    add_dependencies(runtime_editor runtime_shaders)
    add_custom_command(TARGET runtime_editor POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E copy_directory "${CMAKE_CURRENT_SOURCE_DIR}/assets"
                "$<TARGET_FILE_DIR:runtime_editor>/assets"
        VERBATIM)
endif()
