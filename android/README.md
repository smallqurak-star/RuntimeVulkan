# RuntimeVulkan Android Editor

Android 横屏 3D 引擎编辑器的 Kotlin、Jetpack Compose 与 Material 3 应用外壳。引擎实现要求为 C++20（C 用于 ABI/API/第三方边界）；Android native runtime 已接入 C++20/JNI/Vulkan Surface、logical device、swapchain、连续帧循环、构建期 GLSL→SPIR-V、场景快照提交和带深度缓冲的 cube/sphere/plane 绘制。运行时物理、动画、音频、正式渲染管线和生产级模拟仍未完成。

## Requirements

- Android 12 / API 31 或更新版本。
- JDK 21（Gradle/Android Gradle Plugin 需要 JDK 17 或更新版本）。
- Android SDK Platform 37 with SDK Extension 2，Android SDK Build Tools 36.x。
- Gradle Wrapper（工程配置固定 Gradle 9.6.0、Android Gradle Plugin 9.4.1、Kotlin 2.5.0 和 Compose BOM 2026.12.00）。
- Android 设备或模拟器用于安装和交互验证。仅构建与 JVM 单元测试不要求连接设备。

工程通过 `compileSdk 37`、`compileSdkExtension 2` 编译，`minSdk 31`，`targetSdk 35`。当前 Activity 固定为横屏。

## Build and Test

从 `D:\RuntimeVulkan\android` 执行：

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

安装到已连接的 Android 设备或已启动的模拟器：

```powershell
.\gradlew.bat :app:installDebug
```

Debug APK 输出路径为 `app\build\outputs\apk\debug\app-debug.apk`。首次构建需要 Gradle 下载插件和 AndroidX 依赖。此前已在 V2417A（Android 16/API 36）横屏设备上验证项目库、新建流程、编辑器、运行控制及 SAF 项目包导出/导入；平板和折叠屏尚未验证。

## App and Engine Patch Versions (Current `.1.63`; older checkpoints below)

**Latest verified checkpoint (`0.1.63`, patch date `2026-12-08`):** APP/engine versionCode 64, app patch `r63`, engine patch revision 61.
Debug APK SHA-256 `B2EF53C054BFA24D9710F1F580F717C78B8DC722234DA8E6BB7FA4A62CCE9D34`; unsigned Release APK SHA-256 `5E8CCD52246923C09FD966092E6A30B930EE0A8A0E1F05322CB9C52E7C0FAFE6`; engine patch `runtimevulkan-engine-0.1.63-61.rvengine` SHA-256 `9FAD96DA047BFF5AE5388580CBABBA748CC4DB5CDF37AFFA7E644F3560A5B75D`.
213 tests passed, 0 failures/errors, 3 Windows symlink-capability skips. Offline Debug/Release and engine-patch builds passed. V2417A installed/launched versionCode 64 / `0.1.63`; both scene hashes remained unchanged. Screenshot: `docs/device-smoke/stage5-0.1.63-v2417a-home-20261208.png`.
The bounded RVWK v1 codec has a 16 MiB limit and carries metadata only. `CompilerWorkerInputSnapshotStore` creates a per-request private copy, streaming-checks size/hash, and atomically publishes it, with tests for cancellation and cleanup. It is not immutable against same-UID code and has no read-only FD service yet. Per the user's explicit direction, the current probe uses SDK 11.0.101 Roslyn only. PE checks identify those files as Windows AMD64 PE32+ ReadyToRun, not Android ARM64 portable IL. V2417A CoreCLR initializes but returns `BadImageFormatException (0x8007000b)` loading `Microsoft.CodeAnalysis.dll`; device/local hashes match. No Android C# compile/load is verified. Production worker registration and managed execution remain disabled; Roslyn redistribution approval is open. See `docs/SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md` and `docs/device-smoke/stage5-0.1.63-v2417a-20261208.txt`.

### Historical `.1.62` build-only checkpoint
The `.1.62` offline build passed 206 tests but was superseded before phone installation; details are in `docs/device-smoke/stage5-0.1.62-build-adb-offline-20261208.txt`.

