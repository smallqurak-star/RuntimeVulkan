package com.runtimevulkan.android.scripting

import java.security.KeyPairGenerator
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimePackageTrustRootAssetTest {
    @Test
    fun canonicalAssetRoundTripsAndFingerprintsTheKey() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val asset = RuntimePackageTrustRootAssetParser.encode("release-2026", base64)

        val parsed = RuntimePackageTrustRootAssetParser.parse(asset)

        assertEquals(RuntimePackageTrustRootStatus.CONFIGURED, parsed.status)
        assertTrue(parsed.usable)
        assertEquals(64, parsed.spkiSha256!!.length)
    }

    @Test
    fun wrongFingerprintIsRejected() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val asset = RuntimePackageTrustRootAssetParser.encode("release-2026", base64)
            .replace(Regex("spkiSha256=[0-9a-f]+"), "spkiSha256=${"0".repeat(64)}")

        val parsed = RuntimePackageTrustRootAssetParser.parse(asset)

        assertEquals(RuntimePackageTrustRootStatus.INVALID, parsed.status)
        assertFalse(parsed.usable)
    }

    @Test
    fun fieldReorderingAndCrlfAreRejected() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val asset = RuntimePackageTrustRootAssetParser.encode("release-2026", base64)
        val reordered = asset.lines().let { listOf(it[0], it[2], it[1], it[3], "") }.joinToString("\n")

        assertEquals(RuntimePackageTrustRootStatus.INVALID, RuntimePackageTrustRootAssetParser.parse(reordered).status)
        assertEquals(RuntimePackageTrustRootStatus.INVALID, RuntimePackageTrustRootAssetParser.parse(asset.replace("\n", "\r\n")).status)
    }

    @Test
    fun malformedKeyIdIsRejected() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val base64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val asset = RuntimePackageTrustRootAssetParser.encode("release-2026", base64)
            .replace("keyId=release-2026", "keyId=../debug")

        assertEquals(RuntimePackageTrustRootStatus.INVALID, RuntimePackageTrustRootAssetParser.parse(asset).status)
    }
}
