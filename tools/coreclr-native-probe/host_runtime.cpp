#include "host_runtime.hpp"

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <cstdio>
#include <fstream>
#include <iterator>
#include <sstream>
#include <vector>
#if defined(__ANDROID__)
#include <android/log.h>
#endif

namespace {

using CoreClrInitialize = int32_t (*)(const char*, const char*, int, const char**, const char**, void**, unsigned int*);
using CoreClrExecuteAssembly = int32_t (*)(void*, unsigned int, int, const char**, const char*, unsigned int*);
using CoreClrShutdown = int32_t (*)(void*, unsigned int);
using CoreClrSetErrorWriter = int32_t (*)(void (*)(const char*));

void write_coreclr_error(const char* message) {
    if (message != nullptr) {
        std::fprintf(stderr, "CoreCLR: %s\n", message);
#if defined(__ANDROID__)
        __android_log_print(ANDROID_LOG_ERROR, "RVCoreClrProbe", "CoreCLR: %s", message);
#endif
    }
}

void log_probe_stage(const char* stage) {
    std::fprintf(stderr, "CoreCLR probe: %s\n", stage);
#if defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, "RVCoreClrProbe", "%s", stage);
#endif
}

template <typename Function>
bool resolve(void* library, const char* name, Function& function, std::string& error_text) {
    static_assert(sizeof(Function) == sizeof(void*));
    dlerror();
    void* symbol = dlsym(library, name);
    const char* error = dlerror();
    if (error != nullptr || symbol == nullptr) {
        error_text = std::string("missing ") + name + ": " +
                     (error == nullptr ? "null symbol" : error);
        return false;
    }
    std::memcpy(&function, &symbol, sizeof(function));
    return true;
}

std::string join_paths(const std::vector<std::string>& paths) {
    std::string result;
    for (const std::string& path : paths) {
        if (!result.empty()) {
            result.push_back(':');
        }
        result.append(path);
    }
    return result;
}

std::string make_tpa_list(const std::filesystem::path& framework_directory,
                          const std::filesystem::path& app_directory) {
    std::vector<std::string> paths;
    for (const auto& entry : std::filesystem::directory_iterator(framework_directory)) {
        if (entry.is_regular_file() && entry.path().extension() == ".dll") {
            paths.push_back(entry.path().string());
        }
    }
    for (const auto& entry : std::filesystem::directory_iterator(app_directory)) {
        if (entry.is_regular_file() && entry.path().extension() == ".dll") {
            paths.push_back(entry.path().string());
        }
    }
    std::sort(paths.begin(), paths.end());
    return join_paths(paths);
}

std::string format_status(const char* operation, int32_t status) {
    std::ostringstream output;
    output << operation << " failed with 0x" << std::hex << static_cast<uint32_t>(status);
    return output.str();
}

bool write_roslyn_response_file(const std::filesystem::path& framework_directory,
                                const std::filesystem::path& app_directory,
                                std::filesystem::path& response_path,
                                std::filesystem::path& output_path) {
    const std::filesystem::path source_path = app_directory / "CompileFixture.cs";
    output_path = app_directory / "RuntimeVulkan.RoslynWorkerFixture.dll";
    response_path = app_directory / "CompileFixture.rsp";
    std::ofstream source(source_path, std::ios::binary | std::ios::trunc);
    source << "namespace RuntimeVulkanProbe { public sealed class CompileFixture { public int Answer => 42; } }\n";
    source.close();
    if (!source) return false;

    std::ofstream response(response_path, std::ios::binary | std::ios::trunc);
    response << "/noconfig\n/nostdlib+\n/target:library\n/out:" << output_path.string() << '\n';
    for (const auto& entry : std::filesystem::directory_iterator(framework_directory)) {
        if (entry.is_regular_file() && entry.path().extension() == ".dll") {
            response << "/reference:" << entry.path().string() << '\n';
        }
    }
    response << source_path.string() << '\n';
    response.close();
    return static_cast<bool>(response);
}

}  // namespace

