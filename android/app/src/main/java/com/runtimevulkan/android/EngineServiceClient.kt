package com.runtimevulkan.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.view.Surface
import com.runtimevulkan.engine.IRuntimeEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class EngineServiceClient(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val serviceIntent = Intent().setComponent(
        ComponentName(appContext.packageName, "com.runtimevulkan.engine.RuntimeEngineService"),
    )
    private val lock = Any()
    @Volatile private var service: IRuntimeEngine? = null
    private var ready = CountDownLatch(1)
    private var bound = false
    private var bindError: Throwable? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            synchronized(lock) {
                service = IRuntimeEngine.Stub.asInterface(binder)
                bindError = null
                ready.countDown()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            synchronized(lock) {
                service = null
                ready = CountDownLatch(1)
            }
        }

        override fun onBindingDied(name: ComponentName) {
            synchronized(lock) {
                service = null
                bound = false
                ready = CountDownLatch(1)
            }
            runCatching { appContext.unbindService(this) }
            rebind()
        }

        override fun onNullBinding(name: ComponentName) {
            synchronized(lock) {
                bindError = IllegalStateException("引擎服务未提供 Binder 接口。")
                ready.countDown()
            }
        }
    }

    init { rebind() }

    fun apiVersion(): Int = remote().apiVersion().also { api ->
        require(api == BuildConfig.ENGINE_API_VERSION) {
            "引擎接口版本不兼容：主应用需要 ${BuildConfig.ENGINE_API_VERSION}，引擎提供 $api。"
        }
    }

    fun engineVersionName(): String = remote().engineVersionName()
    fun engineVersionCode(): Int = remote().engineVersionCode()
    fun patchRevision(): Int = remote().patchRevision()
    fun patchDate(): String = remote().patchDate()
    fun hotPatched(): Boolean = remote().hotPatched()
    fun vulkanApiVersion(): Int = remote().vulkanApiVersion()
    fun frameMetrics(): FloatArray = remote().frameMetrics()
    fun runtimeDiagnostics(): String = remote().runtimeDiagnostics()
    fun attachSurface(surface: Surface): String = remote().attachSurface(surface)
    fun resizeSurface(width: Int, height: Int) = remote().resizeSurface(width, height)
    fun setScene(objects: FloatArray, camera: FloatArray) = remote().setScene(objects, camera)
    fun detachSurface() = remote().detachSurface()
    fun injectSurfaceLostForTest(): Boolean = remote().injectSurfaceLostForTest()
    fun injectDeviceLostForTest(): Boolean = remote().injectDeviceLostForTest()
    fun processPssKb(): Int = remote().processPssKb()
    fun restartForHotUpdate() = remote().restartForHotUpdate()

    override fun close() {
        synchronized(lock) {
            if (!bound) return
            bound = false
            service = null
        }
        runCatching { appContext.unbindService(connection) }
    }

    private fun remote(): IRuntimeEngine {
        service?.let { return it.also { remote -> verifyApi(remote) } }
        val signal = synchronized(lock) { ready }
        if (!signal.await(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw IllegalStateException("等待独立引擎服务超时。")
        }
        bindError?.let { throw it }
        val remote = service ?: throw IllegalStateException("独立引擎服务尚未连接。")
        verifyApi(remote)
        return remote
    }

    private fun verifyApi(remote: IRuntimeEngine) {
        val actual = try {
            remote.apiVersion()
        } catch (error: RemoteException) {
            throw IllegalStateException("引擎服务连接中断。", error)
        }
        if (actual != BuildConfig.ENGINE_API_VERSION) {
            throw IllegalStateException("引擎接口版本不兼容：主应用需要 ${BuildConfig.ENGINE_API_VERSION}，引擎提供 $actual。")
        }
    }

    private fun rebind() {
        synchronized(lock) {
            if (bound) return
            bound = runCatching {
                appContext.bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE)
            }.onFailure { bindError = it }
                .getOrDefault(false)
            if (!bound) {
                if (bindError == null) bindError = IllegalStateException("无法启动独立引擎服务。")
                ready.countDown()
            }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 3L
    }
}
