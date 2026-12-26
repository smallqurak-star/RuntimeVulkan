# Android 横屏 3D 引擎编辑器：确认规格与完整实施计划

**用途：**项目交接、后续实现和验收依据  
**规格版本：**1.0  
**工程目录：**`D:\RuntimeVulkan`  
**产品范围：**Android 横屏 3D 游戏引擎项目编辑器、项目管理器和本机游戏运行工作流  
**初始交付策略：**先交付可操作的 Compose 界面和本地项目/场景管理，再逐步接入 C++/Vulkan Android 运行时。当前状态见第 5 节及 `ANDROID-PROGRESS.md`。

> 本文汇总用户在设计问答中明确选定的需求。所有已实现状态均按当前源码说明。标为“计划”或“占位”的能力不得当作已交付功能宣传。

## 1. 产品目标

交付一个面向 Android 横屏手机、平板和折叠屏展开态的 3D 引擎开发应用。产品工作流包括：

1. 通过类似 Unity Hub 的项目库管理项目。
2. 新建项目时强制选择项目模式，再选择模板、项目名称、Android 包名、位置和画面比例。
3. 在独立的编辑器页面中管理 3D 场景、对象、层级、属性和资源。
4. 在独立的沉浸式运行页面中控制游戏、检查诊断并单步调试。
5. 后续将 C++/Vulkan 运行时、C# 脚本、编译、调试、打包和代码/资源热重载接入同一工程。

首阶段使用 Kotlin、Jetpack Compose 和 Material 3。Android 12/API 31 为最低版本，应用按横屏工作流设计。运行时页面首阶段是 UI 宿主占位，实际游戏尚未运行在 Android 原生引擎中。

**强制语言边界：**引擎核心、世界/组件数据、调度、模拟、资源生命周期和正式游戏渲染使用 C++20；C 用于 C ABI、操作系统或第三方库边界。Kotlin 只负责 Android 应用外壳、编辑器 UI 和 JNI 宿主；当前编辑器源码通过 JNI/C++ Vulkan 绘制场景和参考网格，Compose Canvas 只承担触控输入与选择 gizmo/标签叠加。该基础 primitive renderer 仍不是正式生产渲染管线。C# 只作为由 C++ 引擎承载的可选游戏脚本层，不能替代引擎核心。此要求在 `docs/RUNTIME-DESIGN.md` 中作为强制架构约束维护。

## 2. 用户确认的完整选择

| 领域 | 确认要求 |
|---|---|
| 产品用途 | A+B：编辑引擎项目，并在设备上管理/运行游戏 |
| 页面切换 | 编辑器与游戏运行画面是独立页面 |
| 目标设备 | Android 横屏手机、平板和折叠屏；布局随可用宽度适配 |
| 启动页 | 项目管理页；不默认直接恢复上次项目 |
| 项目库功能 | 新建、打开、导入、导出、最近项目、重命名和删除 |
| 项目库布局 | Unity Hub 风格：左侧导航、右侧内容 |
| 项目库首页 | 首屏文字整体缩小一档；首屏不显示模板入口 |
| 项目展示 | 列表/网格切换，由开发者个性化选择并保存偏好 |
| 项目删除 | 删除项目文件；删除前明确确认 |
| 项目导出 | 完整项目或当前场景及其依赖资源，两种方式均需支持 |
| 同名导入 | 提供另存为新项目或替换现有项目；替换前再次确认 |
| 新建流程 | 每次先经过必选项目模式页，再选择模板，最后配置项目 |
| 项目模式 | Android 独立项目；Android+Windows 共享格式目标 |
| 项目模式初始值 | 不预选；每次创建都必须由用户明确选择 |
| 模式页排版 | 方案 A：两张横向并排的大卡片，清楚比较两个模式 |
| Android/Windows 模式语义 | 独立项目优先；共享模式是目标，但必须如实提示两端互通能力需实现后才可用 |
| 模板页排版 | 方案 1：左侧模板列表，右侧预览、说明、目标平台和包含内容 |
| 模板页一级版块 | 只显示空白、移动端 3D、动画三个版块；项目库首页不显示模板导航 |
| 模板页子模板 | 移动端 3D 下保留移动端触控与物理交互；动画版块包含角色与动画 |
| 模板样例 | 可选模板应带可运行示例场景和资源；空白模板保持空场景 |
| 项目配置排版 | 方案 C：左侧表单，右侧项目目录结构预览 |
| Android 包名 | 创建时显示并允许修改 |
| 项目默认位置 | 应用私有目录；支持使用系统文件选择器导入/导出设备文件 |
| 项目配置画面比例 | 每个项目单独选择；默认铺满可用画面，可选保持 16:9 并填黑边 |
| 项目配置滚动 | 第 3 步左侧配置栏支持竖向滚动，并显示可拖动滚动条；字段不压缩文字来适应窄视口 |
| 向导底部操作栏 | 使用紧凑高度，减少横屏高度占用 |
| Android 编辑器 UI 技术 | Kotlin + Jetpack Compose + Material 3；只负责应用/UI/JNI 宿主，不作为引擎运行时 |
| 引擎实现语言 | C++20 为引擎核心；C 用于 ABI、平台/API 和第三方边界；Android 通过 NDK/CMake 构建原生运行时 |
| 编辑器主题 | 深色 Material 3 |
| 编辑器布局默认 | UE/Unity 风格布局 A |
| 编辑器布局切换 | A/B/C 小型按键放在左侧；A 为默认；用户可随时切换 |
| 编辑器参考网格遮挡 | 用户选择 C：网格留在世界原点并正常进行深度测试，允许场景对象遮挡 |
| 布局 A | UE 风格：中心 3D 视口；层级与属性停靠；底部资源/控制台 |
| 布局 B | 视口优先；左侧移动/旋转/缩放工具；右侧 Outliner/Details 切换；底部内容抽屉 |
| 布局 C | 宽屏三栏 Outliner/视口/Details，底部 Content/Console/Timeline；窄屏侧栏收进底部工作区 |
| 底部工作区 | 可拖动，支持收起、半屏、全屏；包含层级/属性/资源/控制台/时间线标签 |
| 场景操作 | 创建/删除/复制对象和层级管理；触控操纵；组件属性；手动保存；撤销/重做；资源浏览 |
| 3D 视口手势 | 单指环视；双指平移/缩放；选中对象后通过可见操纵手柄编辑 |
| 变换工具 | 顶部工具栏分别选择移动、旋转、缩放 |
| 坐标轴 | 操纵手柄支持世界/对象坐标切换 |
| 保存策略 | 仅手动保存；不做自动保存或异常恢复点 |
| 运行前未保存 | 提示先保存，再启动游戏 |
| 游戏运行页面 | 独立沉浸全屏；运行控制通过系统返回键/菜单呼出 |
| 系统状态栏 | 整个应用隐藏顶部系统状态栏；运行页继续使用沉浸显示 |
| 运行控制排版 | 中央控制面板，右上角关闭按钮 |
| 控制面板运行语义 | 用户选 B：打开控制面板时游戏继续运行；暂停由用户手动触发 |
| 运行按钮状态 | 运行中显示暂停/停止；暂停后显示继续/单步/停止；运行中单步不可用 |
| 单步语义 | 用户选 B：推进一个完整引擎帧，然后再次暂停 |
| 关闭控制面板 | 左上角出现小圆菜单按钮；3 秒后半透明度降为 50%，持续悬浮在游戏画面之上；点击可重开面板 |
| 停止运行 | 自动回到原编辑器页，保留场景及选择状态 |
| 运行页面诊断 | 帧率/性能状态、运行日志和错误诊断均需具备 |
| Android 图形 API | Vulkan |
| APK 与引擎版本 | 每次发布新 APK 时，APK 版本与其内置引擎版本同步递增，并同步更新版本码；应用内引擎补丁仍作为可热更新模块管理，记录补丁修订和日期，不拆成第二个独立应用安装包 |
| 运行目标 | Android 设备本机运行，不是远程 Windows 串流 |
| 首阶段范围 | 用户选择 B：先完成界面及本地项目/场景管理；运行宿主暂时占位，之后接入 C++/Vulkan |
| Unity 参考范围 | 可参考 Unity 的 C# 引擎/编辑器接口、运行时、编译、调试、构建和代码/资源热重载机制 |
| Unity 许可边界 | `UnityCsReference` 是 reference-only；不修改、不再分发或复制受限源码，只用作只读行为与边界参考 |