### Historical `.1.61` checkpoint
The `.1.61` Debug/Release APK and engine-patch hashes, 205-test result, V2417A installation, and scene-hash checks are historical and retained in `docs/ANDROID-PROGRESS.md`.

### Historical `.1.60` checkpoint

### Historical `.1.59` checkpoint
**Current verified checkpoint (`0.1.59`, patch date `2026-12-08`):** APP/engine versionCode 60, app patch `r59`, engine patch revision 57.
Debug APK SHA-256 `987B1E90940B925F54C4F56C22115AD6DECF8A1571CC826D641C367362FF42D7`; unsigned Release APK SHA-256 `C021B699E9F02E42D13A93C311AF092334F4C42994E92A1536D8D1950C7AC75D`; engine patch `runtimevulkan-engine-0.1.59-57.rvengine` SHA-256 `3F28B7337D18D7158537ED9480CB263C1A016A31719CD7A37411EED41DD485E2`.
194 tests passed with 0 failures/errors and 2 Windows symlink-capability skips. Offline Debug/Release and engine-patch builds passed. V2417A has versionCode 60 / versionName `0.1.59` installed and launched; both saved scene hashes matched before and after installation.
The versioned CompilerWorker request/completion data contract validates pinned identity, ABI/TFM, canonical roots, bounded source/reference hashes, exact build fingerprint, and exact expected outputs. No Android worker service, CoreCLR startup, Roslyn package, or C# compile is wired. The Windows-hosted .NET SDK is not an Android compiler host. See `docs/SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md` and `docs/device-smoke/stage5-0.1.59-worker-contract-v2417a-20261208.txt`.

### Historical `.1.58` checkpoint
Debug APK SHA-256 `D6D7B6FFD564834FA85C4D6EBCA4348F74F7C8413F589E11266298C52BE6166F`; unsigned Release APK SHA-256 `D9B8B65DB2241C099A164030BCDDA21B54CE660958FA1E64E099B2BC3CDE9045`; engine patch `runtimevulkan-engine-0.1.58-56.rvengine` SHA-256 `D86BB50E3DA881BB0246693C5D9D5865A07EDF212531F76E47F809C4EA13C844`.
188 tests passed, 0 failures/errors, 2 Windows symlink-capability skips. Offline Debug/Release and engine-patch builds passed. V2417A has versionCode 59 / versionName `0.1.58` installed and launched; both scene hashes matched before and after.
The compiler process boundary uses explicit canonical executable and argv, a cleared allowlisted environment, staging-only output, exact artifact-set checks with symlink rejection, bounded concurrent output drain, and timeout/cancellation. It is not registered at app startup and does not invoke the real .NET SDK. The release trust root remains unconfigured and managed execution remains disabled. See `docs/SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`, `docs/SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`, and `docs/device-smoke/stage5-0.1.58-compiler-process-v2417a-20261208.txt`.

### Historical `.1.56` checkpoint

**Historical checkpoint (`0.1.56`, patch date `2026-12-08`):** APP/engine versionCode `57`, app patch `r56`, engine patch revision `54`.
Debug APK SHA-256 `83E5C6CDEAD73E7C620AA636C35B37B7297F5F366ED583F7A25055938A7403A8`; unsigned Release APK SHA-256 `CE4FFFBBF6CD6049F240CF81CA3ABCB933FD8845D04C65C4E481957952B6A856`; engine patch SHA-256 `0FCA32F5A0FE1D9E4857CE2C3C9C7C6345A7DADBFE5F1CE5D6BC432EFCC10FDD`.
The current source test suite reports 176 tests, 0 failures/errors, and 2 Windows symlink-capability skips. Offline Debug/Release builds, synchronized Debug APK, engine patch packaging, and release trust-root preflight passed. V2417A reports versionCode `57` / versionName `0.1.56`; both saved scene hashes match before and after installation.
The production compiler policy admits only the pinned runtime/compiler identity, Android ABI target, and `net11.0-android` framework. Managed execution remains disabled because the production trust root, bridge proof, and real compiler/runtime adapter are not enabled. See `docs/SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`, `docs/SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`, `docs/device-smoke/stage5-0.1.56-v2417a-home-20261208.png`, and `docs/WORKSPACE-CHECKPOINT-2026-12-08.md`.

