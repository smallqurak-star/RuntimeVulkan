package com.runtimevulkan.android.scripting

import com.runtimevulkan.android.model.ProjectScriptRuntime
import java.io.File

data class ScriptRuntimeStartupSnapshot(
    val trustRoot: RuntimePackageTrustRootResolution,
    val activePackage: RuntimePackageActiveInspection,
    val bridgePolicy: RuntimeBridgePolicyDecision,
    val decision: ScriptRuntimeStartupDecision,
    val registration: RuntimePackageRegistrationDecision,
    val executionGate: ManagedExecutionGateDecision,
)

/**
 * Reads startup metadata only. It never installs, extracts, loads, compiles,
 * or executes managed code.
 */
object ScriptRuntimeStartupCoordinator {
    fun inspect(
        privateRoot: File,
        targetAbi: String,
        projectRuntime: ProjectScriptRuntime = ProjectScriptRuntime.NONE,
        trustRoot: RuntimePackageTrustRootResolution = RuntimePackageTrustRoot.unconfigured(),
    ): ScriptRuntimeStartupSnapshot {
        val activePackage = ScriptRuntimePackageInstaller(
            privateRoot = privateRoot,
            expectedPin = ScriptRuntimePins.dotnet11CoreClrAndroid,
            expectedAbi = targetAbi,
            expectedScriptAbiVersion = 1,
            maximumPackageBytes = 512L * 1024 * 1024,
        ).inspectActive()
        val hostLayout = activePackage.manifest?.hostLayout?.let { layoutId ->
            RuntimeHostLayout(
                layoutId = layoutId,
                abi = targetAbi,
                files = activePackage.manifest.hostFiles.map { hostFile ->
                    RuntimeHostFile(
                        role = hostFile.role,
                        relativePath = hostFile.file.path,
                        size = hostFile.file.size,
                        sha256 = hostFile.file.sha256,
                    )
                },
            )
        }
        val bridgePolicy = RuntimeBridgePolicy.evaluate(hostLayout)
        val decision = ScriptRuntimeStartupPolicy.evaluate(
            projectRuntime = projectRuntime,
            trustRoot = trustRoot,
            packageAvailable = activePackage.active,
            compilerAvailable = false,
        )
        val snapshot = ScriptRuntimeStartupSnapshot(
            trustRoot = trustRoot,
            activePackage = activePackage,
            bridgePolicy = bridgePolicy,
            decision = decision,
            registration = RuntimePackageRegistrationDecision(
                status = RuntimePackageRegistrationStatus.TRUST_ROOT_UNAVAILABLE,
                diagnosticCode = "RUNTIME_PACKAGE_TRUST_ROOT_UNAVAILABLE",
                message = "No production trust root is configured.",
            ),
            executionGate = ManagedExecutionGateDecision(
                status = ManagedExecutionGateStatus.TRUST_ROOT_UNAVAILABLE,
                enabled = false,
                diagnosticCode = "SCRIPT_EXECUTION_TRUST_ROOT_UNAVAILABLE",
                message = "No production trust root is configured.",
            ),
        )
        val registration = RuntimePackageRegistrationPolicy.evaluate(snapshot)
        return snapshot.copy(
            registration = registration,
            executionGate = ManagedExecutionGate.evaluate(
                registration = registration,
                trustRootUsable = trustRoot.usable,
                packageActive = activePackage.active,
                bridgeAllowed = bridgePolicy.status != RuntimeBridgePolicyStatus.REQUIRED_MISSING,
                compilerAvailable = false,
                enableRequested = false,
            ),
        )
    }
}