## 3. 目标导航与页面流程

### 3.1 启动与项目管理

```text
应用启动
└── Unity Hub 风格项目库
    ├── 项目：最近项目列表/网格、搜索、创建和打开
    ├── 导入：系统文件选择器选项目包
    └── 设置：主题/项目库/设备与图形配置
```

每个项目条目应显示项目名、模板、项目模式、目标平台、更新时间和预览。条目菜单包括重命名、复制、完整项目导出、当前场景及依赖导出、删除项目文件。列表/网格选择保存在用户偏好中。

### 3.2 新建项目

```text
必选项目模式
  → 模板（左列表，右详情/预览）
  → 项目配置（名称/包名/位置/画面比例/渲染管线，右侧目录预览）
  → 创建
  → 打开编辑器
```

模式页不允许默认选择；继续按钮仅在用户点击其中一张模式卡片后启用。模板页中，空白模板的默认场景必须为空；其他模板可创建示例 3D 场景和随模板提供的资源。

项目配置页字段包括项目名、Android 包名、保存位置和画面适配，并提供“引擎内置渲染管线 / 自定义 C++ 可编程管线”开关，默认使用内置管线。开关值进入项目清单，复制与完整项目导入导出必须保留。当前开关只保存项目选择；C++/Vulkan 基础后端在阶段 4 接入；完整 renderer、可编程 pipeline 和 shader 编译/装载在阶段 9 实现，不得显示为已可运行。包名需校验 Android application ID 格式。项目名冲突需要提示并阻止静默覆盖。保存位置默认使用应用私有项目库，外部设备位置通过系统 Storage Access Framework 授权。

配置页采用左右分栏；左侧字段列可竖向滚动，右侧项目预览保持可见。左侧滚动条提供可拖动的滚动位置指示器，避免通过缩小字段文字来塞入更多内容。底部“创建项目”操作条保持紧凑高度。

### 3.3 编辑器

编辑器首屏以 3D 视口为主。左侧有小型 A/B/C 工作区切换按钮，默认 A。顶部工具栏提供返回、项目/场景名、撤销/重做、移动/旋转/缩放、世界/对象轴切换、保存和运行。

视口应提供 3D 网格、相机投影、可见对象、选择高亮和可拖动变换手柄。触控规则如下：

- 单指拖动非操纵手柄区域时环绕相机。
- 双指移动时平移相机，双指间距变化时缩放。
- 选中对象并拖动可见手柄时只修改对应变换；拖动对象中心不应意外改变相机或对象。
- 当前工具（移动/旋转/缩放）和轴空间（世界/对象）需对手柄绘制和拖动算法同时生效。

底部工作区有收起、半屏、全屏三档及拖动手柄。标签包括层级、属性、资源、控制台、时间线。场景编辑由命令栈支持撤销/重做。手动保存；离开未保存场景时提示保存、丢弃或留在编辑器。启动游戏前必须先处理未保存修改并完成保存。

### 3.4 运行页面

运行页面与编辑器分离，默认沉浸全屏。首次呼出控制面板后，游戏仍继续运行。运行中提供暂停与停止；暂停后提供继续、单步和停止。单步推进一整帧后保持暂停。

控制面板右上角关闭按钮关闭面板。随后游戏画面左上方显示尺寸较小的圆形菜单按钮，前 3 秒正常显示，此后持续显示且不透明度为 50%。它必须位于游戏画面叠层上方，并能重新打开控制面板。

