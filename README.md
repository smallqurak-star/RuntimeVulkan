# RuntimeVulkan

一个面向个人开发者与企业团队的模块化 3D 游戏引擎基础项目。当前目标是建立可扩展、可测试的运行时与干净的编辑器工作区；程序默认打开空白场景，**不附带演示游戏、演示场景或演示资源**。

## 首期能力

3D 世界与对象、组件、固定步进调度、项目资源句柄、Vulkan 3D 渲染与编辑器界面、变换动画、基础 3D 物理、XAudio2 音频和键鼠输入。编辑器提供新建/打开/保存场景、对象与组件编辑、运行/停止/单步和诊断查看。

## Vulkan 版本

最低要求 Vulkan 1.0，以 Vulkan 1.3 为当前主要开发目标；启动时协商 loader 与物理设备可用版本，兼容范围延伸至 1.4。首版渲染器使用 Vulkan 1.0 基础 API 与 KHR surface/swapchain 扩展，不依赖新版本专属功能；着色器按 Vulkan 1.0 / SPIR-V 1.0 编译。用户的驱动不需要同时暴露 1.0 到 1.4 所有版本，支持其中任一兼容版本即可。

## 环境

- Windows x64、Visual Studio C++ Build Tools、CMake
- 支持 Vulkan 1.0 或更新版本的显卡驱动
- Vulkan-Headers 与 `glslc`（可来自 Vulkan SDK，也可用 CMake 参数指定）
- Windows SDK（提供 XAudio2）

Vulkan loader 从系统 `vulkan-1.dll` 动态加载。运行时核心测试不需要显卡或窗口。

## 构建

```powershell
cmake -S D:\RuntimeVulkan -B D:\RuntimeVulkan\build -G "Visual Studio 18 2026" -A x64
cmake --build D:\RuntimeVulkan\build --config Debug
ctest --test-dir D:\RuntimeVulkan\build -C Debug --output-on-failure
```

如果没有 `VULKAN_SDK`，使用 `-DVULKAN_INCLUDE_DIR="D:\path\to\Vulkan\Include" -DVULKAN_GLSLC="D:\path\to\glslc.exe"` 指定头文件和 shader compiler。

## 验收方式

每个可交付里程碑都要运行自动检查，并实际启动 Windows 编辑器走完该里程碑对应的真实用户流程。首期完整路径是：打开空白项目、新建场景、添加并编辑 3D 对象、保存、关闭并重新打开、运行/停止/单步、查看诊断、正常退出。只有单元测试通过不视为完整交付。

## 目录

- `runtime/`：无窗口、与平台无关的运行时核心。
- `editor/`：Win32 编辑器宿主、Vulkan 渲染与 UI、XAudio2 适配。
- `assets/shaders/`：Vulkan 1.0 兼容着色器源码。
- `tests/`：无 GPU 的核心测试，使用临时测试资源，不打包为演示资产。
- `docs/`：架构、范围和实施进度。

## 许可证

RuntimeVulkan 的自有源代码和项目文档采用 GNU General Public License v3.0（GPL-3.0-only）授权，完整条款见 [`LICENSE`](LICENSE)。

仓库中的第三方组件仍适用其各自的许可证。特别是 `android/gradle/wrapper/` 下的 Gradle Wrapper 文件由 Gradle 项目提供，并保留 Apache License 2.0 许可。使用或再分发这些组件时，请同时遵守对应文件及其上游项目的许可证要求。
