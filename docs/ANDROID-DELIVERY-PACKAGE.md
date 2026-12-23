# Android 3D Editor Delivery Package

> Current workspace checkpoint: APP and built-in engine `0.1.56` / versionCode 57, app patch `r56`, engine patch revision 54, patch date `2026-12-08`. The source-plus-APK archive includes the synchronized Debug APK at `artifacts/runtimevulkan-android-debug.apk` (SHA-256 `83E5C6CDEAD73E7C620AA636C35B37B7297F5F366ED583F7A25055938A7403A8`). This APK was built offline and installed/launched on V2417A; both saved scene hashes remained unchanged. JVM tests report 176 passing tests; the compiler production boundary now pins runtime/compiler identity, ABI, and target framework while managed execution remains disabled. Exact current progress, test evidence, and resume point are in [`WORKSPACE-CHECKPOINT-2026-12-08.md`](WORKSPACE-CHECKPOINT-2026-12-08.md), [`ANDROID-PROGRESS.md`](ANDROID-PROGRESS.md), and [`SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md`](SCRIPT-COMPILER-PRODUCTION-BOUNDARY.md).

## Package contents

The current handoff archive contains the working-tree source snapshot for the RuntimeVulkan Windows/C++ project and Android/Kotlin project, the Gradle wrapper, project documentation and comparison diagrams, device-smoke screenshots, the complete user-confirmed Android editor specification and staged plan, the checkpoint document, and a Debug APK at `artifacts/runtimevulkan-android-debug.apk`. Build caches, historical APKs, device backups, and signing keys are excluded.

The package is a source handoff, not a claim that every listed roadmap feature is implemented. Android now has a C++20/JNI/Vulkan Surface host, logical device, swapchain, resize-triggered recreation, continuous frame loop, NDK shader build chain, JNI scene snapshots, and a depth-tested primitive scene renderer. The `.1.26` renderer and editor grid/axes are visible in the V2417A screenshot; this is visual smoke evidence, not physical gesture acceptance. Full render-pipeline extensibility, simulation, assets, and the Android/Windows project round trip remain future work.

## Historical handoff package validation

The results below describe the static handoff package snapshot and are not the current `.1.26` validation. The current source, APK hashes, and 81/81 JVM plus 18/18 API 31 instrumentation results are recorded in `ANDROID-PROGRESS.md` and `android/README.md`.

- Android Gradle Plugin 9.4.1 and Gradle 9.6.0 Debug APK build: passed.
- Android JVM unit tests: 32/32 passed (11 repository, 9 `SceneCodec`, 5 `SceneHistory`, 3 viewport gesture, 2 viewport selection, and 2 native-scene snapshot tests).
- Windows/C++ runtime CTest suite: 3/3 passed in the existing Debug build.
- Device validation (historical `.1.25` snapshot): V2417A / Android 16/API 36 previously passed landscape smoke checks for first-screen navigation, mandatory mode/template/configuration, draggable configuration scrollbar, project creation, editor/runtime entry, pause/single-step/stop, SAF project export/import, second-confirmation replacement, Vulkan logical-device/swapchain creation, resize-triggered swapchain recreation, 2,641 continuous native clear/present frames, and orderly Surface detach. At that earlier checkpoint APP/engine `.1.25` was installed; the scene hash was recorded unchanged through installation, test cleanup, exact restore, and physical viewport inspection. Single-pointer left/up checks are documented in `docs/device-smoke/stage3-0.1.25-*.png`. The V2417A instrumentation batch was partial: native Vulkan smoke passed, system-bars visibility failed after 614.059 seconds, and the package was restored from the pre-test archive. The separate `.1.26` checkpoint verified install/open and the unchanged scene hash but did not run phone instrumentation. ADB shell input does not provide physical multi-touch injection on this device. Tablets and foldables remain untested.

The local Android SDK is not included. Builds require JDK 17+ (the development machine used JDK 21), Android SDK Platform 37.2, Android Build Tools 36.x, and network access for dependencies on first build.

## User-confirmed product choices

The complete decision ledger and implementation acceptance plan is in [`ANDROID_3D_EDITOR_SPEC_AND_PLAN.md`](ANDROID_3D_EDITOR_SPEC_AND_PLAN.md). It records the Unity Hub-style project library, mandatory Android/Windows mode choice, left-list/right-preview template screen, project configuration layout C, editor layouts A/B/C, default layout A, Android 12 minimum, Vulkan target, manual save, runtime overlay behavior, project aspect choices, template set, and the later C#/compile/debug/build/hot-reload phases.