停止后返回原编辑器状态，保留编辑场景与选择。运行页应显示实际 FPS、帧时长、内存、日志和错误；占位阶段的数值不得伪装成设备测量值。

## 4. 数据与平台契约

- 场景采用版本化文本格式。当前 Android/C++ 运行时写 v3、读 v1/v2/v3；稳定对象 UUID 已进入共享格式，未知组件记录要保留。
- 场景中未知组件记录要保留，不能因 Android 暂未提供编辑器 UI 而静默删除。
- 运行时 `Entity`、`AssetHandle` 不能写入持久文件；持久对象 ID 和 `AssetID` 是共享工程的前置工作。
- 项目清单需记录 schema、项目 ID、名称、Android 包名、项目模式、模板、画面比例、渲染管线选择、创建/修改时间、平台设置和版本。
- Android 与 Windows 共享模式需要统一项目格式、稳定资产 ID、导入器语义、资源路径、文件格式迁移和双端往返测试。
- 导入项目包必须限制条目数量和解压大小，并阻止 `..` 路径穿越、绝对路径和冲突静默覆盖。
- 保存项目/场景采用同目录原子替换；失败不应先删除旧文件。

## 5. 当前交付状态

| 能力 | 当前状态 | 说明 |
|---|---|---|
| Android 工程 | 已建立 | Kotlin、Jetpack Compose、Material 3；Gradle wrapper 已固定 9.6.0 |
| 最低版本/方向 | 已配置 | minSdk 31，横屏，compileSdk 使用 API 37.2 |
| 项目库 | 阶段 1 已验收 | 搜索、排序、最近打开、列表/网格和偏好持久化；创建、打开、重命名、复制、删除确认、项目导入/导出 |
| 新建流程 | 已实现第一版 | 强制模式选择；模板仅分空白/移动端 3D/动画；第 3 步左侧配置栏可滚动且带可拖动滚动条 |
| 本地存储 | 阶段 1 已验收 | schema 2 项目清单；schema 1 读时迁移；ZIP 导入/导出、同名另存/替换、中断恢复和失败保护 |
| 场景数据 | 已实现第一版 | Android/C++ 使用 v3 持久 UUID，兼容 v1/v2；未知组件记录保留，跨端 fixture 和单元测试已编写 |
| 编辑器 3D 视口 | 部分接入 | 当前源码用原生 Vulkan 绘制场景几何、深度测试 X/Z 参考网格及红/绿/蓝 XYZ 世界轴和方向箭头；Compose 负责触控、射线-Primitive 表面拾取、世界轴字母和选中对象 gizmo。Plane 场景对象保留。当前源码已通过单测/native 编译，但新视口尚未部署到真机验收；生产级模型导入仍未完成 |
| 编辑器 A/B/C | 已实现第一版 | 默认 A，左侧切换；宽屏三栏和窄屏布局仍需实机视觉验证 |
| 底部工作区 | 部分实现 | 当前代码仅做收起/中档/固定高度扩展；目标是可拖动、半屏、全屏 |
| 检查器 | 部分实现 | 已提供常用对象/变换/组件入口；所有组件还需完整属性编辑、校验和撤销记录 |
| 撤销/重做 | 原型 | 进程内场景快照栈；需要补充命令事务、保存边界和压力测试 |
| 项目完整导出 | 已实现第一版 | ZIP 项目内容；V2417A 上已通过 Android 系统文件选择器导出到 Downloads、再导入和替换的往返检查 |
| 当前场景导出 | 已实现第一版 | 当前无持久 AssetID 依赖追踪，导出场景及全部项目资源，并在清单说明这是安全超集 |
| C++/Android 场景 v3 对照 | 已实现第一版 | v2 fixture 用于迁移验证；v3 UUID fixture 验证双端读写，当前覆盖 Transform/Camera/Mesh/Collider/Rigidbody 子集 |
| 运行页 | 已接入原生基础运行时 | TextureView 承载 Vulkan 场景，JNI 提交 Primitive/Transform/Camera；运行控制仍未驱动 C++ 模拟帧 |
| FPS/诊断 | 基础真实数据已接入 | Vulkan 帧率、端到端帧耗时、进程 PSS、GPU/API/Surface/对象/帧数；无 GPU 硬件时间戳，日志列表尚未接入 Android logcat 流 |
| C++ Android/Vulkan | 基础路径已实现并真机验证 | arm64-v8a logical device/graphics-present queue/swapchain、带深度的 Primitive 绘制、后台 stop/resume、TextureView 重建和显示尺寸 resize；API 31 x86_64/SwiftShader 原生 Surface 烟测通过；物理旋转、真实低内存和真实设备/驱动丢失仍待验收 |
| C# 脚本 | Stage 5 基础契约已实现 | C++20 侧已有代际安全脚本句柄、纯 C/C# ABI 值布局和 stale-handle 测试；实际 .NET/Mono/CoreCLR 运行时、引擎绑定、程序集生命周期、异常诊断仍未接入 |
| 编译/调试/构建 | 编译契约与外部进程隔离边界已实现；真实编译仍未实现 | 已有固定 runtime/compiler/ABI/TFM 准入、显式 executable+argv、staging-only 输出、准确产物集合、取消/超时/输出限制和回滚；尚无 pinned dotnet 命令协议、真实 SDK 调用、程序集验证、断点调试、构建配置或设备部署 |
| 代码/资源热重载 | 未实现 | 需有增量编译、依赖追踪、状态迁移、失败回滚和 GPU 资源寿命规则 |
| Android/Windows 互通 | 未实现端到端 | 有模式选择和场景格式共用方向；项目清单、资源 ID 和 Windows 侧导入尚未统一 |
| 实机验证 | 部分执行 | V2417A / Android 16 横屏已验证首屏、模式/模板选择、项目配置滚动、新建、编辑器、运行页及 SAF 项目包往返；平板/折叠屏与 API 31 仍待验证 |

