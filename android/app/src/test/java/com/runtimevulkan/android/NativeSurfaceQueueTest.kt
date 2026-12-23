package com.runtimevulkan.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class NativeSurfaceQueueTest {
    @Test
    fun surfaceOperationsRunOffCallerThreadInLifecycleOrder() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = { events += "reported:$it" },
            onError = { message, _ -> events += "error:$message" },
        )

        queue.attach("surface", 2800, 1260)
        queue.resize(1920, 1080)
        queue.detach()
        queue.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(
            listOf(
                "attach:surface",
                "resize:2800x1260",
                "reported:OK|surface",
                "resize:1920x1080",
                "detach",
                "release:surface",
            ),
            events,
        )
    }

    @Test
    fun replacementDetachesOldSurfaceBeforeAttachingNewSurface() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )

        queue.attach("old", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        queue.attach("new", 1200, 800)
        queue.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(
            listOf(
                "attach:old",
                "resize:800x600",
                "attach:new",
                "release:old",
                "resize:1200x800",
                "detach",
                "release:new",
            ),
            events,
        )
    }

    @Test
    fun backgroundStopsSurfaceAndForegroundReattachesAtLatestSize() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val surfaceNumber = AtomicInteger()
        val lifecycle = NativeTextureLifecycle<String, String>(queue, { texture -> "$texture-${surfaceNumber.incrementAndGet()}" }, true)

        lifecycle.available("texture", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.setForeground(false)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.sizeChanged(1200, 800)
        lifecycle.setForeground(true)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.destroyed()
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(
            listOf(
                "attach:texture-1",
                "resize:800x600",
                "detach",
                "release:texture-1",
                "attach:texture-2",
                "resize:1200x800",
                "detach",
                "release:texture-2",
            ),
            events,
        )
    }

    @Test
    fun destroyedTextureRecreatesRendererWithNewTextureAndExtent() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val lifecycle = NativeTextureLifecycle<String, String>(
            queue = queue,
            createSurface = { texture -> "surface:$texture" },
            initiallyForeground = true,
        )

        lifecycle.available("texture-1", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.destroyed()
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.available("texture-2", 1440, 900)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(
            listOf(
                "attach:surface:texture-1", "resize:800x600", "detach", "release:surface:texture-1",
                "attach:surface:texture-2", "resize:1440x900", "detach", "release:surface:texture-2",
            ),
            events,
        )
    }

    @Test
    fun repeatedTextureLifecycleCyclesReleaseEverySurfaceExactlyOnce() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val lifecycle = NativeTextureLifecycle<String, String>(
            queue = queue,
            createSurface = { texture -> "surface:$texture" },
            initiallyForeground = true,
        )

        repeat(16) { cycle ->
            val width = 800 + cycle * 16
            val height = 600 + cycle * 12
            lifecycle.available("texture-$cycle", width, height)
            assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
            lifecycle.sizeChanged(width + 320, height + 180)
            assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
            lifecycle.destroyed()
            assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        }
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(16, events.count { it.startsWith("attach:") })
        assertEquals(16, events.count { it == "detach" })
        repeat(16) { cycle ->
            assertEquals(1, events.count { it == "release:surface:texture-$cycle" })
        }
        assertFalse(events.any { it.startsWith("error:") })
    }

    @Test
    fun queuedStaleDetachCannotTearDownNewerSurfaceSession() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val worker = Executors.newSingleThreadExecutor()
        val sessions = NativeSurfaceSessionRegistry()
        val blockerStarted = CountDownLatch(1)
        val unblockWorker = CountDownLatch(1)
        worker.submit {
            blockerStarted.countDown()
            assertTrue(unblockWorker.await(5, TimeUnit.SECONDS))
        }
        assertTrue(blockerStarted.await(5, TimeUnit.SECONDS))

        val staleAttachCompleted = CountDownLatch(1)
        val currentAttachCompleted = CountDownLatch(1)
        val staleQueue = NativeSurfaceQueue(
            operations(events), { events += "reported:$it" }, { message, _ -> events += "error:$message" },
            executor = worker, ownsExecutor = false, sessionRegistry = sessions,
        )
        val currentQueue = NativeSurfaceQueue(
            operations(events), { events += "reported:$it" }, { message, _ -> events += "error:$message" },
            executor = worker, ownsExecutor = false, sessionRegistry = sessions,
        )

        staleQueue.attach("stale", 800, 600) { attached ->
            assertFalse(attached)
            staleAttachCompleted.countDown()
        }
        staleQueue.detach()
        currentQueue.attach("current", 1440, 900) { attached ->
            assertTrue(attached)
            currentAttachCompleted.countDown()
        }
        unblockWorker.countDown()

        assertTrue(staleAttachCompleted.await(5, TimeUnit.SECONDS))
        assertTrue(currentAttachCompleted.await(5, TimeUnit.SECONDS))
        worker.submit {}.get(5, TimeUnit.SECONDS)
        staleQueue.close()
        currentQueue.close()
        worker.submit {}.get(5, TimeUnit.SECONDS)
        worker.shutdown()
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))

        assertEquals(
            listOf(
                "release:stale",
                "attach:current",
                "resize:1440x900",
                "reported:OK|current",
                "detach",
                "release:current",
            ),
            events,
        )
    }

    @Test
    fun stoppedRendererRecoversOnFreshSurfaceAndLatestExtent() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val now = AtomicLong(0)
        val surfaceNumber = AtomicInteger()
        val lifecycle = NativeTextureLifecycle<String, String>(
            queue = queue,
            createSurface = { texture -> "$texture-${surfaceNumber.incrementAndGet()}" },
            initiallyForeground = true,
            nowMillis = now::get,
        )

        lifecycle.available("texture", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.sizeChanged(1200, 800)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(0)
        assertTrue(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        assertFalse(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=running"))
        now.set(999)
        assertFalse(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=stopped"))
        now.set(1_000)
        assertTrue(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(2_999)
        assertFalse(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=stopped"))
        now.set(3_000)
        assertTrue(lifecycle.recoverIfRendererStopped("GPU=test; Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(
            listOf(
                "attach:texture-1", "resize:800x600",
                "resize:1200x800",
                "attach:texture-2", "release:texture-1", "resize:1200x800",
                "attach:texture-3", "release:texture-2", "resize:1200x800",
                "attach:texture-4", "release:texture-3", "resize:1200x800",
                "detach", "release:texture-4",
            ),
            events,
        )
    }

    @Test
    fun failedAttachUsesExponentialRecoveryBackoff() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = object : NativeSurfaceOperations<String> {
                override fun attach(surface: String): String {
                    events += "attach:$surface"
                    return "ERR|device unavailable"
                }

                override fun resize(width: Int, height: Int) {
                    events += "resize:${width}x$height"
                }

                override fun detach() { events += "detach" }
                override fun release(surface: String) { events += "release:$surface" }
            },
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val now = AtomicLong(0)
        val lifecycle = NativeTextureLifecycle<String, String>(
            queue = queue,
            createSurface = { "surface" },
            initiallyForeground = true,
            nowMillis = now::get,
        )

        lifecycle.available("texture", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(999)
        assertFalse(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        now.set(1_000)
        assertTrue(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(2_999)
        assertFalse(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        now.set(3_000)
        assertTrue(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.setForeground(false)
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(3, events.count { it == "attach:surface" })
        assertFalse(events.any { it.startsWith("resize:") })
    }

    @Test
    fun stoppingRendererWhileBackgroundOrWithoutTextureDoesNotRecover() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val lifecycle = NativeTextureLifecycle<String, String>(queue, { "surface" }, true)

        assertFalse(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        lifecycle.available("texture", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.setForeground(false)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        assertFalse(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        lifecycle.setForeground(true)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        lifecycle.destroyed()
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        assertFalse(lifecycle.recoverIfRendererStopped("Renderer=stopped"))
        lifecycle.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(2, events.count { it.startsWith("attach:") })
    }

    @Test
    fun separateRuntimeQueuesShareOneFifoWorker() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val worker = Executors.newSingleThreadExecutor()
        val sessions = NativeSurfaceSessionRegistry()
        val first = NativeSurfaceQueue(
            operations(events), { events += "reported:$it" }, { message, _ -> events += "error:$message" },
            worker, sessionRegistry = sessions,
        )
        val second = NativeSurfaceQueue(
            operations(events), { events += "reported:$it" }, { message, _ -> events += "error:$message" },
            worker, sessionRegistry = sessions,
        )

        first.attach("first", 800, 600)
        worker.submit {}.get(5, TimeUnit.SECONDS)
        second.attach("second", 1200, 800)
        first.close()
        second.close()
        worker.submit {}.get(5, TimeUnit.SECONDS)
        worker.shutdown()
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))

        assertEquals(
            listOf(
                "attach:first", "resize:800x600", "reported:OK|first",
                "attach:second", "release:first", "resize:1200x800", "reported:OK|second",
                "detach", "release:second",
            ),
            events,
        )
    }

    @Test
    fun throwingErrorCallbackDoesNotStrandAttachCompletion() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = object : NativeSurfaceOperations<String> {
                override fun attach(surface: String): String = error("native attach failed")
                override fun resize(width: Int, height: Int) = Unit
                override fun detach() { events += "detach" }
                override fun release(surface: String) { events += "release:$surface" }
            },
            onAttached = {},
            onError = { _, _ -> error("logging failed") },
        )
        val completed = AtomicInteger()

        queue.attach("surface", 800, 600) { attached ->
            assertFalse(attached)
            completed.incrementAndGet()
        }
        queue.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, completed.get())
        assertEquals(listOf("detach", "release:surface"), events)
    }

    @Test
    fun resizeFailureRetiresSurfaceOnlyOnce() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = object : NativeSurfaceOperations<String> {
                override fun attach(surface: String) = "OK|$surface"
                override fun resize(width: Int, height: Int) {
                    events += "resize"
                    error("swapchain resize failed")
                }
                override fun detach() { events += "detach" }
                override fun release(surface: String) { events += "release:$surface" }
            },
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )

        queue.attach("surface", 800, 600)
        queue.close()

        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1, events.count { it == "detach" })
        assertEquals(1, events.count { it == "release:surface" })
    }

    @Test
    fun stableRendererRunResetsRecoveryBackoff() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val queue = NativeSurfaceQueue(
            operations = operations(events),
            onAttached = {},
            onError = { message, _ -> events += "error:$message" },
        )
        val now = AtomicLong(0)
        val lifecycle = NativeTextureLifecycle<String, String>(queue, { "surface" }, true, now::get)

        lifecycle.available("texture", 800, 600)
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        assertTrue(lifecycle.observeRendererDiagnostics("Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(1_000)
        assertTrue(lifecycle.observeRendererDiagnostics("Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(2_000)
        lifecycle.observeRendererDiagnostics("Renderer=running")
        now.set(11_999)
        lifecycle.observeRendererDiagnostics("Renderer=running")
        now.set(12_000)
        lifecycle.observeRendererDiagnostics("Renderer=running")
        now.set(12_001)
        assertTrue(lifecycle.observeRendererDiagnostics("Renderer=stopped"))
        assertTrue(queue.awaitIdle(5, TimeUnit.SECONDS))
        now.set(13_000)
        assertFalse(lifecycle.observeRendererDiagnostics("Renderer=stopped"))
        now.set(13_001)
        assertTrue(lifecycle.observeRendererDiagnostics("Renderer=stopped"))
        lifecycle.close()
        assertTrue(queue.awaitTermination(5, TimeUnit.SECONDS))
    }

    private fun operations(events: MutableList<String>) = object : NativeSurfaceOperations<String> {
        override fun attach(surface: String): String {
            events += "attach:$surface"
            return "OK|$surface"
        }

        override fun resize(width: Int, height: Int) {
            events += "resize:${width}x$height"
        }

        override fun detach() {
            events += "detach"
        }

        override fun release(surface: String) {
            events += "release:$surface"
        }
    }
}
