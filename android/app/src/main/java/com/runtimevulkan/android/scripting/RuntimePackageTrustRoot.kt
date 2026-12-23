package com.runtimevulkan.android.scripting

import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.security.MessageDigest

enum class RuntimePackageTrustRootStatus {
    UNCONFIGURED,
    CONFIGURED,
    INVALID,
}

data class RuntimePackageTrustRootResolution(
    val status: RuntimePackageTrustRootStatus,
    val publicKey: PublicKey? = null,
    val spkiSha256: String? = null,
    val message: String,
) {
    val usable: Boolean
        get() = status == RuntimePackageTrustRootStatus.CONFIGURED && publicKey != null
}

/**
 * Production trust-root boundary. No release key is embedded yet, so the
 * default resolution is deliberately UNCONFIGURED. A later release build may
 * provide an SPKI PEM through a reviewed APK resource and call fromSpkiPem.
 */
object RuntimePackageTrustRoot {
    fun unconfigured(): RuntimePackageTrustRootResolution =
        RuntimePackageTrustRootResolution(
            status = RuntimePackageTrustRootStatus.UNCONFIGURED,
            message = "No production runtime-package public key is pinned in this APK.",
        )

    fun fromSpkiPem(pem: String): RuntimePackageTrustRootResolution {
        if (pem.isBlank()) return unconfigured()
        return try {
            val encoded = pem
                .lineSequence()
                .filterNot { it.startsWith("-----BEGIN") || it.startsWith("-----END") }
                .joinToString("")
            return fromSpkiBase64(encoded)
        } catch (error: Exception) {
            invalid("Runtime package trust root is invalid: ${error.message ?: "malformed SPKI PEM"}.")
        }
    }

    fun fromSpkiBase64(base64: String): RuntimePackageTrustRootResolution {
        return try {
            val keyBytes = Base64.getDecoder().decode(base64)
            val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
            val rsa = key as? java.security.interfaces.RSAPublicKey
                ?: return invalid("Runtime package trust root must be an RSA public key.")
            if (rsa.modulus.bitLength() < 2048) {
                return invalid("Runtime package trust root must be RSA-2048 or stronger.")
            }
            RuntimePackageTrustRootResolution(
                status = RuntimePackageTrustRootStatus.CONFIGURED,
                publicKey = key,
                spkiSha256 = sha256(key.encoded),
                message = "Runtime package trust root is configured.",
            )
        } catch (error: Exception) {
            invalid("Runtime package trust root is invalid: ${error.message ?: "malformed SPKI base64"}.")
        }
    }

    private fun invalid(message: String) = RuntimePackageTrustRootResolution(
        status = RuntimePackageTrustRootStatus.INVALID,
        message = message,
    )

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