## 6. 完整实施计划

### 阶段 0：规格和工程基线

1. 将本文件中的确认规格和实现状态纳入仓库。
2. 明确所有未决 ABI、脚本运行时、C++/Kotlin 桥接、项目 manifest 和共享资产 ID 决策。
3. 建立 Android 设备矩阵：API 31 最低设备、较新 Android 手机、平板、展开态折叠屏。
4. 验收：干净 checkout 能构建 Android Debug APK；Windows 无窗口核心测试可独立运行。

### 阶段 1：完整项目库和项目包

1. 将项目清单升级为正式 schema，加入画面比例、项目模式、引擎版本、平台能力和模板版本。
2. 实现列表/网格的搜索、排序、最近打开、空状态、可访问性和偏好持久化。
3. 完整实现 SAF 导入/导出权限、项目重名分支、替换前二次确认和中断恢复。
4. 项目导出定义完整清单；在 AssetID 依赖闭包完成前，场景导出必须包含全部项目资源并明确标注。
5. ZIP 导入限制路径、条目数、解压尺寸和重复路径；失败时不改变现有项目。
6. 验收：导入/导出往返、损坏包、超大包、路径穿越、重名、替换失败均有自动化测试。

**阶段验收状态（2026-12-08）：已通过。** `ProjectRepository` schema 2 保存项目模式、画面比例、管线选项、引擎/模板版本、平台能力/设置和时间戳，schema 1 项目读取时迁移。最近打开、修改、名称、创建排序以及列表/网格偏好已接入。自动化覆盖 schema 迁移、排序、recent-open 与 modified 时间独立、导入安全限制、重名替换和启动恢复；Compose 测试覆盖搜索/排序/打开/菜单等关键语义。Stage 1 阶段边界当时由 79 项 JVM 与 8 项 UI 仪器测试验收；后续 Stage 4 新增 API 31 原生 smoke 使当前全套仪器测试为 9 项。未覆盖的 TalkBack 全量审查、进程重启偏好实测、平板/折叠屏验证不构成当前阶段的功能阻断，但仍需补充。AssetID 闭包仍未实现，场景导出按明示的全部项目资源安全超集执行。

### 阶段 2：场景与组件编辑器

1. 用 `tests/fixtures/scenes/v2-basic.scene` 扩展 C++/Android v2 golden fixture 双向兼容测试，覆盖公共组件、精度、引号/转义和行尾。
2. 增加稳定对象 ID；层级、复制、删除、资源引用后续均基于该 ID。
3. 通过命令/事务模型支持场景编辑、撤销重做、保存失败回滚和场景替换。
4. 检查器完整实现 Transform、Camera、Mesh、Collider、Rigidbody、Animator、AudioEmitter 属性及合法范围。
5. 未支持组件只读显示并保留；移除必须显式操作并可撤销。
6. 验收：编辑所有属性、保存重开、撤销重做、未知组件往返不丢失。

### 阶段 3：视口和触控操纵

1. 使用真实场景投影模型计算屏幕命中，而不是固定距离猜测。
2. 单指空白/非手柄区域环视；双指平移和缩放；Move/Rotate 按 World/Local 切换轴向与数学变换。Scale 始终沿对象局部轴改变对应的本地 TRS 分量；当前 TRS schema 不宣称支持会引入 shear 的任意世界轴非均匀缩放。
3. 操纵器必须支持移动、旋转、缩放，且只有拖到可见手柄才改变对象。
4. 用 viewport 尺寸类别选择 A/B/C 的侧栏策略；保存各布局偏好。
5. 底部面板实现真实拖动、折叠、半屏、全屏，处理系统栏/手势安全区。
6. 验收：Compose UI 测试覆盖工具切换、轴空间、不同屏宽和触控手势；真机检查误触率、帧率和重排。

**当前实现记录（尚未达到阶段验收）：**编辑器视口源码已切到原生 Vulkan `TextureView` 场景绘制，Compose Canvas 承载输入手势、选中 gizmo 与轻量标签。native 参考网格以不进入场景对象/文件的 X/Z quads 绘制在世界 `y=0.002`，红 X、绿 Y、蓝 Z 原点轴带正方向箭头，轴线略高于网格；网格按相机距离自适应并通过 14-float 编辑器相机包接收 target XYZ 与 distance，普通运行时相机仍为 9 floats。场景对象先绘制，网格与坐标轴后绘制并共享深度缓冲。用户选择 C：保留世界原点网格并允许场景物体正常遮挡；如果场景中存在高于网格的 Plane 或其它几何，它会按深度测试遮挡位于 `y=0.002` 的网格。移动与缩放继续显示 XYZ 轴线；旋转模式现按当前 World/Local 轴方向绘制三条 48 段圆环，通过屏幕射线与轴平面求交并累积有符号角度。当前 `.1.25` 已在 V2417A 打开编辑器；单指左滑和大幅上滑已改变视角，且大幅上滑不会把相机翻到地平线下方。物理检查未保存场景变换；双指、环形手柄和多屏宽度仍待验证。

用户明确要求只移除编辑器参考实体地面，不删除或改写已保存场景对象。当前 V2417A `.1.25` 检查使用的项目归档中，`Main.scene` 实际保存一个 `Sphere`；较早的恢复归档另含 Plane、两只 Sphere 和 Cube，两份归档均保留且没有互相覆盖。未自动添加地板对象。单指轨道、双指平移/缩放、指针数量变化重置基线和相机环绕仍由 Compose 处理。点击拾取现使用屏幕射线与 Cube、Sphere、有限 Plane 做局部空间求交，按最近正向命中选对象；Plane 范围与 native 几何 `[-5,5]` 一致。选中对象 gizmo 仍为 Compose 叠加。旋转的 World/Local 矩阵复合和环角数学已有 JVM 回归测试。缩放契约已固定：手柄绘制、命中与字段更新始终遵循对象局部轴；任意世界轴非均匀缩放不属于当前 TRS schema 能力。近距离缩放、连续双指切换、旋转圆环真机命中/拖动、误触率和多屏宽布局仍待设备验证。