HostProbeResult run_coreclr_host_probe(const std::string& executable_path,
                                       const std::string& runtime_root_value,
                                       const std::string& app_directory_value,
                                       const std::string& app_assembly_value,
                                       const std::string& native_library_directory_value) {
    const std::filesystem::path runtime_root(runtime_root_value);
    const std::filesystem::path app_directory(app_directory_value);
    const std::filesystem::path native_directory(native_library_directory_value);
    std::error_code path_error;
    const std::filesystem::path absolute_executable =
        std::filesystem::canonical(executable_path, path_error);
    if (path_error || !absolute_executable.is_absolute()) {
        return {3, "native executable path is not an absolute existing path: " + executable_path};
    }
    const std::filesystem::path framework_directory = runtime_root / "lib" / "net11.0";
    const std::filesystem::path framework_deps = framework_directory / "Microsoft.NETCore.App.deps.json";
    const std::filesystem::path csc_assembly = app_directory / "csc.dll";
    const bool run_csc = std::filesystem::is_regular_file(csc_assembly) &&
                         std::filesystem::is_regular_file(app_directory / "UseCsc");
    const std::filesystem::path requested_assembly = run_csc ? csc_assembly : std::filesystem::path(app_assembly_value);
    const std::filesystem::path app_assembly = std::filesystem::canonical(requested_assembly, path_error);
    if (path_error || !app_assembly.is_absolute()) {
        return {3, "managed assembly path is not an absolute existing path: " + requested_assembly.string()};
    }
    const std::filesystem::path app_deps = app_directory /
        (run_csc ? "csc.deps.json" : "CoreClrManagedProbe.deps.json");
    const std::filesystem::path coreclr_path = native_directory / "libcoreclr.so";
    const std::filesystem::path core_library_path = native_directory / "System.Private.CoreLib.dll";
    const std::filesystem::path marker_path = app_directory / "CoreClrManagedProbe.ok";

    if (!std::filesystem::is_regular_file(coreclr_path) ||
        !std::filesystem::is_directory(framework_directory) ||
        !std::filesystem::is_regular_file(framework_deps) ||
        !std::filesystem::is_regular_file(app_assembly) ||
        !std::filesystem::is_regular_file(app_deps)) {
        return {3, "runtime or managed probe files are missing"};
    }
    if (!std::filesystem::is_regular_file(core_library_path)) {
        std::error_code copy_error;
        std::filesystem::copy_file(framework_directory / "System.Private.CoreLib.dll",
                                   core_library_path,
                                   std::filesystem::copy_options::overwrite_existing,
                                   copy_error);
        if (copy_error || !std::filesystem::is_regular_file(core_library_path)) {
            return {3, "unable to stage System.Private.CoreLib.dll beside libcoreclr.so: " +
                            copy_error.message()};
        }
    }
    if (std::filesystem::exists(marker_path)) {
        std::filesystem::remove(marker_path);
    }

    log_probe_stage("before dlopen libcoreclr.so");
    dlerror();
    void* runtime = dlopen(coreclr_path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (runtime == nullptr) {
        return {4, std::string("CoreCLR dlopen failed: ") + dlerror()};
    }
    log_probe_stage("dlopen libcoreclr.so succeeded");

    CoreClrInitialize initialize = nullptr;
    CoreClrExecuteAssembly execute_assembly = nullptr;
    CoreClrShutdown shutdown = nullptr;
    CoreClrSetErrorWriter set_error_writer = nullptr;
    std::string resolve_error;
    if (!resolve(runtime, "coreclr_initialize", initialize, resolve_error) ||
        !resolve(runtime, "coreclr_execute_assembly", execute_assembly, resolve_error) ||
        !resolve(runtime, "coreclr_shutdown", shutdown, resolve_error) ||
        !resolve(runtime, "coreclr_set_error_writer", set_error_writer, resolve_error)) {
        dlclose(runtime);
        return {5, resolve_error};
    }
    log_probe_stage("CoreCLR host exports resolved");

    log_probe_stage("before coreclr_set_error_writer");
    const int32_t writer_status = set_error_writer(write_coreclr_error);
    if (writer_status != 0) {
        dlclose(runtime);
        return {5, format_status("coreclr_set_error_writer", writer_status)};
    }
    log_probe_stage("coreclr_set_error_writer succeeded");

    const std::string app_path = app_directory.string();
    const std::string native_path = native_directory.string();
    const std::string framework_path = framework_directory.string();
    const std::string assembly_path = app_assembly.string();
    const std::string tpa = make_tpa_list(framework_directory, app_directory);
    const std::string native_search_paths = join_paths({native_path, framework_path});
    const std::string framework_deps_path = framework_deps.string();
    const std::string deps_paths = app_deps.string() + ":" + framework_deps_path;
    const char* property_keys[] = {
        "TRUSTED_PLATFORM_ASSEMBLIES",
        "APP_PATHS",
        "APP_NI_PATHS",
        "NATIVE_DLL_SEARCH_DIRECTORIES",
        "PLATFORM_RESOURCE_ROOTS",
        "AppDomainCompatSwitch",
        "APP_CONTEXT_BASE_DIRECTORY",
        "APP_CONTEXT_DEPS_FILES",
        "FX_DEPS_FILE",
        "System.GC.Server",
        "System.Globalization.Invariant",
    };
    const char* property_values[] = {
        tpa.c_str(),
        app_path.c_str(),
        app_path.c_str(),
        native_search_paths.c_str(),
        framework_path.c_str(),
        "UseLatestBehaviorWhenTFMNotSpecified",
        app_path.c_str(),
        deps_paths.c_str(),
        framework_deps_path.c_str(),
        "false",
        "true",
    };

    std::fprintf(stderr, "CoreCLR host executable: %s\n", absolute_executable.c_str());
    std::fprintf(stderr, "CoreCLR assembly: %s\n", assembly_path.c_str());
    std::fprintf(stderr, "CoreCLR runtime root: %s\n", runtime_root.c_str());
    for (std::size_t index = 0; index < std::size(property_keys); ++index) {
        if (std::strcmp(property_keys[index], "TRUSTED_PLATFORM_ASSEMBLIES") == 0) {
            const std::size_t assembly_count =
                static_cast<std::size_t>(std::count(tpa.begin(), tpa.end(), ':')) + 1;
            const bool contains_core_library = tpa.find("System.Private.CoreLib.dll") != std::string::npos;
            std::fprintf(stderr, "CoreCLR property %s: entries=%zu corelib=%s\n",
                         property_keys[index], assembly_count,
                         contains_core_library ? "listed" : "missing");
        } else {
            std::fprintf(stderr, "CoreCLR property %s=%s\n", property_keys[index], property_values[index]);
        }
    }
    std::fprintf(stderr, "System.Private.CoreLib exists in framework dir: %s\n",
                 std::filesystem::is_regular_file(framework_directory / "System.Private.CoreLib.dll")
                     ? "yes" : "no");

    void* host = nullptr;
    unsigned int domain = 0;
    log_probe_stage("before coreclr_initialize");
    const int32_t init_status = initialize(absolute_executable.c_str(), "RuntimeVulkanNativeHostProbe",
                                          static_cast<int>(std::size(property_keys)),
                                          property_keys, property_values, &host, &domain);
    if (init_status != 0) {
        log_probe_stage("coreclr_initialize returned failure");
        return {6, format_status("coreclr_initialize", init_status)};
    }
    log_probe_stage("coreclr_initialize succeeded");

    const std::string marker_value = marker_path.string();
    std::filesystem::path response_path;
    std::filesystem::path compiler_output_path;
    std::string response_argument;
    const char* managed_args[] = {marker_value.c_str()};
    if (run_csc) {
        if (!write_roslyn_response_file(framework_directory, app_directory,
                                        response_path, compiler_output_path)) {
            dlclose(runtime);
            return {6, "unable to write bounded Roslyn fixture response file"};
        }
        response_argument = "@" + response_path.string();
        managed_args[0] = response_argument.c_str();
    }
    unsigned int managed_exit_code = 0;
    log_probe_stage("before coreclr_execute_assembly");
    const int32_t execute_status = execute_assembly(host, domain, 1, managed_args,
                                                    assembly_path.c_str(), &managed_exit_code);
    log_probe_stage("coreclr_execute_assembly returned");
    std::string output = "CORECLR_INITIALIZE_OK";
    if (execute_status != 0) {
        output += "\n" + format_status("coreclr_execute_assembly", execute_status);
    } else {
        output += "\nMANAGED_EXIT_CODE=" + std::to_string(managed_exit_code);
    }

    if (run_csc) {
        std::error_code size_error;
        const auto output_size = std::filesystem::file_size(compiler_output_path, size_error);
        if (!size_error && output_size > 0) {
            output += "\nROSLYN_CSC_OUTPUT_BYTES=" + std::to_string(output_size);
            std::ofstream marker(marker_path, std::ios::binary | std::ios::trunc);
            marker << "CORECLR_NATIVE_MANAGED_OK\n";
            marker.close();
        } else {
            output += "\nROSLYN_CSC_OUTPUT_MISSING";
        }
    }

    const int32_t shutdown_status = shutdown(host, domain);
    if (shutdown_status != 0) {
        output += "\n" + format_status("coreclr_shutdown", shutdown_status);
    }
    // CoreCLR is process-scoped and must remain loaded until process exit.

    std::ifstream marker(marker_path);
    std::string marker_contents;
    std::getline(marker, marker_contents);
    const bool managed_marker_valid = marker_contents == "CORECLR_NATIVE_MANAGED_OK";
    output += managed_marker_valid ? "\nMANAGED_MARKER_OK" : "\nMANAGED_MARKER_MISSING";
    std::ifstream managed_result(app_directory / "RoslynWorkerProbe.result.txt");
    std::string result_line;
    while (std::getline(managed_result, result_line)) {
        output += "\n" + result_line;
    }
    const int result = execute_status != 0 || shutdown_status != 0 ||
                       managed_exit_code != 0 || !managed_marker_valid ? 7 : 0;
    return {result, output};
}
