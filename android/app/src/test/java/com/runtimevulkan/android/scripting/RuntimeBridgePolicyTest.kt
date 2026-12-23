package com.runtimevulkan.android.scripting

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeBridgePolicyTest {
    @Test
    fun noHostLayoutIsNotApplicable() {
        val result = RuntimeBridgePolicy.evaluate(null)

        assertEquals(RuntimeBridgePolicyStatus.NOT_APPLICABLE, result.status)
        assertEquals("RUNTIME_BRIDGE_NOT_APPLICABLE", result.diagnosticCode)
    }

    @Test
    fun bridgeIsOptionalAndUnprovenByDefault() {
        val result = RuntimeBridgePolicy.evaluate(layout(withBridge = true))

        assertEquals(RuntimeBridgePolicyStatus.OPTIONAL_UNPROVEN, result.status)
        assertEquals("RUNTIME_BRIDGE_OPTIONAL_UNPROVEN", result.diagnosticCode)
        assertEquals(1, result.bridgePaths.size)
    }

    @Test
    fun missingBridgeIsOnlyAnErrorWhenPolicyRequiresIt() {
        val optional = RuntimeBridgePolicy.evaluate(layout(withBridge = false))
        val required = RuntimeBridgePolicy.evaluate(layout(withBridge = false), required = true)

        assertEquals(RuntimeBridgePolicyStatus.OPTIONAL_NOT_PRESENT, optional.status)
        assertEquals(RuntimeBridgePolicyStatus.REQUIRED_MISSING, required.status)
    }

    private fun layout(withBridge: Boolean): RuntimeHostLayout {
        val root = "runtime-host/arm64-v8a"
        val hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val files = mutableListOf(
            RuntimeHostFile(RuntimeHostFileRole.CORECLR, "$root/native/libcoreclr.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.CORELIB, "$root/native/System.Private.CoreLib.dll", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libclrjit.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Globalization.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.IO.Compression.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Security.Cryptography.Native.Android.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.FRAMEWORK, "$root/framework/Microsoft.NETCore.App.deps.json", 1, hash),
        )
        if (withBridge) {
            files += RuntimeHostFile(RuntimeHostFileRole.ANDROID_BRIDGE, "$root/bridge/libnet-android.release.so", 1, hash)
        }
        return RuntimeHostLayout(abi = "arm64-v8a", files = files)
    }
}
