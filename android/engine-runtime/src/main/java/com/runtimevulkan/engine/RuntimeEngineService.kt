package com.runtimevulkan.engine

import android.app.Service
import android.content.Intent
import android.os.Debug
import android.os.IBinder
import android.os.Process
import android.util.Log
import android.view.Surface
import com.runtimevulkan.engine.IRuntimeEngine

class RuntimeEngineService : Service() {
    @Volatile private var restartRequested = false
    private val binder = object : IRuntimeEngine.Stub() {
        override fun apiVersion(): Int = EngineNativeRuntime.apiVersion()
        override fun engineVersionName(): String = EngineNativeRuntime.versionName()
        override fun engineVersionCode(): Int = EngineNativeRuntime.versionCode()
        override fun patchRevision(): Int = EngineNativeRuntime.patchRevision()
        override fun patchDate(): String = EngineNativeRuntime.patchDate()
        override fun hotPatched(): Boolean = EngineNativeRuntime.hotPatched()
        override fun vulkanApiVersion(): Int = EngineNativeRuntime.vulkanApiVersion()
        override fun frameMetrics(): FloatArray = EngineNativeRuntime.frameMetrics()
        override fun runtimeDiagnostics(): String = EngineNativeRuntime.runtimeDiagnostics() +
            "; EngineVersion=" + engineVersionName() + "; PatchDate=" + patchDate()
        override fun attachSurface(surface: Surface): String = EngineNativeRuntime.attachSurface(surface)
        override fun resizeSurface(width: Int, height: Int) = EngineNativeRuntime.resizeSurface(width, height)
        override fun setScene(objects: FloatArray, camera: FloatArray) = EngineNativeRuntime.setScene(objects, camera)
        override fun detachSurface() = EngineNativeRuntime.detachSurface()
        override fun injectSurfaceLostForTest(): Boolean = EngineNativeRuntime.injectSurfaceLostForTest()
        override fun injectDeviceLostForTest(): Boolean = EngineNativeRuntime.injectDeviceLostForTest()
        override fun processPssKb(): Int = Debug.getPss().toInt()
        override fun restartForHotUpdate() {
            restartRequested = true
            val processId = Process.myPid()
            Thread({
                Thread.sleep(250)
                Process.killProcess(processId)
            }, "EngineProcessRestart").apply {
                isDaemon = true
                start()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        EngineNativeRuntime.load(this)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        if (!restartRequested) {
            runCatching { EngineNativeRuntime.detachSurface() }
                .onFailure { Log.e("RuntimeVulkanEngine", "Renderer detach during service shutdown failed", it) }
        }
        super.onDestroy()
    }
}
