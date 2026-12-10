#include "runtime_editor/vulkan_version.hpp"

namespace runtime_editor {

VulkanVersion negotiateLoaderVersion(VulkanVersion reportedVersion,
                                     bool enumerationAvailable) noexcept {
    if (!enumerationAvailable) {
        return kMinimumVulkanVersion;
    }
    return reportedVersion < kMinimumVulkanVersion
        ? kMinimumVulkanVersion
        : (reportedVersion > kMaximumVulkanVersion ? kMaximumVulkanVersion : reportedVersion);
}

bool isDeviceCompatible(VulkanVersion deviceVersion) noexcept {
    return deviceVersion >= kMinimumVulkanVersion;
}

} // namespace runtime_editor
