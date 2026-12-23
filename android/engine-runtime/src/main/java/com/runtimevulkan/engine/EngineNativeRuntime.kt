package com.runtimevulkan.engine

import android.content.Context
import android.util.Log
import android.view.Surface

internal object EngineNativeRuntime {
    @Volatile private var loaded = false
    @Volatile private var activeVersionName = BuildConfig.ENGINE_VERSION
    @Volatile private var activeVersionCode = BuildConfig.ENGINE_VERSION_CODE
    @Volatile private var activePatchRevision = BuildConfig.ENGINE_PATCH_REVISION
    @Volatile private var activePatchDate = BuildConfig.PATCH_DATE
    @Volatile private var activeHotPatched = false

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        val updatedLibrary = EngineUpdateStore.activeLibrary(context.filesDir)
        if (updatedLibrary != null) {
            try {
                System.load(updatedLibrary.absolutePath)
                check(apiVersion() == BuildConfig.ENGINE_API_VERSION) {
                    "Engine patch native API version does not match the app."
                }
                val update = EngineUpdateStore.current(context)
                activeVersionName = update.versionName
                activeVersionCode = update.versionCode
                activePatchRevision = update.patchRevision
                activePatchDate = update.patchDate
                activeHotPatched = true
                loaded = true
                Log.i("RuntimeVulkanEngine", "Loaded engine patch $activeVersionName")
                return
            } catch (error: Throwable) {
                EngineUpdateStore.clearActive(context)
                throw IllegalStateException("Engine patch failed native API validation; disabled for the next process start.", error)
            }
        }
        System.loadLibrary("runtime_android")
        check(apiVersion() == BuildConfig.ENGINE_API_VERSION) {
            "Built-in engine native API version does not match the app."
        }
        activeVersionName = BuildConfig.ENGINE_VERSION
        activeVersionCode = BuildConfig.ENGINE_VERSION_CODE
        activePatchRevision = BuildConfig.ENGINE_PATCH_REVISION
        activePatchDate = BuildConfig.PATCH_DATE
        activeHotPatched = false
        loaded = true
    }

    fun versionName(): String = activeVersionName
    fun versionCode(): Int = activeVersionCode
    fun patchRevision(): Int = activePatchRevision
    fun patchDate(): String = activePatchDate
    fun hotPatched(): Boolean = activeHotPatched

    external fun apiVersion(): Int
    external fun vulkanApiVersion(): Int
    external fun frameMetrics(): FloatArray
    external fun runtimeDiagnostics(): String
    external fun attachSurface(surface: Surface): String
    external fun resizeSurface(width: Int, height: Int)
    external fun setScene(objects: FloatArray, camera: FloatArray)
    external fun detachSurface()
    external fun injectSurfaceLostForTest(): Boolean
    external fun injectDeviceLostForTest(): Boolean
}
