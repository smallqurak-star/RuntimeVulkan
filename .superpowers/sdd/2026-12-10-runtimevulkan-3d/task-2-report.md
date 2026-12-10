# Task 2: Vulkan API version utility

Implemented a standalone Vulkan version negotiation utility without Vulkan header dependencies.

## API and behavior

- `VulkanVersion` uses the Vulkan 1.0+ API version bit layout: variant bits 31-29, major 28-22, minor 21-12, patch 11-0, matching `VK_MAKE_API_VERSION`.
- For Vulkan core versions with variant 0, major 1 and patch 0, values also agree with legacy `VK_MAKE_VERSION`.
- Loader negotiation bounds the reported version to 1.0 through 1.4; if `vkEnumerateInstanceVersion` is unavailable, it returns 1.0.
- Device compatibility accepts versions at least 1.0 and rejects lower versions.

## Tests and validation

Created `tests/vulkan_api_version_tests.cpp` and compiled directly with `editor/src/vulkan_version.cpp`, without CMake changes. The command used was:

```text
clang++ -std=c++20 -D_ALLOW_COMPILER_AND_STL_VERSION_MISMATCH -Wall -Wextra -Wpedantic -Wconversion -Wshadow -I editor/include tests/vulkan_api_version_tests.cpp editor/src/vulkan_version.cpp -o %TEMP%\vulkan_api_version_tests.exe
vulkan_api_version_tests.exe
vulkan api version: focused checks passed
```

The override was needed because the installed MSVC STL requires Clang 22 or newer while this machine has Clang 21. Compilation and execution succeeded with the override.

## Scope and repository state

Only the requested utility header, implementation, focused test, and this report are included in the task commit. CMake and runtime core files were not changed by this task. An unrelated pre-existing deletion/modification in `runtime/include/runtime/math.hpp` and `tests/runtime_core_tests.cpp`, plus untracked `build-core/`, were preserved and excluded from the commit.