**历史 Stage 3 输入集成记录（`.1.25`）：** `EditorScreen` 生产输入路径使用共享 `viewportGestureInput` modifier，仪器测试直接驱动同一生产 pointer handler，不创建 Vulkan Surface 或写项目。垂直与水平环视方向使用投影坐标断言；双指平移/拉开改变 target/zoom 而不改变 yaw/pitch；单指→双指→单指切换测试验证 tracker 在 `awaitFirstDown` 坐标正确建立基线，发现并修复此前丢失初始单指 delta 的问题。`.1.25` 又将轨道相机俯仰限制在 `0.12..1.35`，防止大幅上滑翻到地平线下方。四个真实 Compose pointer 输入测试与 JVM 投影回归通过，当前 JVM 共 81 项；API 31 全套 13 项仪器测试通过。V2417A 已安装 `.1.25`，并完成左滑和大幅上滑的单指真机检查；`Main.scene` SHA-256 在安装、仪器测试清理、精确恢复和触控检查前后均为 `3a46f8c084e4798bb1c29ac94c4e58a0b750d94b10e9f0ef08425abe6d244450`。真机证据为 `docs/device-smoke/stage3-0.1.25-home.png`、`stage3-0.1.25-editor-before-gesture.png`、`stage3-0.1.25-after-left-swipe.png` 和 `stage3-0.1.25-after-up-swipe.png`。ADB `input` 在该设备上只提供单指注入，因此双指平移/缩放、指针切换、gizmo/ring 拖动、近距缩放、安全区和多屏宽度仍未完成；本轮未保存场景变换。

**最新 Stage 3 输入集成记录（`.1.26`）：** 在上述生产 modifier 上修正两处生命周期问题：gizmo 输入协程不再以每帧变化的 `scene.objects` 为 key，场景重组期间拖动可继续；gesture 取消/结束路径保证变换事务只结束一次。对象点击检测通过 `rememberUpdatedState` 读取最新 scene、camera 和回调，避免相机改变后仍用旧射线。新增的相机改变后点击拾取、场景更新期间 Move gizmo 拖动、选中对象变化时取消拖动并仅结束一次事务、Rotate 圆环生产拖动、Scale 本地轴生产拖动五项 Compose 回归测试通过。九项视口 UI 测试与其余 Android instrumentation 使用显式 AVD 序列运行，完整 API 31/SwiftShader 套件 18/18 通过；JVM 81/81 通过。旋转/缩放测试按投影计算触点，验证轴命中、目标分量变化、其他分量保持且相机不环视；指针切换测试夹具使用有效初始 pitch `0.5`，没有改动生产 pitch clamp。V2417A 已安装 APP/engine `.1.26`、versionCode 27，编辑器处于前台；非保存的单指左滑与上滑均改变视角，上滑将网格推向地平线但相机没有翻转。`Main.scene` SHA-256 检查仍为 `3a46f8c084e4798bb1c29ac94c4e58a0b750d94b10e9f0ef08425abe6d244450`。截图为 `docs/device-smoke/stage3-0.1.26-after-left-swipe.png` 和 `stage3-0.1.26-after-up-swipe.png`。由于当前唯一保存的 Sphere 位于原点，这些截图不能量化非中心物体的屏幕投影方向；AVD 生产输入测试覆盖水平/垂直方向逻辑。手机未运行 instrumentation，也未保存场景变换。双指、指针切换、gizmo/ring 真机拖动、近距缩放、安全区和多屏宽度仍未完成。

**2026-12-08 V2417A visual-only follow-up:** Reused the existing ADB service, selected Rotate, confirmed all three rings render, then restored Layout A / Move / World / Resources. No handle drag, phone instrumentation, or scene save occurred; the saved scene hash remained `3a46f8c084e4798bb1c29ac94c4e58a0b750d94b10e9f0ef08425abe6d244450`. Evidence: `docs/device-smoke/stage3-0.1.26-v2417a-rotate-tool-20261208.png` and `stage3-0.1.26-v2417a-final-world-20261208.png`. Physical ring hit/drag is still open.

其它已做的视口修正包括层级删除入口与撤销路径、yaw 整圈环绕、立方体正反面可见性及外法线回归、短工具栏和紧凑右侧控件。V2417A 已安装同步 `.1.8` APK/引擎，APP 和引擎均为 versionCode 9。旋转模式已显示三条轴向圆环，截图为 `android/build/device-backup/verify-editor-018-rotate.png`；本轮未拖动手柄或保存场景变换。Plane 遮挡网格符合用户选择的 C 策略，Stage 3 仍未验收。

Stage 4 已接入 Android NDK/C++20/JNI、Vulkan device/graphics-present queue/swapchain、build-time `glslc`/SPIR-V、深度缓冲 Primitive 绘制、TextureView 与真实 FPS/帧时长/PSS/GPU 诊断。V2417A（Android 16/API 36，Mali-G720-Immortalis MC12）显示过原生立方体；`NativeSurfaceQueue` 串行处理 attach/resize/detach 并以 session token 避免旧页面释放新 Surface，恢复采用指数退避，稳定运行 10 秒后清零。JVM 覆盖 16 轮 attach/resize/destroy 且恰好释放一次，以及旧会话延迟 detach 与新会话竞争；设备通过 Debug 操作强制重建 TextureView。Activity `ON_STOP` 停止渲染、`ON_START` 重建 `2800x1260` swapchain；Debug-only 合成 `VK_ERROR_SURFACE_LOST_KHR` / `VK_ERROR_DEVICE_LOST` 后可恢复，但不代表真实 GPU/驱动故障。显示尺寸从 `2500x1125` 改回 `2800x1260` 时发现 `currentExtent` 短暂滞后一轮，renderer 现优先使用 TextureView 像素尺寸并按 Surface 限值夹紧。新增 API 31 x86_64 AVD/SwiftShader 原生烟测，实测绑定独立 `:runtime` 服务，创建并提交帧到 Vulkan Surface，resize 到 `800x450`，detach 并用新 Surface 重新渲染；`.1.26` 当前完整 instrumentation 套件 18/18 通过，native smoke 单项此前另连续通过 3 次。Debug APK 带 arm64+x86_64，unsigned Release APK 与引擎热补丁仍只含 arm64。此结果仅覆盖模拟器 SwiftShader，不代表 API 31 实体设备驱动验收。帧耗时是 acquire/submit/present 端到端观测，不是 GPU 硬件时间戳；固定环境光/方向光 shader 不是 Stage 9 正式管线。Stage 4 仍缺物理旋转、真实低内存及真实驱动错误验收；合成 `RUNNING_LOW` 不能证明真实低内存恢复。

