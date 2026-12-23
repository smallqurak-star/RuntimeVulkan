#pragma once

#include <string>

struct HostProbeResult {
    int exit_code;
    std::string output;
};

HostProbeResult run_coreclr_host_probe(const std::string& executable_path,
                                       const std::string& runtime_root,
                                       const std::string& app_directory,
                                       const std::string& app_assembly_path,
                                       const std::string& native_library_directory);
