package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptRuntimeStartupCoordinatorTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun startupInspectionDoesNotCreateStorageOrEnableManagedExecution() {
        val root = File(temporaryFolder.root, "runtime-packages")

        val snapshot = ScriptRuntimeStartupCoordinator.inspect(
            privateRoot = root,
            targetAbi = "arm64-v8a",
            projectRuntime = ProjectScriptRuntime.MANAGED_ADAPTER,
        )

        assertEquals(RuntimePackageActiveInspectionCode.NO_ACTIVE_PACKAGE, snapshot.activePackage.code)
        assertEquals(ScriptRuntimeStartupStatus.UNAVAILABLE_TRUST_ROOT, snapshot.decision.status)
        assertFalse(snapshot.decision.managedExecutionEnabled)
        assertFalse(root.exists())
    }

    @Test
    fun nativeOnlyStartupRemainsNativeEvenWhenMetadataIsAbsent() {
        val snapshot = ScriptRuntimeStartupCoordinator.inspect(
            privateRoot = File(temporaryFolder.root, "runtime-packages"),
            targetAbi = "arm64-v8a",
            projectRuntime = ProjectScriptRuntime.NONE,
        )

        assertEquals(ScriptRuntimeStartupStatus.NATIVE_ONLY, snapshot.decision.status)
        assertFalse(snapshot.decision.managedExecutionEnabled)
    }
}
