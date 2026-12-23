package com.runtimevulkan.android

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal interface NativeSurfaceOperations<T> {
    fun attach(surface: T): String
    fun resize(width: Int, height: Int)
    fun detach()
    fun release(surface: T)
}

internal class NativeSurfaceSessionRegistry {
    internal data class Claim(val token: Long, val releasePrevious: (() -> Unit)?)

    private data class Session(val token: Long, val releaseSurface: () -> Unit)

    private var nextToken = 0L
    private var current: Session? = null

    @Synchronized
    fun claim(releaseSurface: () -> Unit): Claim {
        val previous = current
        val token = ++nextToken
        current = Session(token, releaseSurface)
        return Claim(token, previous?.releaseSurface)
    }

    @Synchronized
    fun isOwner(token: Long): Boolean = current?.token == token

    @Synchronized
    fun releaseIfOwner(token: Long): Boolean {
        if (current?.token != token) return false
        current = null
        return true
    }
}

private class NativeSurfaceLease<T>(val surface: T) {
    val released = AtomicBoolean(false)
    var token = 0L
    var releasePrevious: (() -> Unit)? = null
}

internal class NativeSurfaceQueue<T>(
    private val operations: NativeSurfaceOperations<T>,
    private val onAttached: (String) -> Unit,
    private val onError: (String, Throwable?) -> Unit,
    executor: ExecutorService? = null,
    private val ownsExecutor: Boolean = executor == null,
    private val sessionRegistry: NativeSurfaceSessionRegistry = NativeSurfaceSessionRegistry(),
) : AutoCloseable {
    private val executor = executor ?: Executors.newSingleThreadExecutor { task ->
        Thread(task, "RuntimeVulkanSurface").apply { isDaemon = true }
    }
    private var activeLease: NativeSurfaceLease<T>? = null
    private var closed = false

    @Synchronized
    fun attach(surface: T, width: Int, height: Int, onComplete: (Boolean) -> Unit = {}) {
        if (closed) {
            releaseUnclaimed(surface)
            complete(onComplete, false)
            return
        }

        val lease = NativeSurfaceLease(surface)
        val claim = sessionRegistry.claim { releaseSurface(lease) }
        lease.token = claim.token
        lease.releasePrevious = claim.releasePrevious
        activeLease = lease
        enqueue(lease, onComplete) {
            if (!sessionRegistry.isOwner(lease.token)) {
                releasePrevious(lease)
                releaseSurface(lease)
                clearIfActive(lease)
                complete(onComplete, false)
                return@enqueue
            }

            val attachResult = runCatching { operations.attach(surface) }
            releasePrevious(lease)
            if (!sessionRegistry.isOwner(lease.token)) {
                releaseSurface(lease)
                clearIfActive(lease)
                complete(onComplete, false)
                return@enqueue
            }

            val result = attachResult.getOrElse {
                reportError("Vulkan surface attach failed", it)
                retire(lease)
                complete(onComplete, false)
                return@enqueue
            }
            if (result.startsWith("ERR|")) {
                reportError(result.removePrefix("ERR|"), null)
                retire(lease)
                complete(onComplete, false)
                return@enqueue
            }

            val resizeResult = runCatching { operations.resize(width, height) }
            if (resizeResult.isFailure) {
                reportError("Vulkan surface resize failed", resizeResult.exceptionOrNull())
                retire(lease)
                complete(onComplete, false)
                return@enqueue
            }
            if (!sessionRegistry.isOwner(lease.token)) {
                releaseSurface(lease)
                clearIfActive(lease)
                complete(onComplete, false)
                return@enqueue
            }

            runCatching { onAttached(result) }
                .onFailure { reportError("Vulkan attach reporting failed", it) }
            complete(onComplete, true)
        }
    }

    @Synchronized
    fun resize(width: Int, height: Int) {
        val lease = activeLease ?: return
        if (closed) return
        try {
            executor.execute {
                if (!sessionRegistry.isOwner(lease.token)) return@execute
                runCatching { operations.resize(width, height) }
                    .onFailure {
                        reportError("Vulkan surface resize failed", it)
                        retire(lease)
                    }
            }
        } catch (error: Throwable) {
            reportError("Vulkan surface resize could not be queued", error)
        }
    }

    @Synchronized
    fun detach() {
        if (closed) return
        val lease = activeLease ?: return
        activeLease = null
        try {
            executor.execute { retire(lease) }
        } catch (error: Throwable) {
            reportError("Vulkan surface detach could not be queued", error)
            sessionRegistry.releaseIfOwner(lease.token)
            releaseSurface(lease)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        val lease = activeLease
        activeLease = null
        if (lease != null) {
            try {
                executor.execute { retire(lease) }
            } catch (error: Throwable) {
                reportError("Vulkan surface detach could not be queued", error)
                sessionRegistry.releaseIfOwner(lease.token)
                releaseSurface(lease)
            }
        }
        if (ownsExecutor) executor.shutdown()
    }

    internal fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean =
        executor.awaitTermination(timeout, unit)

    internal fun awaitIdle(timeout: Long, unit: TimeUnit): Boolean = try {
        if (executor.isShutdown) {
            executor.awaitTermination(timeout, unit)
        } else {
            executor.submit {}.get(timeout, unit)
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun enqueue(
        lease: NativeSurfaceLease<T>,
        onComplete: (Boolean) -> Unit,
        task: () -> Unit,
    ) {
        try {
            executor.execute(task)
        } catch (error: Throwable) {
            reportError("Vulkan surface attach could not be queued", error)
            releasePrevious(lease)
            sessionRegistry.releaseIfOwner(lease.token)
            releaseSurface(lease)
            clearIfActive(lease)
            complete(onComplete, false)
        }
    }

    private fun retire(lease: NativeSurfaceLease<T>) {
        if (sessionRegistry.releaseIfOwner(lease.token)) {
            runCatching { operations.detach() }
                .onFailure { reportError("Vulkan surface detach failed", it) }
        }
        releaseSurface(lease)
        clearIfActive(lease)
    }

    private fun releasePrevious(lease: NativeSurfaceLease<T>) {
        val release = lease.releasePrevious ?: return
        lease.releasePrevious = null
        runCatching { release() }
            .onFailure { reportError("Previous Android Surface release failed", it) }
    }

    private fun releaseSurface(lease: NativeSurfaceLease<T>) {
        if (!lease.released.compareAndSet(false, true)) return
        runCatching { operations.release(lease.surface) }
            .onFailure { reportError("Android Surface release failed", it) }
    }

    private fun releaseUnclaimed(surface: T) {
        runCatching { operations.release(surface) }
            .onFailure { reportError("Android Surface release failed", it) }
    }

    @Synchronized
    private fun clearIfActive(lease: NativeSurfaceLease<T>) {
        if (activeLease === lease) activeLease = null
    }

    private fun reportError(message: String, error: Throwable?) {
        try {
            onError(message, error)
        } catch (_: Throwable) {}
    }

    private fun complete(callback: (Boolean) -> Unit, attached: Boolean) {
        try {
            callback(attached)
        } catch (_: Throwable) {}
    }
}

internal object NativeSurfaceWorkers {
    val runtime: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "RuntimeVulkanSurface").apply { isDaemon = true }
        }
    }
    val runtimeSessions = NativeSurfaceSessionRegistry()
}

