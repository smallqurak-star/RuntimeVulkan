#include "host_runtime.hpp"

#include <jni.h>

#include <string>

namespace {

std::string copy_string(JNIEnv* environment, jstring value) {
    const char* characters = environment->GetStringUTFChars(value, nullptr);
    if (characters == nullptr) {
        return {};
    }
    std::string result(characters);
    environment->ReleaseStringUTFChars(value, characters);
    return result;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_runtimevulkan_coreclrhostprobe_MainActivity_runCoreClr(
    JNIEnv* environment, jobject, jstring runtime_root_value,
    jstring app_directory_value, jstring native_directory_value) {
    if (runtime_root_value == nullptr || app_directory_value == nullptr ||
        native_directory_value == nullptr) {
        return environment->NewStringUTF("invalid native host paths");
    }

    const std::string runtime_root = copy_string(environment, runtime_root_value);
    const std::string app_directory = copy_string(environment, app_directory_value);
    const std::string native_directory = copy_string(environment, native_directory_value);
    const HostProbeResult result = run_coreclr_host_probe(
        "/proc/self/exe", runtime_root, app_directory,
        app_directory + "/CoreClrManagedProbe.dll", native_directory);
    const std::string output = result.output + "\nHOST_PROBE_EXIT=" + std::to_string(result.exit_code);
    return environment->NewStringUTF(output.c_str());
}