### 阶段 4：Native Android runtime 与 Vulkan

1. CMake 构建 Android ABI（至少 arm64-v8a）；共享 `runtime_core` 与平台实现分离。
2. 建立 Kotlin/JNI 宿主，清晰界定线程、对象寿命、错误和取消语义。
3. 已验证 Android Surface attach/resize/detach、Vulkan device/queue/swapchain、后台停止与回前台重建；attach/resize/detach 保持后台串行。V2417A 已通过 Debug 操作强制 TextureView 销毁/重建，并完成 `2500x1125` 到 `2800x1260` 显示尺寸往返；API 31 x86_64 AVD/SwiftShader 通过独立服务原生 attach/render/resize/detach/reattach 烟测，当前完整 18 项仪器测试全通过。V2417A 的单项 native Vulkan smoke 也通过，但同一真机批次的 `SystemBarsVisibilityTest` 在 614.059 秒后失败，不能把该批次记为真机全套通过。还需覆盖物理旋转、真实低内存和真实驱动错误。
4. 已加入场景快照 JNI 与 Vulkan render pass：Primitive cube/sphere/plane、深度附件、相机与 Transform、build-time shader、TextureView；V2417A 已真机显示立方体且无自动地板。此为运行时接线验证，不等同 Stage 9 正式渲染系统。
5. 运行面板已报告真实 FPS、acquire/submit/present 帧耗时、进程 PSS、GPU/API/Surface/对象/帧数。尚无 GPU 硬件时间戳，暂停/单步未连接真实 C++ 模拟帧，logcat 仍未显示为应用内日志流。
6. **Historical `.1.8` checkpoint:** at that time, 67 Android JVM tests passed (11 repository, 9 SceneCodec, 5 SceneHistory, 2 EngineUpdateStore, 3 NativeSceneSnapshot, 13 NativeSurfaceQueue, 11 ViewportGeometry, 6 ViewportGesture, and 7 ViewportSelection). The current checkpoint is recorded in `docs/ANDROID-PROGRESS.md`; it has 72 tests, including the later dock-budget and stacked-axis-field checks. The `.1.8` APK/engine versionCode 9 and `runtimevulkan-engine-0.1.8-6.rvengine` statements in this historical entry do not describe the current `.1.11` install.
7. 验收状态：尚未通过。API 31 SwiftShader 原生 smoke 已通过，但不能替代硬件 driver 覆盖。V2417A 的 Debug-only 合成 Surface Lost/Device Lost 已验证恢复，但不代表真实 GPU/驱动故障；TextureView 强制重建和显示尺寸变化已有 API 36 真机记录。`.1.25` 已安装并完成单指左滑/大幅上滑视角检查，场景 hash 未变；物理双指、指针切换、gizmo/ring、物理旋转、真实低内存和真实故障仍需真机及自动化检查。V2417A 仪器批次只有 native Vulkan smoke 通过，system-bars 测试失败后已从精确备份恢复应用数据。

### 阶段 5：C# 脚本、编译与调试

1. 选择兼容 Android ABI 的 .NET/C# runtime 及部署策略，形成 ADR；评估应用体积、AOT/JIT、GC、许可和调试器能力。
2. 定义 C++ 对象与托管对象的 stable handle/GC root/弱引用规则；脚本不能保存裸 native pointer。
3. 实现项目脚本配置、程序集发现、编译目标、增量输入、取消、编译诊断和构建 ID。
4. 实现断点、调用栈、局部变量、对象检查和脚本异常映射；暂停与单帧步进连接实际模拟帧。
5. 验收：坏代码有定位诊断；热重载前后脚本状态按契约迁移；托管/原生对象销毁无悬挂引用。

**阶段 5 当前进度（2026-12-08，APP/engine `0.1.63`）：** 已有固定 runtime/compiler/ABI/TFM 准入策略、未注册的进程隔离 adapter、版本化 CompilerWorker request/completion DTO、确定性 `RVWK` wire codec，以及 private per-request 输入快照存储。快照创建时重新验证请求，把源码/程序集复制到项目目录之外的 app-private 请求目录，复制时核对字节数与 SHA-256；独占请求目录、原子发布 inputs 子目录、READY receipt、取消/失败清理均有测试。它不是抵御同 UID 修改的绝对不可变存储，Android worker 仍未收到只读 FD，也没有绑定 Binder/Service。213 个 JVM 测试通过（3 个 Windows symlink-capability skip）；APP/engine `.1.63` 已在 V2417A 安装并启动，两个场景 hash 前后相同。遵循用户要求，探针继续固定 SDK `11.0.101`，不使用 .NET 6 Roslyn。PE 检查确认 SDK 11 DLL 是 Windows AMD64 PE32+ ReadyToRun，非 Android ARM64 portable IL。V2417A CoreCLR 初始化成功，但加载 `Microsoft.CodeAnalysis.dll` 收到 `BadImageFormatException (0x8007000b)`，本地与设备 DLL hash 相同；Android 尚未产出 C# 编译 DLL。Roslyn/ref-pack 许可未批准，release trust root 未配置；生产编译器注册和托管执行保持关闭。下一步在 .NET 11 版本线上解决 Android-compatible compiler payload 与 reference set，再接入已验证快照的只读 IPC。详见 [`SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`](SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md)、[`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md)、[`device-smoke/stage5-0.1.63-v2417a-20261208.txt`](device-smoke/stage5-0.1.63-v2417a-20261208.txt) 和 [`WORKSPACE-CHECKPOINT-2026-12-08.md`](WORKSPACE-CHECKPOINT-2026-12-08.md)。

