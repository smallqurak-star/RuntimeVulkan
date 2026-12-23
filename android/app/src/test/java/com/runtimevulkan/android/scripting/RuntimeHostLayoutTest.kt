package com.runtimevulkan.android.scripting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeHostLayoutTest {
    @Test
    fun provenAndroidLayoutIsAccepted() {
        val result = RuntimeHostLayoutValidator.validate(validLayout())

        assertEquals(RuntimeHostLayoutValidationCode.VALID, result.code)
        assertTrue(result.isValid)
    }

    @Test
    fun coreLibMustBeAdjacentToCoreClr() {
        val result = RuntimeHostLayoutValidator.validate(
            validLayout().copy(
                files = validLayout().files.map {
                    if (it.role == RuntimeHostFileRole.CORELIB) {
                        it.copy(relativePath = "runtime-host/arm64-v8a/framework/System.Private.CoreLib.dll")
                    } else {
                        it
                    }
                },
            ),
        )

        assertEquals(RuntimeHostLayoutValidationCode.CORELIB_NOT_ADJACENT, result.code)
    }

    @Test
    fun wrongAbiRootAndTraversalAreRejected() {
        val wrongAbi = RuntimeHostLayoutValidator.validate(
            validLayout().copy(
                files = validLayout().files.map {
                    if (it.role == RuntimeHostFileRole.CORECLR) it.copy(relativePath = "runtime-host/x86_64/native/libcoreclr.so") else it
                },
            ),
        )
        assertEquals(RuntimeHostLayoutValidationCode.WRONG_ABI_ROOT, wrongAbi.code)

        val traversal = RuntimeHostLayoutValidator.validate(
            validLayout().copy(
                files = validLayout().files.map {
                    if (it.role == RuntimeHostFileRole.CORECLR) it.copy(relativePath = "runtime-host/arm64-v8a/native/../libcoreclr.so") else it
                },
            ),
        )
        assertEquals(RuntimeHostLayoutValidationCode.INVALID_PATH, traversal.code)
    }

    @Test
    fun missingNativeDependencyAndFrameworkDepsAreRejected() {
        val withoutNative = validLayout().copy(files = validLayout().files.filterNot {
            it.relativePath.endsWith("libSystem.Native.so")
        })
        assertEquals(
            RuntimeHostLayoutValidationCode.MISSING_NATIVE_DEPENDENCY,
            RuntimeHostLayoutValidator.validate(withoutNative).code,
        )

        val withoutDeps = validLayout().copy(files = validLayout().files.filterNot {
            it.relativePath.endsWith("Microsoft.NETCore.App.deps.json")
        })
        assertEquals(
            RuntimeHostLayoutValidationCode.MISSING_FRAMEWORK_DEPS,
            RuntimeHostLayoutValidator.validate(withoutDeps).code,
        )
    }

    @Test
    fun duplicateCoreClrAndInvalidHashAreRejected() {
        val duplicate = validLayout().copy(files = validLayout().files + validLayout().files.first { it.role == RuntimeHostFileRole.CORECLR })
        assertEquals(RuntimeHostLayoutValidationCode.DUPLICATE_PATH, RuntimeHostLayoutValidator.validate(duplicate).code)

        val invalidHash = validLayout().copy(files = validLayout().files.map {
            if (it.role == RuntimeHostFileRole.CORELIB) it.copy(sha256 = "bad") else it
        })
        assertEquals(RuntimeHostLayoutValidationCode.INVALID_SHA256, RuntimeHostLayoutValidator.validate(invalidHash).code)
    }

    private fun validLayout(): RuntimeHostLayout {
        val root = "runtime-host/arm64-v8a"
        val hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val files = listOf(
            RuntimeHostFile(RuntimeHostFileRole.CORECLR, "$root/native/libcoreclr.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.CORELIB, "$root/native/System.Private.CoreLib.dll", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libclrjit.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Globalization.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.IO.Compression.Native.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.NATIVE_DEPENDENCY, "$root/native/libSystem.Security.Cryptography.Native.Android.so", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.FRAMEWORK, "$root/framework/Microsoft.NETCore.App.deps.json", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.FRAMEWORK, "$root/framework/System.Runtime.dll", 1, hash),
            RuntimeHostFile(RuntimeHostFileRole.ANDROID_BRIDGE, "$root/bridge/libnet-android.release.so", 1, hash),
        )
        return RuntimeHostLayout(abi = "arm64-v8a", files = files)
    }
}