internal class NativeTextureLifecycle<TTexture : Any, TSurface : Any>(
    private val queue: NativeSurfaceQueue<TSurface>,
    private val createSurface: (TTexture) -> TSurface,
    initiallyForeground: Boolean,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var texture: TTexture? = null
    private var width = 0
    private var height = 0
    private var foreground = initiallyForeground
    private var closed = false
    private var attachPending = false
    private var reattachRequested = false
    private var recoveryAttemptCount = 0
    private var nextRecoveryAtMillis = 0L
    private var rendererRunningSinceMillis: Long? = null

    @Synchronized
    fun available(texture: TTexture, width: Int, height: Int) {
        if (closed) return
        this.texture = texture
        this.width = width.coerceAtLeast(0)
        this.height = height.coerceAtLeast(0)
        attachIfForeground()
    }

    @Synchronized
    fun sizeChanged(width: Int, height: Int) {
        if (closed) return
        this.width = width.coerceAtLeast(0)
        this.height = height.coerceAtLeast(0)
        if (foreground) queue.resize(this.width, this.height)
    }

    @Synchronized
    fun destroyed() {
        if (closed) return
        texture = null
        width = 0
        height = 0
        queue.detach()
    }

    @Synchronized
    fun setForeground(foreground: Boolean) {
        if (closed) return
        if (this.foreground == foreground) return
        this.foreground = foreground
        if (foreground) attachIfForeground() else {
            reattachRequested = false
            queue.detach()
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        texture = null
        queue.close()
    }

    @Synchronized
    fun observeRendererDiagnostics(diagnostics: String): Boolean {
        if (closed) return false
        val now = nowMillis()
        if (diagnostics.contains("Renderer=running")) {
            if (rendererRunningSinceMillis == null) rendererRunningSinceMillis = now
            if (now - rendererRunningSinceMillis!! >= STABLE_RUNNING_MILLIS) {
                recoveryAttemptCount = 0
                nextRecoveryAtMillis = 0L
            }
            return false
        }

        if (!diagnostics.contains("Renderer=stopped")) return false
        rendererRunningSinceMillis = null
        if (!foreground || texture == null || width <= 0 || height <= 0 || attachPending ||
            now < nextRecoveryAtMillis
        ) {
            return false
        }

        val delay = recoveryDelay(recoveryAttemptCount)
        recoveryAttemptCount = (recoveryAttemptCount + 1).coerceAtMost(MAX_RECOVERY_ATTEMPTS)
        nextRecoveryAtMillis = now + delay
        return attachIfForeground(recovery = true)
    }

    @Synchronized
    fun recoverIfRendererStopped(diagnostics: String): Boolean =
        observeRendererDiagnostics(diagnostics)

    private fun attachIfForeground(recovery: Boolean = false): Boolean {
        val currentTexture = texture ?: return false
        if (!foreground || width <= 0 || height <= 0 || closed) return false
        if (attachPending) {
            reattachRequested = true
            return false
        }

        attachPending = true
        try {
            queue.attach(createSurface(currentTexture), width, height) { attached ->
                synchronized(this) {
                    attachPending = false
                    if (!attached && !recovery) recordInitialAttachFailure()
                    if (reattachRequested) {
                        reattachRequested = false
                        attachIfForeground()
                    }
                }
            }
            return true
        } catch (error: Throwable) {
            attachPending = false
            if (!recovery) recordInitialAttachFailure()
            throw error
        }
    }

    private fun recordInitialAttachFailure() {
        val delay = recoveryDelay(recoveryAttemptCount)
        recoveryAttemptCount = (recoveryAttemptCount + 1).coerceAtMost(MAX_RECOVERY_ATTEMPTS)
        nextRecoveryAtMillis = nowMillis() + delay
    }

    private fun recoveryDelay(attemptCount: Int): Long =
        (RECOVERY_BASE_DELAY_MILLIS shl attemptCount.coerceAtMost(5))
            .coerceAtMost(RECOVERY_MAX_DELAY_MILLIS)

    private companion object {
        const val RECOVERY_BASE_DELAY_MILLIS = 1_000L
        const val RECOVERY_MAX_DELAY_MILLIS = 30_000L
        const val STABLE_RUNNING_MILLIS = 10_000L
        const val MAX_RECOVERY_ATTEMPTS = 30
    }
}

internal class NativeRendererRecoveryRelay {
    @Volatile
    private var recoveryHandler: ((String) -> Unit)? = null

    fun bind(handler: ((String) -> Unit)?) {
        recoveryHandler = handler
    }

    fun observe(diagnostics: String) {
        recoveryHandler?.invoke(diagnostics)
    }
}
