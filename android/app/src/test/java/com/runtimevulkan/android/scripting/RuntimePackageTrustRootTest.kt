package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import java.security.KeyPairGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimePackageTrustRootTest {
    @Test
    fun defaultTrustRootIsExplicitlyUnconfigured() {
        val root = RuntimePackageTrustRoot.unconfigured()

        assertEquals(RuntimePackageTrustRootStatus.UNCONFIGURED, root.status)
        assertFalse(root.usable)
        assertEquals(
            ScriptRuntimeStartupStatus.UNAVAILABLE_TRUST_ROOT,
            ScriptRuntimeStartupPolicy.evaluate(
                ProjectScriptRuntime.MANAGED_ADAPTER,
                root,
                packageAvailable = true,
                compilerAvailable = true,
            ).status,
        )
    }

    @Test
    fun validSpkiPemIsConfiguredAndFingerprinted() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = keyPair.public.encoded.let { bytes ->
            "-----BEGIN PUBLIC KEY-----\n" +
                java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(bytes) +
                "\n-----END PUBLIC KEY-----"
        }

        val root = RuntimePackageTrustRoot.fromSpkiPem(pem)

        assertEquals(RuntimePackageTrustRootStatus.CONFIGURED, root.status)
        assertTrue(root.usable)
        assertNotNull(root.publicKey)
        assertEquals(64, root.spkiSha256!!.length)
        val decision = ScriptRuntimeStartupPolicy.evaluate(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            root,
            packageAvailable = true,
            compilerAvailable = true,
        )
        assertEquals(ScriptRuntimeStartupStatus.READY_METADATA_ONLY, decision.status)
        assertFalse(decision.managedExecutionEnabled)
    }

    @Test
    fun malformedTrustRootNeverEnablesManagedExecution() {
        val root = RuntimePackageTrustRoot.fromSpkiPem("not-a-public-key")

        assertEquals(RuntimePackageTrustRootStatus.INVALID, root.status)
        val decision = ScriptRuntimeStartupPolicy.evaluate(
            ProjectScriptRuntime.MANAGED_ADAPTER,
            root,
            packageAvailable = true,
            compilerAvailable = true,
        )
        assertFalse(decision.managedExecutionEnabled)
        assertEquals("SCRIPT_RUNTIME_TRUST_ROOT_UNAVAILABLE", decision.diagnosticCode)
    }

    @Test
    fun nativeOnlyBypassesTrustRootButStillDoesNotExecuteManagedCode() {
        val decision = ScriptRuntimeStartupPolicy.evaluate(
            ProjectScriptRuntime.NONE,
            RuntimePackageTrustRoot.unconfigured(),
            packageAvailable = false,
            compilerAvailable = false,
        )

        assertEquals(ScriptRuntimeStartupStatus.NATIVE_ONLY, decision.status)
        assertFalse(decision.managedExecutionEnabled)
    }
}
