package com.runtimevulkan.android.scripting

enum class ManagedExecutionGateStatus {
    TRUST_ROOT_UNAVAILABLE,
    PACKAGE_UNAVAILABLE,
    BRIDGE_UNAVAILABLE,
    COMPILER_UNAVAILABLE,
    DISABLED_BY_POLICY,
    ENABLED,
}

data class ManagedExecutionGateDecision(
    val status: ManagedExecutionGateStatus,
    val enabled: Boolean,
    val diagnosticCode: String,
    val message: String,
)

/** Final execution barrier. Current product policy never requests enablement. */
object ManagedExecutionGate {
    fun evaluate(
        registration: RuntimePackageRegistrationDecision,
        trustRootUsable: Boolean,
        packageActive: Boolean,
        bridgeAllowed: Boolean,
        compilerAvailable: Boolean,
        enableRequested: Boolean,
    ): ManagedExecutionGateDecision {
        if (!trustRootUsable || registration.status == RuntimePackageRegistrationStatus.TRUST_ROOT_UNAVAILABLE) {
            return denied(ManagedExecutionGateStatus.TRUST_ROOT_UNAVAILABLE, "SCRIPT_EXECUTION_TRUST_ROOT_UNAVAILABLE", "Managed execution requires a usable APK trust root.")
        }
        if (!packageActive || registration.status == RuntimePackageRegistrationStatus.PACKAGE_UNAVAILABLE) {
            return denied(ManagedExecutionGateStatus.PACKAGE_UNAVAILABLE, "SCRIPT_EXECUTION_PACKAGE_UNAVAILABLE", "Managed execution requires a verified active runtime package.")
        }
        if (!bridgeAllowed || registration.status == RuntimePackageRegistrationStatus.BRIDGE_REQUIRED_MISSING) {
            return denied(ManagedExecutionGateStatus.BRIDGE_UNAVAILABLE, "SCRIPT_EXECUTION_BRIDGE_UNAVAILABLE", "Managed execution requires an approved Android bridge policy.")
        }
        if (!compilerAvailable) {
            return denied(ManagedExecutionGateStatus.COMPILER_UNAVAILABLE, "SCRIPT_EXECUTION_COMPILER_UNAVAILABLE", "Managed execution requires a matching compiler adapter.")
        }
        if (!enableRequested) {
            return denied(ManagedExecutionGateStatus.DISABLED_BY_POLICY, "SCRIPT_EXECUTION_DISABLED_BY_POLICY", "Managed execution remains disabled by product policy.")
        }
        return ManagedExecutionGateDecision(ManagedExecutionGateStatus.ENABLED, true, "SCRIPT_EXECUTION_ENABLED", "Managed execution is enabled by explicit policy.")
    }

    private fun denied(status: ManagedExecutionGateStatus, code: String, message: String) =
        ManagedExecutionGateDecision(status, false, code, message)
}