### Historical `.1.55` checkpoint
**Current verified checkpoint (`0.1.55`, patch date `2026-12-08`):** APP/engine versionCode `56`, app patch `r55`, engine patch revision `53`. Debug APK SHA-256 `6DE586FAC65ACABE13D8291470DFC2A1494072D41DEBECA8E838A6DA4EAE162F`; unsigned Release APK SHA-256 `089DAD99FE6DE18EBADBA5B616B16EF3569338B4DA80873973436F2355B6A44F`; engine patch SHA-256 `4D0B4603BA48EB3E5B6698B0A002A5708396F403A9B9F09FEE24AED2CA9FD6E7`. The current source test suite reports 165 tests, 0 failures/errors, and 2 Windows symlink-capability skips. Offline native/Android builds, unsigned Release, synchronized Debug APK, engine patch packaging, and the release trust-root preflight passed; with no reviewed resource configured, the preflight explicitly keeps managed execution disabled. V2417A reports versionCode 56 / versionName `0.1.55` / `arm64-v8a` and launched after the authorized ADB restart; both saved scene hashes match before and after installation. Stage 5 now has a proven diagnostic host path, v2 signed-package host-layout validation, a tools-only v2 producer, private v2 host extraction/receipt integrity, active-package metadata inspection, an explicit trust-root/startup gate, explicit bridge policy, non-executing metadata registration, a versioned APK trust-root asset format, release/debug resource separation, a passing Gradle release preflight, and the final managed execution gate. No production public key is embedded, bridge files remain unproven, managed execution remains disabled, and compiler integration remains unimplemented. See `docs/device-smoke/stage5-0.1.55-v2417a-home-20261223.png`, `docs/device-smoke/stage5-runtime-package-v2-producer-20261223.txt`, `docs/device-smoke/stage5-coreclr-host-probe-activity-success-20261223.txt`, and `docs/WORKSPACE-CHECKPOINT-2026-12-08.md`.

### Historical `.1.37` Source and Build Details

Source and local build artifacts are synchronized APP/engine `0.1.37`, versionCode 38. App patch revision is `r37`; the separately packageable engine update is `runtimevulkan-engine-0.1.37-35.rvengine`, dated `2026-12-08`. Debug APK SHA-256 is `C2DC37F0DBEFE918892E735E2D4FF6C5C657BAA4B04990D3C71AE46BEE9F6052`; unsigned Release APK SHA-256 is `2429CE91F10CDEBD22E9B60667976C07B51DA5C5557EBE8507C89765C5218D40`; engine patch SHA-256 is `2AE1BB65E0AD29863F5B0E721EBAB4228103CC51764600B703712BA0C8DBE388`. V2417A received `.1.37` by `adb install -r`; package inspection verified versionCode 38 and ABI `arm64-v8a`. The project library and `My 3D Project` editor opened. Scene files for both projects matched their pre-install SHA-256 values; no object was moved or scene saved. Screenshots: `docs/device-smoke/stage5-0.1.37-v2417a-home-20261208.png` and `stage5-0.1.37-v2417a-editor-20261208.png`. This is launch/render smoke evidence only. Debug contains arm64-v8a and x86_64 for emulator validation; unsigned Release and the engine patch contain arm64-v8a only. Patch activation restarts only the isolated `:runtime` process and does not replace the APK or clear app/project data. The patch archive must be signed by the same certificate as the installed APK. This debug build uses the local Android debug key; release patches must use the matching release signing key.