### 阶段 6：构建、部署和发布

1. 定义 Android 构建配置、ABI、资源烘焙、版本号和签名输入。
2. 构建 Worker 与编辑器 UI 解耦；支持进度、取消、失败重试和日志。
3. 输出 APK/AAB、构建 manifest、依赖/许可证清单、符号和诊断报告。
4. 支持安装/启动目标设备、停止运行和采集日志。
5. 验收：干净环境可复现构建；发布包可安装；开发签名与 release 签名分离；失败不会覆盖旧构建。

### 阶段 7：代码与资源热重载

1. 代码热重载先定义程序集替换时对象、事件、协程、静态状态和 native binding 的保留规则。
2. 资源热重载按源文件哈希、导入设置、导入器版本和平台能力生成缓存 key。
3. 新版本先在隔离对象中构造和验证，成功后原子切换；失败时维持旧版本。
4. GPU 资源释放等待 queue completion；新旧资源版本可并存直到完成 fence。
5. 验收：代码/材质/纹理/场景变更可增量重载；取消、编译失败和设备忙时无黑屏与数据破坏。

### 阶段 8：Android/Windows 共享项目

1. 统一项目 manifest、项目 schema、`AssetID`、`SubAssetID`、项目相对路径和 scene/prefab schema。
2. Android 与 Windows 都实现同一套迁移和未知字段保留规则。
3. 定义平台特定构建配置、条件资源和资源变体。
4. 共享模式只有在双端项目/场景/资产往返测试通过后才视为可用。
5. 验收：Android 创建 → Windows 打开/编辑/保存 → Android 重开；反向路径同样通过；固定 fixture 验证无数据丢失。

### 阶段 9：C++ 可编程渲染管线与默认光照

本阶段建立可扩展、可调试的正式渲染系统。阶段 4 现已加入最小 C++ Vulkan 场景绘制，但只用于验证运行时接线；固定光照、静态 Primitive 和单一 shader 不计为生产 renderer。Compose Canvas 不计入运行时渲染完成。

1. 定义 C++20 渲染契约：RenderPipeline、RenderPass、RenderGraph、PipelineResource、Material、ShaderModule、RenderSnapshot；平台后端隔离在 RHI，公共头文件不得泄漏 Vulkan 类型。
2. 提供引擎内置管线和自定义可编程管线两条项目路径。项目设置中的选择已保存；本阶段让运行时据此装载管线配置。自定义管线由 C++ 模块和版本化声明驱动，不允许用 Kotlin/C# 实现渲染后端。
3. 建立 shader worker：固定编译器版本、SPIR-V 目标、宏/包含路径、反射元数据、缓存 key、并行构建、取消、诊断映射和失败回退；禁止执行不可信项目脚本来生成 shader。
4. 默认新建 3D 场景提供 Main Camera 与 Directional Light，不创建地板对象；编辑器无限网格是非场景内容。空白模板仍保留用户确认的空内容语义，默认光照作为渲染环境/可显式加入场景对象两种行为必须在模板契约中区分。
5. 内置光照先实现可测的方向光、环境光、材质基础色/金属度/粗糙度和阴影开关；再实现曝光、色调映射、颜色空间、深度/法线和移动端精度策略。每个功能有 GPU/内存预算。
6. 渲染资源按 GPU 完成状态延迟回收；swapchain resize、旋转、后台恢复和 surface lost 走明确状态机。
7. 验收：Android/Windows 可运行相同渲染契约；内置与自定义管线各有自动化 golden/validation 测试；真机显示方向光照明的 3D 网格对象、阴影/材质诊断正确；编译失败保留上一个可用管线。

### 阶段 10：剩余生产级引擎功能、内容工具与生态

本阶段收齐成熟游戏项目所需、但阶段 0-9 尚未交付的能力。不得把存在基础数据结构等同于生产可用；每项必须经过“已设计 → 已实现 → 自动化/平台测试 → 实际游戏项目验证”四级状态记录。

