# RuntimeVulkan

RuntimeVulkan 是一个**面向个人开发者的模块化 3D 游戏引擎基础项目**，专注于运行时核心、场景系统、Vulkan 渲染、编辑器工作区以及跨平台工具链的持续建设。

项目希望提供一套结构清晰、便于理解和持续扩展的引擎工程。运行时与编辑器保持明确边界，核心能力尽量减少平台耦合，场景、资源和脚本相关功能采用可演进的工程结构。项目默认打开空白场景，**不附带演示游戏、演示场景或演示资源**。

## 项目定位

- 面向个人开发者的本地开发和实验环境。
- 适合研究 3D 引擎基础架构、场景编辑流程和 Vulkan 渲染技术。
- 采用模块化目录组织，方便逐步替换、扩展或重构单个子系统。
- 优先保持代码边界清晰、数据格式可读、工具链可复现。

## 核心方向

### 运行时核心

提供无窗口、与平台相对独立的运行时基础，包括世界与场景、对象与组件、固定步进调度、项目资源句柄、变换系统和脚本运行时接口。

### 编辑器工作区

提供面向场景创作的 Win32 编辑器宿主，覆盖场景新建、打开、保存，对象与组件编辑，运行、停止、单步以及诊断信息查看等工作流。

### Vulkan 渲染

以 Vulkan 1.0 基础 API 和 KHR surface/swapchain 扩展为兼容基线，以 Vulkan 1.3 为主要开发目标。渲染器通过系统 loader 动态加载 Vulkan，着色器按 Vulkan 1.0 / SPIR-V 1.0 兼容范围编译。

### Android 与工具链

仓库包含 Android 编辑器和运行时模块，以及 CoreCLR host probe、脚本编译器、运行时包处理和项目契约工具。相关模块用于探索移动端编辑器、脚本运行和引擎服务化的工程边界。

## 设计重点

- **运行时与编辑器分离**：核心逻辑尽量不依赖窗口系统，便于测试、移植和复用。
- **场景数据可演进**：场景格式、资源引用和稳定 ID 设计为可扩展结构。
- **模块边界清晰**：渲染、编辑器、脚本、平台适配和工具链按职责拆分。
- **本地开发优先**：尽量使用常见的 CMake、Visual Studio、Vulkan SDK 和 Android 工具完成构建。
- **默认保持简洁**：启动后进入空白场景，把项目空间留给个人开发者自己的内容。

## Vulkan 版本

最低要求 Vulkan 1.0，以 Vulkan 1.3 为当前主要开发目标，兼容范围可延伸至 1.4。用户的驱动不需要同时暴露 1.0 到 1.4 的所有版本，支持其中任一兼容版本即可。

## 开发环境

- Windows x64
- Visual Studio C++ Build Tools
- CMake
- 支持 Vulkan 1.0 或更新版本的显卡驱动
- Vulkan-Headers 与 `glslc`，可来自 Vulkan SDK，也可通过 CMake 参数指定
- Windows SDK，用于 XAudio2 适配

Vulkan loader 从系统 `vulkan-1.dll` 动态加载。

## 构建

```powershell
cmake -S D:\RuntimeVulkan -B D:\RuntimeVulkan\build -G "Visual Studio 18 2026" -A x64
cmake --build D:\RuntimeVulkan\build --config Debug
ctest --test-dir D:\RuntimeVulkan\build -C Debug --output-on-failure
```

如果没有设置 `VULKAN_SDK`，可以通过参数指定头文件和 shader compiler。

```powershell
cmake -S D:\RuntimeVulkan -B D:\RuntimeVulkan\build `
  -DVULKAN_INCLUDE_DIR="D:\path\to\Vulkan\Include" `
  -DVULKAN_GLSLC="D:\path\to\glslc.exe" `
  -G "Visual Studio 18 2026" -A x64
```

## 目录结构

- `runtime/`：无窗口、与平台无关的运行时核心。
- `editor/`：Win32 编辑器宿主、Vulkan 渲染与 UI、XAudio2 适配。
- `android/`：Android 编辑器、运行时服务和 native Vulkan 模块。
- `assets/shaders/`：Vulkan 兼容着色器源码。
- `tests/`：核心功能的验证用例和场景夹具。
- `tools/`：脚本编译、运行时包、CoreCLR probe 和工程辅助工具。
- `docs/`：架构设计、功能规划、格式说明和开发文档。

## 许可证

RuntimeVulkan 的自有源代码和项目文档采用 Apache License 2.0 授权，完整条款见 [`LICENSE`](LICENSE)。

仓库中的第三方组件仍适用其各自的许可证。特别是 `android/gradle/wrapper/` 下的 Gradle Wrapper 文件由 Gradle 项目提供，并保留 Apache License 2.0 许可。使用或再分发这些组件时，请同时遵守对应文件及其上游项目的许可证要求。