Latest validation passes `:app:testDebugUnitTest` with 115 JVM tests; Android native build, Debug/Release APKs, and engine patch packaging also pass in Gradle offline mode. Gradle was stopped and `jps -lv` showed only `Jps`. The previous 18/18 Compose/native instrumentation suite remains the API 31/SwiftShader reference run and explicitly targeted `emulator-5554`, leaving the phone out of that batch. Nine viewport UI tests send production events for horizontal/vertical orbit, two-finger pan/pinch, single→two→single rebaselining, camera-updated picking, Move-gizmo drag across scene updates, selection cancellation with exactly-once transaction close, Rotate-ring drag, and local Scale-axis drag. V2417A `.1.37` has opened the project library and editor; current screenshots verify launch/render only, not input gestures. The step-3 project configuration screen visibly exposes native-only and reserved managed-adapter script-runtime choices. The runtime-artifact verifier checks canonical target path, size, and actual file SHA-256 only; signature verification, runtime installation, CLR/Mono compiler/runtime, and managed execution are not shipped. Stage 3 and Stage 4 remain in progress; Stage 5 foundation is in progress. Desktop CTest remains blocked by missing local Windows CRT headers/runtime DLLs.

The `.1.31` continuation checkpoint records the planner as a planning-only boundary. The `.1.32` continuation adds the runtime-independent `ScriptCompilerAdapter` transaction boundary: adapters write only to staging, complete outputs publish atomically, failures/cancellation preserve the prior output, and compiler diagnostics remain structured. Later increments pin the .NET/CoreCLR target and validate target ABI/compiler identity. `.1.37` adds artifact path/size/hash verification plus rollback regression coverage. `.1.38` adds the standalone .NET Android smoke project, an MSBuild property contract test, five APK verifier fixture checks, and real arm64/x64 Release APKs. Both APK contents and Android v3 debug signatures passed verification; the arm64 smoke app launched its C# Activity on V2417A. The RuntimeVulkan app still does not host the runtime, and the smoke APKs omit license notices, so they are not distributable engine packages. `.1.39` adds the signed `.rvpackage` verifier. `.1.40` adds bounded private staging, same-open-ZIP verification/extraction, a content-addressed install directory, atomic active pointer, and rollback. `.1.41` adds safe pointer-path checks, constrained pin values, ABI-aware migration, and three installer transaction tests. The tools-only `runtime-package-producer` now wraps pinned .NET runtime NuGet packages with both notices and an explicit external RSA key; six offline checks pass. Production trust-anchor pinning, standalone C++ host validation, and native CoreCLR/compiler integration remain next.

V2417A 的后续 UI-only 检查沿用已运行的 ADB 服务，在真机上确认 Rotate 模式三条圆环可见；随后恢复 Layout A / Move / World / Resources。没有拖动手柄、保存场景或运行手机 instrumentation，`Main.scene` 哈希检查仍一致。真机圆环 hit/drag 仍属于未验收项；截图记录见 `docs/device-smoke/stage3-0.1.26-viewport-checkpoint.txt`。

完成本轮构建/测试后执行 `gradlew.bat --stop` 停止 Gradle Daemon 并释放 JDK 常驻内存；不要结束命令行无法确认归属的其他 Java 进程。

## Current Workflows

- 启动进入项目库；左侧导航为项目、导入和设置，首页文字整体缩小一档；应用界面隐藏系统状态栏和导航栏，边缘滑动可短暂显示系统栏。模板仅出现在新建项目向导中。
- 项目列表/网格偏好会保存。项目可新建、打开、导入、导出、重命名、复制和删除；删除前会确认。
- 每次新建都必须先选择 Android 独立模式或 Android/Windows 共享目标模式。之后从“空白 / 移动端 3D / 动画”三个模板版块选择，再填写项目名称和 Android 包名。
- 第 3 步项目配置采用左侧字段、右侧预览；左侧字段支持触控滚动，并提供可拖动的竖向滚动条，避免为了塞入横屏视口而压缩文字。
- 项目默认保存在应用私有目录。项目包可通过 Android 系统文件选择器导入或导出；重名时可另存或替换。
- 创建项目时可设置默认铺满或保持 16:9 黑边；该选项写入项目清单。
- 编辑器默认使用布局 A；左侧 A/B/C 小按钮切换工作区并保存偏好。场景视口提供 3D 网格、触控环视/双指平移缩放、移动/旋转/缩放工具、世界/对象坐标切换、层级、属性、资源、控制台和时间线面板。
- 场景支持手动保存、撤销/重做和对象增删/复制。运行前若有未保存修改，会要求先保存。
- 游戏运行页独立于编辑器并沉浸显示。返回键呼出控制面板；控制面板打开时游戏保持运行，可手动暂停、继续、单帧步进或停止。关闭面板后，左上角菜单按钮显示 3 秒，再以 50% 不透明度持续显示。

