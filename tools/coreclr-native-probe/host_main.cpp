#include "host_runtime.hpp"

#include <cstdio>
#include <filesystem>
#include <string>

int main(int argc, char** argv) {
    if (argc != 4) {
        std::fprintf(stderr,
                     "usage: coreclr_managed_host_probe <android-runtime-root> <managed-app-dir> <assembly.dll>\n");
        return 2;
    }

    const std::filesystem::path runtime_root(argv[1]);
    const std::filesystem::path app_directory(argv[2]);
    const std::filesystem::path native_directory = runtime_root / "native";
    const HostProbeResult result = run_coreclr_host_probe(
        "/proc/self/exe", runtime_root.string(), app_directory.string(), argv[3],
        native_directory.string());
    std::puts(result.output.c_str());
    return result.exit_code;
}
