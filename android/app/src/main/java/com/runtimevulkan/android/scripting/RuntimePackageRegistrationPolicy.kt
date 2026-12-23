package com.runtimevulkan.android.scripting

enum class RuntimePackageRegistrationStatus {
    TRUST_ROOT_UNAVAILABLE,
    PACKAGE_UNAVAILABLE,
    BRIDGE_REQUIRED_MISSING,
    METADATA_REGISTERED,
}

data class RuntimePackageRegistrationDecision(
    val status: RuntimePackageRegistrationStatus,
    val runtimeId: String? = null,
    val runtimeVersion: String? = null,
    val installDirectory: String? = null,
    val diagnosticCode: String,
    val message: String,
    val managedExecutionEnabled: Boolean = false,
)

/**
 * Accepts only verified metadata. It never loads a native library, starts a
 * compiler, executes managed code, or turns on managed execution.
 */
object RuntimePackageRegistrationPolicy {
    fun evaluate(
        snapshot: ScriptRuntimeStartupSnapshot,
    ): RuntimePackageRegistrationDecision {
        if (!snapshot.trustRoot.usable) {
            return RuntimePackageRegistrationDecision(
                status = RuntimePackageRegistrationStatus.TRUST_ROOT_UNAVAILABLE,
                diagnosticCode = "RUNTIME_PACKAGE_TRUST_ROOT_UNAVAILABLE",
                message = "Runtime metadata cannot be registered for production until the APK trust root is configured.",
            )
        }
        if (!snapshot.activePackage.active || snapshot.activePackage.manifest == null) {
            return RuntimePackageRegistrationDecision(
                status = RuntimePackageRegistrationStatus.PACKAGE_UNAVAILABLE,
                diagnosticCode = "RUNTIME_PACKAGE_ACTIVE_UNAVAILABLE",
                message = "No verified active runtime package metadata is available.",
            )
        }
        if (snapshot.bridgePolicy.status == RuntimeBridgePolicyStatus.REQUIRED_MISSING) {
            return RuntimePackageRegistrationDecision(
                status = RuntimePackageRegistrationStatus.BRIDGE_REQUIRED_MISSING,
                runtimeId = snapshot.activePackage.manifest.runtimeId,
                runtimeVersion = snapshot.activePackage.manifest.runtimeVersion,
                installDirectory = snapshot.activePackage.directory?.path,
                diagnosticCode = "RUNTIME_PACKAGE_BRIDGE_REQUIRED_MISSING",
                message = "The selected production bridge policy requires files that are not present.",
            )
        }
        return RuntimePackageRegistrationDecision(
            status = RuntimePackageRegistrationStatus.METADATA_REGISTERED,
            runtimeId = snapshot.activePackage.manifest.runtimeId,
            runtimeVersion = snapshot.activePackage.manifest.runtimeVersion,
            installDirectory = snapshot.activePackage.directory?.path,
            diagnosticCode = if (snapshot.bridgePolicy.status == RuntimeBridgePolicyStatus.OPTIONAL_UNPROVEN) {
                "RUNTIME_PACKAGE_METADATA_REGISTERED_BRIDGE_UNPROVEN"
            } else {
                "RUNTIME_PACKAGE_METADATA_REGISTERED"
            },
            message = "Runtime metadata is registered; managed execution remains disabled.",
        )
    }
}
