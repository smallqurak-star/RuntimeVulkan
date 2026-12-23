package com.runtimevulkan.android.scripting

private const val SCRIPT_RUNTIME_PACKAGE_ABI_VERSION = 1
private const val SHA256_LENGTH = 64

data class ScriptRuntimePackageDescriptor(
    val packageAbiVersion: Int = SCRIPT_RUNTIME_PACKAGE_ABI_VERSION,
    val scriptAbiVersion: Int,
    val runtimeId: String,
    val runtimeVersion: String,
    val compilerId: String,
    val compilerVersion: String,
    val artifactSha256: String,
    val licenseId: String,
    val artifactRelativePath: String,
    val available: Boolean,
)

enum class ScriptRuntimePackageValidationCode {
    VALID,
    PACKAGE_ABI_MISMATCH,
    SCRIPT_ABI_MISMATCH,
    MISSING_IDENTITY,
    INVALID_SHA256,
    INVALID_PATH,
}

data class ScriptRuntimePackageValidation(
    val code: ScriptRuntimePackageValidationCode,
    val message: String,
) {
    val isValid: Boolean
        get() = code == ScriptRuntimePackageValidationCode.VALID
}

object ScriptRuntimePackageValidator {
    fun validate(
        descriptor: ScriptRuntimePackageDescriptor,
        expectedScriptAbiVersion: Int,
    ): ScriptRuntimePackageValidation {
        if (descriptor.packageAbiVersion != SCRIPT_RUNTIME_PACKAGE_ABI_VERSION) {
            return ScriptRuntimePackageValidation(
                ScriptRuntimePackageValidationCode.PACKAGE_ABI_MISMATCH,
                "Unsupported script runtime package ABI: ${descriptor.packageAbiVersion}.",
            )
        }
        if (descriptor.scriptAbiVersion != expectedScriptAbiVersion) {
            return ScriptRuntimePackageValidation(
                ScriptRuntimePackageValidationCode.SCRIPT_ABI_MISMATCH,
                "Script ABI ${descriptor.scriptAbiVersion} does not match expected ABI $expectedScriptAbiVersion.",
            )
        }
        if (listOf(
                descriptor.runtimeId,
                descriptor.runtimeVersion,
                descriptor.compilerId,
                descriptor.compilerVersion,
                descriptor.licenseId,
            ).any { it.isBlank() }
        ) {
            return ScriptRuntimePackageValidation(
                ScriptRuntimePackageValidationCode.MISSING_IDENTITY,
                "Runtime, compiler, version, and license identity fields are required.",
            )
        }
        if (!descriptor.artifactSha256.matches(Regex("[0-9a-fA-F]{$SHA256_LENGTH}"))) {
            return ScriptRuntimePackageValidation(
                ScriptRuntimePackageValidationCode.INVALID_SHA256,
                "Runtime package artifact SHA-256 must be exactly 64 hexadecimal characters.",
            )
        }
        if (!isSafeRelativePath(descriptor.artifactRelativePath)) {
            return ScriptRuntimePackageValidation(
                ScriptRuntimePackageValidationCode.INVALID_PATH,
                "Runtime package artifact path must be relative and must not contain traversal segments.",
            )
        }
        return ScriptRuntimePackageValidation(ScriptRuntimePackageValidationCode.VALID, "Runtime package descriptor is valid.")
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith('\\') || path.contains('\\') || path.contains(':')) return false
        val segments = path.split('/')
        return segments.none { it.isBlank() || it == "." || it == ".." }
    }
}

/** Explicit package registry; it never scans files or loads runtime code. */
class ScriptRuntimePackageRegistry(
    private val expectedScriptAbiVersion: Int,
) {
    private val packagesByRuntime = linkedMapOf<String, ScriptRuntimePackageDescriptor>()

    fun register(descriptor: ScriptRuntimePackageDescriptor) {
        val validation = ScriptRuntimePackageValidator.validate(descriptor, expectedScriptAbiVersion)
        require(validation.isValid) { validation.message }
        check(packagesByRuntime[descriptor.runtimeId] == null) {
            "Runtime package is already registered: ${descriptor.runtimeId}"
        }
        packagesByRuntime[descriptor.runtimeId] = descriptor
    }

    fun find(runtimeId: String): ScriptRuntimePackageDescriptor? = packagesByRuntime[runtimeId]

    fun descriptors(): List<ScriptRuntimePackageDescriptor> =
        packagesByRuntime.values.sortedBy { it.runtimeId }
}
