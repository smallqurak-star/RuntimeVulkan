package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RuntimePackageRegistrationPolicyTest {
    @Test
    fun trustRootIsRequiredBeforeMetadataRegistration() {
        val snapshot = snapshot(
            trustRoot = RuntimePackageTrustRoot.unconfigured(),
            active = RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.ACTIVE,
                "valid",
                File("/runtime"),
                manifest(),
            ),
        )

        val decision = RuntimePackageRegistrationPolicy.evaluate(snapshot)

        assertEquals(RuntimePackageRegistrationStatus.TRUST_ROOT_UNAVAILABLE, decision.status)
        assertFalse(decision.managedExecutionEnabled)
    }

    @Test
    fun missingActivePackageIsNotRegistered() {
        val keyRoot = RuntimePackageTrustRootTestKey.valid()
        val snapshot = snapshot(
            trustRoot = keyRoot,
            active = RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.NO_ACTIVE_PACKAGE,
                "none",
            ),
        )

        val decision = RuntimePackageRegistrationPolicy.evaluate(snapshot)

        assertEquals(RuntimePackageRegistrationStatus.PACKAGE_UNAVAILABLE, decision.status)
    }

    @Test
    fun verifiedMetadataCanRegisterButNeverEnablesExecution() {
        val snapshot = snapshot(
            trustRoot = RuntimePackageTrustRootTestKey.valid(),
            active = RuntimePackageActiveInspection(
                RuntimePackageActiveInspectionCode.ACTIVE,
                "valid",
                File("/runtime"),
                manifest(),
            ),
        )

        val decision = RuntimePackageRegistrationPolicy.evaluate(snapshot)

        assertEquals(RuntimePackageRegistrationStatus.METADATA_REGISTERED, decision.status)
        assertFalse(decision.managedExecutionEnabled)
        assertEquals("dotnet-coreclr-android", decision.runtimeId)
    }

    private fun snapshot(
        trustRoot: RuntimePackageTrustRootResolution,
        active: RuntimePackageActiveInspection,
    ): ScriptRuntimeStartupSnapshot {
        val initial = ScriptRuntimeStartupSnapshot(
        trustRoot = trustRoot,
        activePackage = active,
        bridgePolicy = RuntimeBridgePolicyDecision(
            RuntimeBridgePolicyStatus.OPTIONAL_NOT_PRESENT,
            "RUNTIME_BRIDGE_OPTIONAL_NOT_PRESENT",
            "optional",
        ),
        decision = ScriptRuntimeStartupPolicy.evaluate(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            trustRoot,
            packageAvailable = active.active,
            compilerAvailable = false,
        ),
        registration = RuntimePackageRegistrationDecision(
            RuntimePackageRegistrationStatus.TRUST_ROOT_UNAVAILABLE,
            diagnosticCode = "RUNTIME_PACKAGE_TRUST_ROOT_UNAVAILABLE",
            message = "placeholder",
        ),
        executionGate = ManagedExecutionGateDecision(
            ManagedExecutionGateStatus.TRUST_ROOT_UNAVAILABLE,
            false,
            "SCRIPT_EXECUTION_TRUST_ROOT_UNAVAILABLE",
            "placeholder",
        ),
        )
        return initial.copy(registration = RuntimePackageRegistrationPolicy.evaluate(initial))
    }

    private fun manifest() = RuntimePackageArchiveManifest(
        packageAbiVersion = 1,
        scriptAbiVersion = 1,
        runtimeId = "dotnet-coreclr-android",
        runtimeVersion = "11.0.1",
        compilerId = "dotnet-sdk",
        compilerVersion = "11.0.101",
        abi = "arm64-v8a",
        artifact = RuntimePackageArchiveFile(
            "runtime-packages/arm64-v8a/coreclr.rvpackage", 1,
            "0".repeat(64),
        ),
        licenseNotices = listOf(RuntimePackageArchiveFile("licenses/MIT.txt", 1, "0".repeat(64))),
    )
}

private object RuntimePackageTrustRootTestKey {
    fun valid(): RuntimePackageTrustRootResolution {
        val pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        return RuntimePackageTrustRootResolution(
            RuntimePackageTrustRootStatus.CONFIGURED,
            pair.public,
            "0".repeat(64),
            "valid",
        )
    }
}
