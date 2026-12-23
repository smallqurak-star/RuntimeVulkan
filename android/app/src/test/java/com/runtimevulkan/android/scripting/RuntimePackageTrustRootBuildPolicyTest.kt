package com.runtimevulkan.android.scripting

import java.security.KeyPairGenerator
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimePackageTrustRootBuildPolicyTest {
    @Test
    fun debugBuildNeverEnablesProductionTrustRoot() {
        val decision = RuntimePackageTrustRootBuildPolicy.evaluate(
            flavor = RuntimePackageBuildFlavor.DEBUG,
            assetText = "not-used",
            expectedReleaseKeyId = "release-2026",
            expectedReleaseFingerprint = "0".repeat(64),
        )

        assertEquals(RuntimePackageTrustRootBuildStatus.DEBUG_UNCONFIGURED, decision.status)
        assertFalse(decision.usable)
    }

    @Test
    fun releaseRequiresAsset() {
        val decision = RuntimePackageTrustRootBuildPolicy.evaluate(
            RuntimePackageBuildFlavor.RELEASE,
            null,
            "release-2026",
            "0".repeat(64),
        )

        assertEquals(RuntimePackageTrustRootBuildStatus.RELEASE_ASSET_MISSING, decision.status)
        assertFalse(decision.usable)
    }

    @Test
    fun releaseRequiresReviewedKeyIdAndFingerprint() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val asset = RuntimePackageTrustRootAssetParser.encode("release-2026", base64)
        val fingerprint = RuntimePackageTrustRootAssetParser.parse(asset).spkiSha256!!

        val wrongKeyId = RuntimePackageTrustRootBuildPolicy.evaluate(
            RuntimePackageBuildFlavor.RELEASE, asset, "release-other", fingerprint,
        )
        val wrongFingerprint = RuntimePackageTrustRootBuildPolicy.evaluate(
            RuntimePackageBuildFlavor.RELEASE, asset, "release-2026", "0".repeat(64),
        )
        val valid = RuntimePackageTrustRootBuildPolicy.evaluate(
            RuntimePackageBuildFlavor.RELEASE, asset, "release-2026", fingerprint,
        )

        assertEquals(RuntimePackageTrustRootBuildStatus.RELEASE_KEY_ID_MISMATCH, wrongKeyId.status)
        assertEquals(RuntimePackageTrustRootBuildStatus.RELEASE_FINGERPRINT_MISMATCH, wrongFingerprint.status)
        assertEquals(RuntimePackageTrustRootBuildStatus.RELEASE_CONFIGURED, valid.status)
        assertTrue(valid.usable)
    }

    @Test
    fun malformedReleaseAssetIsRejected() {
        val decision = RuntimePackageTrustRootBuildPolicy.evaluate(
            RuntimePackageBuildFlavor.RELEASE,
            "RVTR-ASSET-1\nkeyId=release-2026\nspkiSha256=${"0".repeat(64)}\nspkiBase64=bad\n",
            "release-2026",
            "0".repeat(64),
        )

        assertEquals(RuntimePackageTrustRootBuildStatus.RELEASE_ASSET_INVALID, decision.status)
        assertFalse(decision.usable)
    }
}
