package com.runtimevulkan.android.scripting

enum class RuntimeBridgePolicyStatus {
    NOT_APPLICABLE,
    OPTIONAL_NOT_PRESENT,
    OPTIONAL_UNPROVEN,
    REQUIRED_MISSING,
}

data class RuntimeBridgePolicyDecision(
    val status: RuntimeBridgePolicyStatus,
    val diagnosticCode: String,
    val message: String,
    val bridgePaths: List<String> = emptyList(),
)

/**
 * Android bridge files remain an explicit policy decision. The proven
 * CoreCLR Activity path did not require the workload bridge, so the default
 * policy is optional/unproven and never enables managed execution by itself.
 */
object RuntimeBridgePolicy {
    fun evaluate(
        layout: RuntimeHostLayout?,
        required: Boolean = false,
    ): RuntimeBridgePolicyDecision {
        if (layout == null) {
            return RuntimeBridgePolicyDecision(
                status = RuntimeBridgePolicyStatus.NOT_APPLICABLE,
                diagnosticCode = "RUNTIME_BRIDGE_NOT_APPLICABLE",
                message = "No v2 host layout is installed.",
            )
        }
        val paths = layout.files
            .filter { it.role == RuntimeHostFileRole.ANDROID_BRIDGE }
            .map { it.relativePath }
            .sorted()
        if (paths.isEmpty()) {
            return if (required) {
                RuntimeBridgePolicyDecision(
                    status = RuntimeBridgePolicyStatus.REQUIRED_MISSING,
                    diagnosticCode = "RUNTIME_BRIDGE_REQUIRED_MISSING",
                    message = "The selected host policy requires Android bridge files, but none are listed.",
                )
            } else {
                RuntimeBridgePolicyDecision(
                    status = RuntimeBridgePolicyStatus.OPTIONAL_NOT_PRESENT,
                    diagnosticCode = "RUNTIME_BRIDGE_OPTIONAL_NOT_PRESENT",
                    message = "No Android bridge files are listed; the proven host path does not require them.",
                )
            }
        }
        return RuntimeBridgePolicyDecision(
            status = RuntimeBridgePolicyStatus.OPTIONAL_UNPROVEN,
            diagnosticCode = "RUNTIME_BRIDGE_OPTIONAL_UNPROVEN",
            message = "Android bridge files are listed but are not approved as a production dependency yet.",
            bridgePaths = paths,
        )
    }
}
