#include "runtime_editor/vulkan_version.hpp"
#include <cstdlib>
#include <iostream>
#include <stdexcept>
#define CHECK(expression) do { if (!(expression)) throw std::runtime_error("CHECK failed: " #expression); } while (false)
int main() {
 try {
  using namespace runtime_editor;
  for (unsigned minor = 0; minor <= 4; ++minor) {
   const auto version = makeVersion(1, minor);
   CHECK(versionMajor(version) == 1); CHECK(versionMinor(version) == minor); CHECK(versionPatch(version) == 0);
   CHECK(negotiateLoaderVersion(version, true) == version);
  }
  CHECK(negotiateLoaderVersion(makeVersion(1, 9), true) == makeVersion(1, 4));
  CHECK(negotiateLoaderVersion(makeVersion(2, 0), true) == makeVersion(1, 4));
  CHECK(negotiateLoaderVersion(makeVersion(1, 4), false) == makeVersion(1, 0));
  CHECK(negotiateLoaderVersion(makeVersion(1, 0), false) == makeVersion(1, 0));
  CHECK(isDeviceCompatible(makeVersion(1, 0))); CHECK(isDeviceCompatible(makeVersion(1, 4)));
  CHECK(!isDeviceCompatible(makeVersion(0, 9))); CHECK(!isDeviceCompatible(makeVersion(0, 0)));
  CHECK(!isDeviceCompatible(makeVersion(0, 0, 0, 1)));
  CHECK(negotiateLoaderVersion(makeVersion(1, 0, 0, 1), true) == kUnsupportedVulkanVersion);
  std::cout << "vulkan api version: focused checks passed\n"; return EXIT_SUCCESS;
 } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return EXIT_FAILURE; }
}
