package com.runtimevulkan.android.scripting

enum class RuntimePackageBuildFlavor {
    DEBUG,
    RELEASE,
}

enum class RuntimePackageTrustRootBuildStatus {
    DEBUG_UNCONFIGURED,
    RELEASE_CONFIGURED,
    RELEASE_ASSET_MISSING,
    RELEASE_ASSET_INVALID,
    RELEASE_KEY_ID_MISMATCH,
    RELEASE_FINGERPRINT_MISMATCH,
}

data class RuntimePackageTrustRootBuildDecision(
    val status: RuntimePackageTrustRootBuildStatus,
    val resolution: RuntimePackageTrustRootResolution,
    val diagnosticCode: String,
    val message: String,
) {
    val usable: Boolean
        get() = status == RuntimePackageTrustRootBuildStatus.RELEASE_CONFIGURED && resolution.usable
}

/**
 * Keeps debug builds deliberately untrusted while making release trust-root
 * selection explicit and reviewable. It does not embed or invent a key.
 */
object RuntimePackageTrustRootBuildPolicy {
    fun evaluate(
        flavor: RuntimePackageBuildFlavor,
        assetText: String?,
        expectedReleaseKeyId: String?,
        expectedReleaseFingerprint: String?,
    ): RuntimePackageTrustRootBuildDecision {
        if (flavor == RuntimePackageBuildFlavor.DEBUG) {
            return RuntimePackageTrustRootBuildDecision(
                status = RuntimePackageTrustRootBuildStatus.DEBUG_UNCONFIGURED,
                resolution = RuntimePackageTrustRoot.unconfigured(),
                diagnosticCode = "RUNTIME_TRUST_ROOT_DEBUG_UNCONFIGURED",
                message = "Debug builds do not enable a production runtime trust root.",
            )
        }
        if (assetText.isNullOrBlank()) {
            return failure(
                RuntimePackageTrustRootBuildStatus.RELEASE_ASSET_MISSING,
                "RUNTIME_TRUST_ROOT_RELEASE_ASSET_MISSING",
                "Release builds require a reviewed RVTR-ASSET-1 trust-root resource.",
            )
        }
        val parsed = RuntimePackageTrustRootAssetParser.parse(assetText)
        if (!parsed.usable) {
            return RuntimePackageTrustRootBuildDecision(
                status = RuntimePackageTrustRootBuildStatus.RELEASE_ASSET_INVALID,
                resolution = parsed,
                diagnosticCode = "RUNTIME_TRUST_ROOT_RELEASE_ASSET_INVALID",
                message = parsed.message,
            )
        }
        val keyId = assetText.lineSequence()
            .firstOrNull { it.startsWith("keyId=") }
            ?.removePrefix("keyId=")
        if (expectedReleaseKeyId.isNullOrBlank() || keyId != expectedReleaseKeyId) {
            return RuntimePackageTrustRootBuildDecision(
                status = RuntimePackageTrustRootBuildStatus.RELEASE_KEY_ID_MISMATCH,
                resolution = parsed,
                diagnosticCode = "RUNTIME_TRUST_ROOT_RELEASE_KEY_ID_MISMATCH",
                message = "Release trust-root keyId does not match the reviewed build configuration.",
            )
        }
        if (expectedReleaseFingerprint.isNullOrBlank() || parsed.spkiSha256 != expectedReleaseFingerprint) {
            return RuntimePackageTrustRootBuildDecision(
                status = RuntimePackageTrustRootBuildStatus.RELEASE_FINGERPRINT_MISMATCH,
                resolution = parsed,
                diagnosticCode = "RUNTIME_TRUST_ROOT_RELEASE_FINGERPRINT_MISMATCH",
                message = "Release trust-root SPKI fingerprint does not match the reviewed build configuration.",
            )
        }
        return RuntimePackageTrustRootBuildDecision(
            status = RuntimePackageTrustRootBuildStatus.RELEASE_CONFIGURED,
            resolution = parsed,
            diagnosticCode = "RUNTIME_TRUST_ROOT_RELEASE_CONFIGURED",
            message = "Release runtime trust root matches the reviewed keyId and fingerprint.",
        )
    }

    private fun failure(
        status: RuntimePackageTrustRootBuildStatus,
        code: String,
        message: String,
    ) = RuntimePackageTrustRootBuildDecision(status, RuntimePackageTrustRoot.unconfigured(), code, message)
}
