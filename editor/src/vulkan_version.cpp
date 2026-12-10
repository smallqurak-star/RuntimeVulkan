#include "runtime_editor/vulkan_version.hpp"

namespace runtime_editor {

VulkanVersion negotiateLoaderVersion(VulkanVersion reportedVersion,
                                     bool enumerationAvailable) noexcept {
    if (!enumerationAvailable) {
        return kMinimumVulkanVersion;
    }
    if (versionVariant(reportedVersion) != 0) {
        return kUnsupportedVulkanVersion;
    }
    const VulkanVersion coreVersion = makeVersion(
        versionMajor(reportedVersion), versionMinor(reportedVersion), versionPatch(reportedVersion));
    return coreVersion < kMinimumVulkanVersion
        ? kMinimumVulkanVersion
        : (coreVersion > kMaximumVulkanVersion ? kMaximumVulkanVersion : coreVersion);
}

bool isDeviceCompatible(VulkanVersion deviceVersion) noexcept {
    return versionVariant(deviceVersion) == 0 &&
           deviceVersion >= kMinimumVulkanVersion;
}

} // namespace runtime_editor