模板选择页只有空白、移动端 3D、动画三个一级版块。移动端 3D 下可选择触控或物理交互子模板；动画版块提供角色与动画模板。样例内容由项目模板创建，不会添加到空白项目。

## Current Limits

运行页以 TextureView 承载 Vulkan 场景，JNI 接收当前对象的 Primitive、Transform 和 Camera；native renderer 具备静态基础网格、深度测试及固定环境光/方向光 shader。该路径已在 V2417A（Android 16/API 36，Mali-G720-Immortalis MC12）真机验证，包含实际立方体画面、`2800x1260` swapchain、背景停止/恢复、有序 detach、TextureView 强制重建、`2500x1125` 显示尺寸缩放/还原和真实 FPS/帧耗时/PSS/GPU 诊断。JNI Surface 操作由后台串行队列执行；Activity `ON_STOP` 停止帧循环，`ON_START` 重建 Surface。Android WSI 的 `currentExtent` 在本设备 resize 回调期间会短暂滞后一轮；renderer 现按 TextureView 像素尺寸创建 swapchain（受设备限值约束），诊断同时展示 Surface 与 Swapchain 尺寸。Debug 构建的“诊断”页可合成注入 Surface Lost/Device Lost 并验证重新创建设备与 swapchain；合成注入不等同真实 GPU/驱动故障。运行页首次进入显示控制面板，关闭后左上角菜单完整显示 3 秒，再整体降至 50% 不透明度。帧耗时是 acquire/submit/present 端到端观测，不是 GPU 硬件时间戳。API 31 自动化已在 x86_64/SwiftShader AVD 通过，但物理旋转、低内存和真实故障仍未完成验收。暂停/单步尚未驱动 C++ 模拟，场景灯光/材质/阴影、自定义管线和 shader worker 属于后续阶段。沉浸式运行页隐藏系统栏；Android 系统文件选择器由系统自行显示状态栏。

Android/C++ 场景文件写入 `RUNTIME_SCENE 3`，读取 v1/v2/v3，并保留编辑器尚未支持的组件记录。Android/Windows 模式选择器已存在，但共享项目元数据、完整资产身份、Windows 端项目导入和往返验证仍未实现；该模式当前不能视为端到端互通功能。

后续计划包括把平台无关 C++20 runtime 接入 Android NDK/JNI/Vulkan 宿主，再实现由原生 runtime 承载的 C# 脚本、代码编译和调试、项目构建/部署，以及代码与资源热重载。Kotlin 仅属于 Android UI/宿主层。进度见 [`docs/ANDROID-EDITOR-ROADMAP.md`](../docs/ANDROID-EDITOR-ROADMAP.md)。

用户逐项确认的完整规格、界面布局、交互行为和分阶段验收计划见 [`docs/ANDROID_3D_EDITOR_SPEC_AND_PLAN.md`](../docs/ANDROID_3D_EDITOR_SPEC_AND_PLAN.md)。

## Unity References

Unity 仓库仅用于研究公开 API、模块边界、工作流、生命周期和测试方法。每次调研应记录文档版本、仓库标签/完整提交 SHA、日期和许可。

[`UnityCsReference`](https://github.com/Unity-Technologies/UnityCsReference) 明确标注为 reference-only，并说明相关条款不允许修改或再分发其 C# 代码；因此这里只作只读行为参考，不复制源码。Unity [2021.3 开源仓库手册](https://docs.unity3d.com/cn/2021.3/Manual/OpenSourceRepositories.html) 标注于 2018-03-19 修订，仓库组织信息有历史背景；调研时应再核对目标仓库的实际内容、版本和许可证。
