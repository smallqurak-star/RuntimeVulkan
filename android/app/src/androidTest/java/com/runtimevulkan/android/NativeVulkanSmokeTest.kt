package com.runtimevulkan.android

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeVulkanSmokeTest {
    @Test
    fun runtimeServiceCreatesRendersResizesAndReattachesSurface() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val client = EngineServiceClient(context)
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        var replacementTexture: SurfaceTexture? = null
        var replacementSurface: Surface? = null

        try {
            assertEquals(BuildConfig.ENGINE_API_VERSION, client.apiVersion())
            assertEquals(BuildConfig.ENGINE_VERSION_TARGET, client.engineVersionName())
            assertTrue("Vulkan instance version was not reported", client.vulkanApiVersion() > 0)

            texture = SurfaceTexture(false).apply { setDefaultBufferSize(640, 360) }
            surface = Surface(texture)
            val attachReport = client.attachSurface(surface)
            assertTrue("Native Vulkan attach failed: $attachReport", attachReport.startsWith("OK|"))
            assertTrue("Logical device or swapchain was not created: $attachReport", attachReport.contains(":swapchain=scene-renderer"))

            awaitDiagnostics(client, "first surface renders") {
                it.contains("Renderer=running") && client.frameMetrics().getOrNull(2)?.let { frames -> frames > 0f } == true
            }

            texture.setDefaultBufferSize(800, 450)
            client.resizeSurface(800, 450)
            awaitDiagnostics(client, "surface resize reaches Vulkan swapchain") {
                it.contains("Surface=800x450") && it.contains("Swapchain=800x450")
            }

            client.detachSurface()
            awaitDiagnostics(client, "first surface detaches") { it.contains("Renderer=stopped") }
            surface.release()
            surface = null
            texture.release()
            texture = null

            replacementTexture = SurfaceTexture(false).apply { setDefaultBufferSize(960, 540) }
            replacementSurface = Surface(replacementTexture)
            val replacementReport = client.attachSurface(replacementSurface)
            assertTrue("Native Vulkan reattach failed: $replacementReport", replacementReport.startsWith("OK|"))
            awaitDiagnostics(client, "replacement surface renders") {
                it.contains("Renderer=running") && client.frameMetrics().getOrNull(2)?.let { frames -> frames > 0f } == true
            }
        } finally {
            runCatching { client.detachSurface() }
            runCatching { client.close() }
            replacementSurface?.release()
            replacementTexture?.release()
            surface?.release()
            texture?.release()
        }
    }

    private fun awaitDiagnostics(
        client: EngineServiceClient,
        description: String,
        timeoutMillis: Long = 15_000,
        condition: (String) -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        var diagnostics = "not available"
        while (SystemClock.elapsedRealtime() < deadline) {
            diagnostics = client.runtimeDiagnostics()
            if (condition(diagnostics)) return
            SystemClock.sleep(50)
        }
        assertTrue("Timed out waiting for $description; last diagnostics: $diagnostics", false)
    }
}
