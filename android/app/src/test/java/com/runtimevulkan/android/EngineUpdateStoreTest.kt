package com.runtimevulkan.android

import android.app.Application
import com.runtimevulkan.engine.BuildConfig
import com.runtimevulkan.engine.EngineUpdateStore
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EngineUpdateStoreTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @After
    fun removeTestEngineState() {
        EngineUpdateStore.clearActive(context)
        File(context.filesDir, "engine-updates").deleteRecursively()
    }

    @Test
    fun defaultVersionComesFromEngineBuildMetadata() {
        val current = EngineUpdateStore.current(context)

        assertEquals(BuildConfig.ENGINE_VERSION, current.versionName)
        assertEquals(BuildConfig.ENGINE_VERSION_CODE, current.versionCode)
        assertEquals(0, current.patchRevision)
        assertFalse(current.hotPatched)
    }

    @Test
    fun enginePatchActivatesAndRollbackReturnsToApkVersion() {
        val library = File(
            context.filesDir,
            "engine-updates/0.1.2-1/lib/arm64-v8a/libruntime_android.so",
        )
        library.parentFile!!.mkdirs()
        library.writeBytes(byteArrayOf(1, 2, 3))

        EngineUpdateStore.activate(context, "0.1.2", BuildConfig.ENGINE_VERSION_CODE + 1, 1, "2026-12-08")

        val patched = EngineUpdateStore.current(context)
        assertEquals("0.1.2", patched.versionName)
        assertEquals(1, patched.patchRevision)
        assertTrue(patched.hotPatched)
        assertEquals(library.canonicalFile, EngineUpdateStore.activeLibrary(context.filesDir)?.canonicalFile)

        EngineUpdateStore.clearActive(context)

        val restored = EngineUpdateStore.current(context)
        assertEquals(BuildConfig.ENGINE_VERSION, restored.versionName)
        assertFalse(restored.hotPatched)
    }
}
