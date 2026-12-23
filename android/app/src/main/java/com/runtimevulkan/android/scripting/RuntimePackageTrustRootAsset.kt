package com.runtimevulkan.android.scripting

private const val TRUST_ROOT_ASSET_HEADER = "RVTR-ASSET-1"
private val TRUST_ROOT_KEY_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
private val TRUST_ROOT_SHA256 = Regex("[0-9a-f]{64}")

/** Canonical, reviewed APK resource format for a future production key. */
object RuntimePackageTrustRootAssetParser {
    fun parse(text: String): RuntimePackageTrustRootResolution {
        return try {
            if (text.isEmpty() || text.contains('\r') || !text.endsWith('\n') ||
                text.any { it.code !in 0x20..0x7e && it != '\n' }
            ) {
                return invalid("Trust-root asset is not canonical ASCII/LF text.")
            }
            val lines = text.dropLast(1).split('\n')
            if (lines.size != 4 || lines[0] != TRUST_ROOT_ASSET_HEADER) {
                return invalid("Trust-root asset header or field count is invalid.")
            }
            val keyId = field(lines[1], "keyId")
            val declaredHash = field(lines[2], "spkiSha256")
            val spkiBase64 = field(lines[3], "spkiBase64")
            if (!TRUST_ROOT_KEY_ID.matches(keyId)) return invalid("Trust-root keyId is invalid.")
            if (!TRUST_ROOT_SHA256.matches(declaredHash)) return invalid("Trust-root SPKI SHA-256 is invalid.")
            val resolution = RuntimePackageTrustRoot.fromSpkiBase64(spkiBase64)
            if (!resolution.usable) return resolution
            if (resolution.spkiSha256 != declaredHash) {
                return invalid("Trust-root SPKI fingerprint does not match the declared value.")
            }
            resolution.copy(message = "Trust-root asset $keyId is valid.")
        } catch (error: Exception) {
            invalid("Trust-root asset is invalid: ${error.message ?: "malformed fields"}.")
        }
    }

    fun encode(keyId: String, publicKeySpkiBase64: String): String {
        require(TRUST_ROOT_KEY_ID.matches(keyId)) { "Trust-root keyId is invalid." }
        val root = RuntimePackageTrustRoot.fromSpkiBase64(publicKeySpkiBase64)
        require(root.usable && root.spkiSha256 != null) { "Trust-root public key is invalid." }
        return buildString {
            append(TRUST_ROOT_ASSET_HEADER).append('\n')
            append("keyId=").append(keyId).append('\n')
            append("spkiSha256=").append(root.spkiSha256).append('\n')
            append("spkiBase64=").append(publicKeySpkiBase64).append('\n')
        }
    }

    private fun field(line: String, key: String): String {
        val prefix = "$key="
        require(line.startsWith(prefix) && line.length > prefix.length) { "Trust-root field is missing or out of order: $key." }
        return line.substring(prefix.length)
    }

    private fun invalid(message: String) = RuntimePackageTrustRootResolution(
        status = RuntimePackageTrustRootStatus.INVALID,
        message = message,
    )
}