1. **资产流水线：**导入器注册与版本；模型/网格、纹理、HDR 环境、音频、字体和动画导入；源文件与生成资产分离；稳定 AssetID/SubAssetID；依赖图；导入设置；哈希增量缓存；并行 AssetWorker；取消/重试/失败隔离；平台变体和资源烘焙；安全路径校验与可复现导入。
2. **场景与预制体：**层级/父子变换、Prefab/Prefab Variant/实例覆盖与冲突、嵌套资源引用、场景分区与流式加载；schema 迁移、未知字段往返；批量编辑、过滤、复制粘贴和多选操作。
3. **完整 3D 编辑器工具：**正式 C++ 视口替换 Compose 预览；选择/操纵器/吸附/局部与世界轴；属性事务与撤销重做；资源浏览、拖放、搜索、缩略图和依赖查看；布局持久化；面板停靠/折叠/尺寸调节；平板、折叠屏与触控可访问性。
4. **动画制作：**骨架/蒙皮导入与验证、AnimationClip 编辑、Animation Graph 状态机、Blend Space、事件、根运动、重定向、压缩和运行时混合；时间线同步预览、调试骨骼/权重、移动端性能预算。
5. **物理制作与运行：**碰撞形状/材质/层矩阵、刚体和关节编辑、触发器、射线/形状查询、固定步长、确定性边界、调试绘制；大场景性能与多设备差异测试。
6. **音频：**导入、声道/采样率转换、压缩配置、AudioSource/Listener、空间化、Mixer bus/effect、快照、流式播放、低内存策略、音频设备诊断。
7. **UI 与实时特效：**Canvas/布局/锚点/响应式 UI、输入焦点与触控导航、无障碍语义；粒子/特效图、GPU/CPU 预算、移动端降级；所有工具输出可版本化、可差异比较的资产。
8. **编程与扩展生态：**C++ 原生模块 SDK、C# 脚本绑定和反射、插件/包清单、版本兼容、权限声明、依赖解析、示例工程、API 文档生成、调试器 attach、崩溃符号和第三方许可证清单。阶段 5-7 的脚本/构建/热重载在进入本阶段前仍按原验收标准单独通过。
9. **工程质量与诊断：**单元/集成/场景回归、设备矩阵 CI、性能基准、CPU/GPU 时间线、内存分配/资源泄漏报告、帧捕获、日志/崩溃回传、迁移诊断、构建可复现性和兼容性套件。
10. **平台发布和团队交付：**Android/Windows capability profile、开发/测试/发布配置、签名密钥安全输入、APK/AAB/Windows 包、增量部署、回滚、版本支持策略、项目升级助手、备份/恢复和团队协作边界。网络联机/多人、Dedicated Server、主机平台和云协作不默认纳入；只有形成单独 ADR 和资源预算后再加子阶段。
11. **教学与实际验证：**建立从空项目到可发布移动 3D 游戏的完整样例，包含场景、输入、动画、物理、音频、UI、特效、资源导入、性能分析和发布说明；样例必须使用公开引擎 API，不能依赖编辑器内部私有类型。
12. **最终验收：**至少一个非演示用途的完整游戏项目由干净环境创建、导入资源、编辑、脚本编译/调试、运行、热重载、构建、安装、诊断和发布；Android 与 Windows 共享项目双向往返；零数据丢失阻断项；性能、内存、崩溃和兼容范围满足功能矩阵预算。

阶段 10 完成前，产品只能称为引擎开发预览，不得宣称 UE/Unity 功能等价或生产级成熟。


## 7. 建议目录和交接文件

```text
android/                         Compose 工程、Gradle wrapper、项目/场景 UI
runtime/                         平台无关 C++ runtime
editor/                          Windows editor host、Vulkan、XAudio2
assets/                          当前引擎资源与 shader
tests/                           C++ 测试与 Android JVM 单元测试
docs/ANDROID_3D_EDITOR_SPEC_AND_PLAN.md  用户确认规格和完整路线
docs/ANDROID-EDITOR-ROADMAP.md           原生接入及 Unity 参考边界
docs/SCENE-FORMAT.md                     C++ 场景格式说明
android/README.md                        Android 构建和已知限制
```

## 8. Unity 参考与许可

参考 Unity 时按问题挑选仓库：`UnityCsReference`（C# API/编辑器工作流）、`Graphics`（SRP 和图形包）、`InputSystem`（输入动作）、`uGUI`（UI）、`EntityComponentSystemSamples`（ECS 样例）、`AssetGraph`（图形化资产流程）。每次记录手册版本、仓库 tag/SHA、检查日期、相关路径和许可。

Unity 2021.3 手册的开源仓库页标注为 2018-03-19 修订，仓库清单具有历史背景。`UnityCsReference` README 标记 reference-only，限制修改和再分发；只读研究接口和机制，不复制其源码。参考得到的结论应转成 RuntimeVulkan 自己的 ADR、契约和测试。

## 9. 交付验收

- [ ] Android project library 新建、打开、导入、导出、重命名、复制和删除可完成。
- [ ] 新建项目每次先显示未预选的必选模式页。
- [ ] 模板、Android 包名、目录预览和画面比例均能设置并持久化。
- [ ] C++ 与 Android 消费同一份场景 v2 golden fixture；全部受支持组件字段可读写一致。
- [ ] 项目配置左栏可用可见滚动条拖动，窄屏下字段可滚动查看且文字不被压缩。
- [ ] 编辑器 A/B/C 切换可用且偏好保留；手机、平板、折叠态/展开态通过测试。
- [ ] 3D 视口手势和 gizmo 操作互不抢事件。
- [~] Stage 3 自动化子集通过：production Compose 输入路径已覆盖水平/垂直环视方向、双指平移/缩放、single→two→single 指针重置；`awaitFirstDown` 起始基线丢失问题已修复。该项还没有真机触控、旋转环/操纵器误触、多屏宽和安全区验收，不能关闭 Stage 3。
- [ ] 层级、属性、资源、控制台和时间线可用；面板能收起/半屏/全屏。
- [ ] 场景手动保存、撤销/重做、重开和未保存运行提示可靠。
- [ ] 运行时控制浮钮的 3 秒/50% 行为准确；打开控制面板不会自动暂停。
- [ ] 单步推进完整一帧后保持暂停；停止回到原编辑器状态。
- [ ] FPS、日志和诊断在接入原生运行时后来自真实数据。
- [ ] Android APK 可安装；Vulkan 设备生命周期和后台恢复通过真机测试。
- [ ] 阶段 4 的 native Vulkan logical device、graphics-present queue、swapchain、实际场景帧、resize、后台恢复和 surface/device-loss 恢复均有真机日志与自动化检查；V2417A 已验证真实 primitive 绘制、Activity 后台停止/恢复、TextureView 强制重建、显示尺寸缩放/还原和 Debug 合成 fault 注入恢复。API 31、物理旋转、低内存和真实 driver-reported fault 验收仍未完成。
- [ ] 阶段 9 的 C++ 内置/自定义管线、shader worker、默认光照、材质和阴影在 Android/Windows 通过验证并有回退测试。
- [ ] 阶段 10 的资产、内容制作、扩展生态、工程质量、平台发布和完整样例游戏均按四级成熟度记录并通过最终项目验收。
- [ ] C# 编译、断点调试、构建/部署、代码/资源热重载有自动化和真机验证。
- [ ] Android/Windows 共享模式双向项目与资产往返测试通过后才能正式启用。

