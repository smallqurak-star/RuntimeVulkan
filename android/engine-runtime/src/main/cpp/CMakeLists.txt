cmake_minimum_required(VERSION 3.22.1)
project(runtime_android LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(RUNTIME_PRODUCT_VERSION_FILE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../version.properties")
file(STRINGS "${RUNTIME_PRODUCT_VERSION_FILE}" RUNTIME_ENGINE_VERSION_LINE REGEX "^engineVersion=")
string(REGEX REPLACE "^engineVersion=" "" RUNTIME_ENGINE_VERSION "${RUNTIME_ENGINE_VERSION_LINE}")
string(REPLACE "." ";" RUNTIME_ENGINE_VERSION_PARTS "${RUNTIME_ENGINE_VERSION}")
list(GET RUNTIME_ENGINE_VERSION_PARTS 0 RUNTIME_ENGINE_VERSION_MAJOR)
list(GET RUNTIME_ENGINE_VERSION_PARTS 1 RUNTIME_ENGINE_VERSION_MINOR)
list(GET RUNTIME_ENGINE_VERSION_PARTS 2 RUNTIME_ENGINE_VERSION_PATCH)

if(NOT CMAKE_ANDROID_NDK)
    if(ANDROID_NDK)
        set(CMAKE_ANDROID_NDK "${ANDROID_NDK}")
    elseif(DEFINED ENV{ANDROID_NDK_HOME})
        set(CMAKE_ANDROID_NDK "$ENV{ANDROID_NDK_HOME}")
    elseif(DEFINED ENV{ANDROID_NDK_ROOT})
        set(CMAKE_ANDROID_NDK "$ENV{ANDROID_NDK_ROOT}")
    endif()
endif()
if(NOT CMAKE_ANDROID_NDK)
    message(FATAL_ERROR "Android NDK root is unavailable; Gradle should set CMAKE_ANDROID_NDK.")
endif()

if(CMAKE_HOST_WIN32)
    set(RUNTIME_ANDROID_SHADER_HOST_TAG "windows-x86_64")
elseif(CMAKE_HOST_APPLE)
    if(CMAKE_HOST_SYSTEM_PROCESSOR MATCHES "^(arm64|aarch64)$")
        set(RUNTIME_ANDROID_SHADER_HOST_TAG "darwin-arm64")
    else()
        set(RUNTIME_ANDROID_SHADER_HOST_TAG "darwin-x86_64")
    endif()
elseif(CMAKE_HOST_UNIX)
    if(CMAKE_HOST_SYSTEM_PROCESSOR MATCHES "^(arm64|aarch64)$")
        set(RUNTIME_ANDROID_SHADER_HOST_TAG "linux-aarch64")
    else()
        set(RUNTIME_ANDROID_SHADER_HOST_TAG "linux-x86_64")
    endif()
else()
    message(FATAL_ERROR "Unsupported host platform for Android NDK shader compilation.")
endif()

set(RUNTIME_ANDROID_SHADER_TOOL_DIR
    "${CMAKE_ANDROID_NDK}/shader-tools/${RUNTIME_ANDROID_SHADER_HOST_TAG}")
find_program(RUNTIME_ANDROID_GLSLC
    NAMES glslc glslc.exe
    HINTS "${RUNTIME_ANDROID_SHADER_TOOL_DIR}"
    NO_DEFAULT_PATH)
if(NOT RUNTIME_ANDROID_GLSLC)
    find_program(RUNTIME_ANDROID_GLSLC NAMES glslc glslc.exe)
endif()
if(NOT RUNTIME_ANDROID_GLSLC)
    message(FATAL_ERROR
        "NDK glslc was not found for ${RUNTIME_ANDROID_SHADER_HOST_TAG}. "
        "Expected it under ${RUNTIME_ANDROID_SHADER_TOOL_DIR}; install the NDK shader-tools package.")
endif()
find_program(RUNTIME_ANDROID_SPIRV_VAL
    NAMES spirv-val spirv-val.exe
    HINTS "${RUNTIME_ANDROID_SHADER_TOOL_DIR}"
    NO_DEFAULT_PATH)
if(NOT RUNTIME_ANDROID_SPIRV_VAL)
    message(WARNING "NDK spirv-val was not found; shader binaries will be compiled but not validated during the build.")
endif()

set(RUNTIME_ANDROID_SHADER_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/shaders")
set(RUNTIME_ANDROID_SHADER_OUTPUT_DIR "${CMAKE_CURRENT_BINARY_DIR}/shaders")
set(RUNTIME_ANDROID_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(MAKE_DIRECTORY "${RUNTIME_ANDROID_SHADER_OUTPUT_DIR}" "${RUNTIME_ANDROID_GENERATED_DIR}")

set(RUNTIME_ANDROID_SHADER_OUTPUTS)
foreach(shader scene.vert scene.frag)
    set(shader_source "${RUNTIME_ANDROID_SHADER_SOURCE_DIR}/${shader}.glsl")
    set(shader_binary "${RUNTIME_ANDROID_SHADER_OUTPUT_DIR}/${shader}.spv")
    if(shader MATCHES "\\.vert$")
        set(shader_stage vert)
    else()
        set(shader_stage frag)
    endif()
    set(shader_validation_command)
    if(RUNTIME_ANDROID_SPIRV_VAL)
        set(shader_validation_command
            COMMAND "${RUNTIME_ANDROID_SPIRV_VAL}" --target-env vulkan1.0 "${shader_binary}")
    endif()
    add_custom_command(
        OUTPUT "${shader_binary}"
        COMMAND "${RUNTIME_ANDROID_GLSLC}" -fshader-stage=${shader_stage}
                "${shader_source}" --target-env=vulkan1.0 -o "${shader_binary}"
        ${shader_validation_command}
        DEPENDS "${shader_source}"
        VERBATIM
        COMMENT "Compile ${shader}.glsl to Vulkan 1.0 SPIR-V")
    list(APPEND RUNTIME_ANDROID_SHADER_OUTPUTS "${shader_binary}")
endforeach()

set(RUNTIME_ANDROID_SHADER_HEADER "${RUNTIME_ANDROID_GENERATED_DIR}/runtime_shaders.hpp")
add_custom_command(
    OUTPUT "${RUNTIME_ANDROID_SHADER_HEADER}"
    COMMAND "${CMAKE_COMMAND}"
            "-DVERT_SPV=${RUNTIME_ANDROID_SHADER_OUTPUT_DIR}/scene.vert.spv"
            "-DFRAG_SPV=${RUNTIME_ANDROID_SHADER_OUTPUT_DIR}/scene.frag.spv"
            "-DOUTPUT=${RUNTIME_ANDROID_SHADER_HEADER}"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/GenerateSpirvHeader.cmake"
    DEPENDS ${RUNTIME_ANDROID_SHADER_OUTPUTS}
            "${CMAKE_CURRENT_SOURCE_DIR}/GenerateSpirvHeader.cmake"
    VERBATIM
    COMMENT "Embed Vulkan scene shaders into a generated C++ header")
add_custom_target(runtime_android_shaders DEPENDS "${RUNTIME_ANDROID_SHADER_HEADER}")

add_library(runtime_android SHARED runtime_android.cpp)
add_dependencies(runtime_android runtime_android_shaders)
target_sources(runtime_android PRIVATE "${RUNTIME_ANDROID_SHADER_HEADER}")
target_include_directories(runtime_android PRIVATE
    ../../../../../runtime/include
    "${RUNTIME_ANDROID_GENERATED_DIR}")
target_compile_definitions(runtime_android PRIVATE
    RUNTIME_ANDROID_ABI=1
    RUNTIME_ENGINE_VERSION_MAJOR=${RUNTIME_ENGINE_VERSION_MAJOR}
    RUNTIME_ENGINE_VERSION_MINOR=${RUNTIME_ENGINE_VERSION_MINOR}
    RUNTIME_ENGINE_VERSION_PATCH=${RUNTIME_ENGINE_VERSION_PATCH})
target_link_libraries(runtime_android PRIVATE android vulkan log)
