package com.runtimevulkan.android.scripting

private const val HOST_LAYOUT_ID = "android-coreclr-v1"
private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")
private val ABI_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")

enum class RuntimeHostFileRole {
    CORECLR,
    CORELIB,
    NATIVE_DEPENDENCY,
    FRAMEWORK,
    ANDROID_BRIDGE,
}

data class RuntimeHostFile(
    val role: RuntimeHostFileRole,
    val relativePath: String,
    val size: Long,
    val sha256: String,
)

data class RuntimeHostLayout(
    val layoutId: String = HOST_LAYOUT_ID,
    val abi: String,
    val files: List<RuntimeHostFile>,
)

enum class RuntimeHostLayoutValidationCode {
    VALID,
    INVALID_LAYOUT_ID,
    INVALID_ABI,
    EMPTY_FILES,
    INVALID_PATH,
    WRONG_ABI_ROOT,
    INVALID_SIZE,
    INVALID_SHA256,
    DUPLICATE_PATH,
    DUPLICATE_REQUIRED_ROLE,
    MISSING_CORECLR,
    MISSING_CORELIB,
    CORELIB_NOT_ADJACENT,
    MISSING_NATIVE_DEPENDENCY,
    MISSING_FRAMEWORK_DEPS,
}

data class RuntimeHostLayoutValidation(
    val code: RuntimeHostLayoutValidationCode,
    val message: String,
) {
    val isValid: Boolean
        get() = code == RuntimeHostLayoutValidationCode.VALID
}

/**
 * Validates the signed file-layout contract needed by the proven Android
 * CoreCLR host path. It does not read, extract, load, or execute any file.
 */
object RuntimeHostLayoutValidator {
    private val requiredNativeDependencies = setOf(
        "libclrjit.so",
        "libSystem.Native.so",
        "libSystem.Globalization.Native.so",
        "libSystem.IO.Compression.Native.so",
        "libSystem.Security.Cryptography.Native.Android.so",
    )

    fun validate(layout: RuntimeHostLayout): RuntimeHostLayoutValidation {
        if (layout.layoutId != HOST_LAYOUT_ID) {
            return invalid(RuntimeHostLayoutValidationCode.INVALID_LAYOUT_ID, "Unsupported runtime host layout.")
        }
        if (!ABI_PATTERN.matches(layout.abi)) {
            return invalid(RuntimeHostLayoutValidationCode.INVALID_ABI, "Runtime host ABI is invalid.")
        }
        if (layout.files.isEmpty()) {
            return invalid(RuntimeHostLayoutValidationCode.EMPTY_FILES, "Runtime host layout has no files.")
        }

        val expectedRoot = "runtime-host/${layout.abi}/"
        val seenPaths = mutableSetOf<String>()
        val requiredRoleCounts = mutableMapOf<RuntimeHostFileRole, Int>()
        layout.files.forEach { file ->
            if (!isSafeRelativePath(file.relativePath)) {
                return invalid(RuntimeHostLayoutValidationCode.INVALID_PATH, "Runtime host path is unsafe: ${file.relativePath}")
            }
            if (!file.relativePath.startsWith(expectedRoot)) {
                return invalid(RuntimeHostLayoutValidationCode.WRONG_ABI_ROOT, "Runtime host path is outside the target ABI root: ${file.relativePath}")
            }
            if (file.size <= 0L) {
                return invalid(RuntimeHostLayoutValidationCode.INVALID_SIZE, "Runtime host file size must be positive: ${file.relativePath}")
            }
            if (!SHA256_PATTERN.matches(file.sha256)) {
                return invalid(RuntimeHostLayoutValidationCode.INVALID_SHA256, "Runtime host file SHA-256 is invalid: ${file.relativePath}")
            }
            if (!seenPaths.add(file.relativePath)) {
                return invalid(RuntimeHostLayoutValidationCode.DUPLICATE_PATH, "Runtime host path is listed more than once: ${file.relativePath}")
            }
            if (file.role == RuntimeHostFileRole.CORECLR || file.role == RuntimeHostFileRole.CORELIB) {
                val count = (requiredRoleCounts[file.role] ?: 0) + 1
                requiredRoleCounts[file.role] = count
                if (count > 1) {
                    return invalid(RuntimeHostLayoutValidationCode.DUPLICATE_REQUIRED_ROLE, "Runtime host required role is listed more than once: ${file.role}")
                }
            }
        }

        val coreClr = layout.files.singleOrNull { it.role == RuntimeHostFileRole.CORECLR }
            ?: return invalid(RuntimeHostLayoutValidationCode.MISSING_CORECLR, "libcoreclr.so is required.")
        val coreLib = layout.files.singleOrNull { it.role == RuntimeHostFileRole.CORELIB }
            ?: return invalid(RuntimeHostLayoutValidationCode.MISSING_CORELIB, "System.Private.CoreLib.dll is required.")
        if (coreClr.relativePath.substringBeforeLast('/') != coreLib.relativePath.substringBeforeLast('/')) {
            return invalid(RuntimeHostLayoutValidationCode.CORELIB_NOT_ADJACENT, "CoreLib must be adjacent to libcoreclr.so.")
        }

        val nativeNames = layout.files
            .filter { it.role == RuntimeHostFileRole.NATIVE_DEPENDENCY }
            .map { it.relativePath.substringAfterLast('/') }
            .toSet() + coreClr.relativePath.substringAfterLast('/')
        val missingDependency = requiredNativeDependencies.firstOrNull { it !in nativeNames }
        if (missingDependency != null) {
            return invalid(RuntimeHostLayoutValidationCode.MISSING_NATIVE_DEPENDENCY, "Required native dependency is missing: $missingDependency")
        }
        val hasFrameworkDeps = layout.files.any {
            it.role == RuntimeHostFileRole.FRAMEWORK &&
                it.relativePath.substringAfterLast('/') == "Microsoft.NETCore.App.deps.json"
        }
        if (!hasFrameworkDeps) {
            return invalid(RuntimeHostLayoutValidationCode.MISSING_FRAMEWORK_DEPS, "Microsoft.NETCore.App.deps.json is required.")
        }
        return RuntimeHostLayoutValidation(RuntimeHostLayoutValidationCode.VALID, "Runtime host layout is valid.")
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith('\\') || path.contains('\\') || path.contains(':')) return false
        val segments = path.split('/')
        return segments.none { it.isBlank() || it == "." || it == ".." } &&
            segments.all { it.matches(Regex("[A-Za-z0-9._+-]+")) }
    }

    private fun invalid(code: RuntimeHostLayoutValidationCode, message: String) =
        RuntimeHostLayoutValidation(code, message)
}
