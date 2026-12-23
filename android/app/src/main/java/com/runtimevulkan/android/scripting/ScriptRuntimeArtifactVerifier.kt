package com.runtimevulkan.android.scripting

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

enum class ScriptRuntimeArtifactVerificationCode {
    CONTENT_VERIFIED,
    INVALID_DESCRIPTOR,
    TARGET_PATH_MISMATCH,
    PATH_ESCAPE,
    MISSING_FILE,
    NOT_REGULAR_FILE,
    SIZE_LIMIT_EXCEEDED,
    HASH_MISMATCH,
    IO_ERROR,
}

data class ScriptRuntimeArtifactVerification(
    val code: ScriptRuntimeArtifactVerificationCode,
    val message: String,
    val canonicalFile: File? = null,
) {
    val contentVerified: Boolean
        get() = code == ScriptRuntimeArtifactVerificationCode.CONTENT_VERIFIED
}

/** Checks the bytes and canonical location of a runtime artifact without loading it. */
object ScriptRuntimeArtifactVerifier {
    const val DEFAULT_MAX_ARTIFACT_BYTES = 512L * 1024 * 1024

    fun verify(
        packageRoot: File,
        descriptor: ScriptRuntimePackageDescriptor,
        target: ScriptRuntimeDeploymentTarget,
        expectedScriptAbiVersion: Int,
        maximumArtifactBytes: Long = DEFAULT_MAX_ARTIFACT_BYTES,
    ): ScriptRuntimeArtifactVerification {
        require(maximumArtifactBytes > 0) { "Runtime artifact size limit must be positive." }

        val descriptorValidation = ScriptRuntimePackageValidator.validate(descriptor, expectedScriptAbiVersion)
        if (!descriptorValidation.isValid) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.INVALID_DESCRIPTOR,
                descriptorValidation.message,
            )
        }

        val expectedPrefix = "${target.packageRoot}/${target.abi}/"
        if (!descriptor.artifactRelativePath.startsWith(expectedPrefix)) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.TARGET_PATH_MISMATCH,
                "Runtime artifact must be under $expectedPrefix.",
            )
        }

        val canonicalRoot: File
        val packageDirectory: File
        val candidate: File
        try {
            canonicalRoot = packageRoot.canonicalFile
            packageDirectory = File(canonicalRoot, "${target.packageRoot}/${target.abi}").canonicalFile
            candidate = File(canonicalRoot, descriptor.artifactRelativePath).canonicalFile
        } catch (error: Exception) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.IO_ERROR,
                error.message ?: "Unable to resolve runtime artifact path.",
            )
        }

        if (!packageDirectory.path.startsWith(canonicalRoot.path + File.separator)) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.PATH_ESCAPE,
                "Runtime artifact target directory resolves outside the private package root.",
            )
        }
        val targetPrefix = packageDirectory.path + File.separator
        if (!candidate.path.startsWith(targetPrefix)) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.PATH_ESCAPE,
                "Runtime artifact resolves outside the target package directory.",
            )
        }
        if (!candidate.exists()) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.MISSING_FILE,
                "Runtime artifact is not installed.",
                candidate,
            )
        }
        if (!candidate.isFile) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.NOT_REGULAR_FILE,
                "Runtime artifact path is not a regular file.",
                candidate,
            )
        }
        if (candidate.length() > maximumArtifactBytes) {
            return failure(
                ScriptRuntimeArtifactVerificationCode.SIZE_LIMIT_EXCEEDED,
                "Runtime artifact exceeds the configured size limit.",
                candidate,
            )
        }

        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            FileInputStream(candidate).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    totalBytes += count
                    if (totalBytes > maximumArtifactBytes) {
                        return failure(
                            ScriptRuntimeArtifactVerificationCode.SIZE_LIMIT_EXCEEDED,
                            "Runtime artifact exceeds the configured size limit.",
                            candidate,
                        )
                    }
                    digest.update(buffer, 0, count)
                }
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (!actualHash.equals(descriptor.artifactSha256, ignoreCase = true)) {
                failure(
                    ScriptRuntimeArtifactVerificationCode.HASH_MISMATCH,
                    "Runtime artifact bytes do not match the registered SHA-256.",
                    candidate,
                )
            } else {
                ScriptRuntimeArtifactVerification(
                    ScriptRuntimeArtifactVerificationCode.CONTENT_VERIFIED,
                    "Runtime artifact path, size, and SHA-256 are valid; package signature is not checked here.",
                    candidate,
                )
            }
        } catch (error: Exception) {
            failure(
                ScriptRuntimeArtifactVerificationCode.IO_ERROR,
                error.message ?: "Unable to read runtime artifact.",
                candidate,
            )
        }
    }

    private fun failure(
        code: ScriptRuntimeArtifactVerificationCode,
        message: String,
        file: File? = null,
    ) = ScriptRuntimeArtifactVerification(code, message, file)
}
