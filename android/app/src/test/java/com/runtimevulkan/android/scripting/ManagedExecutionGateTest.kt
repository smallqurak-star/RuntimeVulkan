package com.runtimevulkan.android.scripting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ManagedExecutionGateTest {
    private val registration = RuntimePackageRegistrationDecision(
        RuntimePackageRegistrationStatus.METADATA_REGISTERED,
        "dotnet-coreclr-android", "11.0.1", "/runtime",
        "RUNTIME_PACKAGE_METADATA_REGISTERED", "metadata",
    )

    @Test
    fun trustRootIsFirstBarrier() {
        val result = ManagedExecutionGate.evaluate(registration, false, true, true, true, true)
        assertEquals(ManagedExecutionGateStatus.TRUST_ROOT_UNAVAILABLE, result.status)
        assertFalse(result.enabled)
    }

    @Test
    fun compilerAndBridgeAreRequired() {
        val bridge = ManagedExecutionGate.evaluate(registration, true, true, false, true, true)
        val compiler = ManagedExecutionGate.evaluate(registration, true, true, true, false, true)
        assertEquals(ManagedExecutionGateStatus.BRIDGE_UNAVAILABLE, bridge.status)
        assertEquals(ManagedExecutionGateStatus.COMPILER_UNAVAILABLE, compiler.status)
    }

    @Test
    fun allMetadataReadyStillRemainsDisabledWithoutExplicitRequest() {
        val result = ManagedExecutionGate.evaluate(registration, true, true, true, true, false)
        assertEquals(ManagedExecutionGateStatus.DISABLED_BY_POLICY, result.status)
        assertFalse(result.enabled)
    }

    @Test
    fun explicitRequestIsTheOnlyPathToEnabledState() {
        val result = ManagedExecutionGate.evaluate(registration, true, true, true, true, true)
        assertEquals(ManagedExecutionGateStatus.ENABLED, result.status)
        assert(result.enabled)
    }
}
