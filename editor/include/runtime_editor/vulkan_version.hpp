#pragma once

#include <cstdint>

namespace runtime_editor {

// Uses VK_MAKE_API_VERSION's variant/major/minor/patch layout. For variant 0,
// Vulkan core 1.x versions with zero patch also match legacy VK_MAKE_VERSION.
using VulkanVersion = std::uint32_t;

constexpr VulkanVersion makeVersion(std::uint32_t major, std::uint32_t minor,
                                    std::uint32_t patch = 0,
                                    std::uint32_t variant = 0) noexcept {
    return (variant << 29U) | (major << 22U) | (minor << 12U) | patch;
}

constexpr std::uint32_t versionVariant(VulkanVersion version) noexcept { return version >> 29U; }
constexpr std::uint32_t versionMajor(VulkanVersion version) noexcept { return (version >> 22U) & 0x7FU; }
constexpr std::uint32_t versionMinor(VulkanVersion version) noexcept { return (version >> 12U) & 0x3FFU; }
constexpr std::uint32_t versionPatch(VulkanVersion version) noexcept { return version & 0xFFFU; }

constexpr VulkanVersion kMinimumVulkanVersion = makeVersion(1, 0);
constexpr VulkanVersion kMaximumVulkanVersion = makeVersion(1, 4);
// Zero is not a supported Vulkan API version and signals unsupported variant.
constexpr VulkanVersion kUnsupportedVulkanVersion = makeVersion(0, 0);

// The caller supplies whether vkEnumerateInstanceVersion was available and,
// when available, the loader's reported version. Missing enumeration means 1.0.
// A nonzero variant returns kUnsupportedVulkanVersion (never compare variants
// as if they were newer core API versions).
VulkanVersion negotiateLoaderVersion(VulkanVersion reportedVersion,
                                     bool enumerationAvailable) noexcept;

// Device API versions must use core variant 0 and meet the Vulkan 1.0 baseline.
bool isDeviceCompatible(VulkanVersion deviceVersion) noexcept;

} // namespace runtime_editor
