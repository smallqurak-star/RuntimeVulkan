package com.runtimevulkan.android.scripting

import android.content.Context

/** Loads a reviewed release-only RVTR-ASSET-1 resource when one exists. */
object RuntimePackageTrustRootResourceProvider {
    const val RELEASE_ASSET_NAME = "runtime-package-trust-root.txt"

    fun resolve(
        context: Context,
        isDebug: Boolean,
        expectedReleaseKeyId: String?,
        expectedReleaseFingerprint: String?,
    ): RuntimePackageTrustRootBuildDecision {
        if (isDebug) {
            return RuntimePackageTrustRootBuildPolicy.evaluate(
                flavor = RuntimePackageBuildFlavor.DEBUG,
                assetText = null,
                expectedReleaseKeyId = expectedReleaseKeyId,
                expectedReleaseFingerprint = expectedReleaseFingerprint,
            )
        }
        val assetText = runCatching {
            context.assets.open(RELEASE_ASSET_NAME).bufferedReader(Charsets.US_ASCII).use { it.readText() }
        }.getOrNull()
        return RuntimePackageTrustRootBuildPolicy.evaluate(
            flavor = RuntimePackageBuildFlavor.RELEASE,
            assetText = assetText,
            expectedReleaseKeyId = expectedReleaseKeyId,
            expectedReleaseFingerprint = expectedReleaseFingerprint,
        )
    }
}
