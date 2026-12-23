package com.runtimevulkan.android.ui

import android.graphics.SurfaceTexture
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.runtimevulkan.android.EngineServiceClient
import com.runtimevulkan.android.NativeRendererRecoveryRelay
import com.runtimevulkan.android.NativeSurfaceOperations
import com.runtimevulkan.android.NativeSurfaceQueue
import com.runtimevulkan.android.NativeSurfaceWorkers
import com.runtimevulkan.android.NativeTextureLifecycle

@Composable
internal fun NativeVulkanSurface(
    engineClient: EngineServiceClient,
    modifier: Modifier = Modifier,
    rendererRecovery: NativeRendererRecoveryRelay,
) {
    val activity = LocalView.current.context as? ComponentActivity
    val lifecycle = activity?.lifecycle
    val surfaceQueue = remember {
        NativeSurfaceQueue(
            operations = object : NativeSurfaceOperations<Surface> {
                override fun attach(surface: Surface) = engineClient.attachSurface(surface)
                override fun resize(width: Int, height: Int) = engineClient.resizeSurface(width, height)
                override fun detach() = engineClient.detachSurface()
                override fun release(surface: Surface) = surface.release()
            },
            onAttached = { Log.i("RuntimeVulkan", "Vulkan scene attach: $it") },
            onError = { message, error ->
                if (error == null) Log.e("RuntimeVulkan", message)
                else Log.e("RuntimeVulkan", message, error)
            },
            executor = NativeSurfaceWorkers.runtime,
            sessionRegistry = NativeSurfaceWorkers.runtimeSessions,
        )
    }
    val textureLifecycle = remember(surfaceQueue, lifecycle) {
        NativeTextureLifecycle<SurfaceTexture, Surface>(
            queue = surfaceQueue,
            createSurface = { texture -> Surface(texture) },
            initiallyForeground = lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true,
        )
    }
    DisposableEffect(lifecycle, textureLifecycle) {
        rendererRecovery.bind(textureLifecycle::observeRendererDiagnostics)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> textureLifecycle.setForeground(true)
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> textureLifecycle.setForeground(false)
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            rendererRecovery.bind(null)
            lifecycle?.removeObserver(observer)
            textureLifecycle.close()
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                isFocusable = false
                isClickable = false
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                        textureLifecycle.available(surfaceTexture, width, height)
                    }

                    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                        textureLifecycle.sizeChanged(width, height)
                        Log.i("RuntimeVulkan", "Vulkan viewport resized: " + width + "x" + height)
                    }

                    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                        textureLifecycle.destroyed()
                        Log.i("RuntimeVulkan", "Vulkan scene detached")
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                }
            }
        },
    )
}
