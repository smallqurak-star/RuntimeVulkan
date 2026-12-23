#include <cstdio>
#include <dlfcn.h>

int main(int argc, char** argv) {
    if (argc != 2) {
        std::fprintf(stderr, "usage: coreclr_native_probe <absolute-libcoreclr.so-path>\n");
        return 2;
    }

    dlerror();
    void* runtime = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    if (runtime == nullptr) {
        std::fprintf(stderr, "dlopen failed: %s\n", dlerror());
        return 3;
    }

    constexpr const char* required_symbols[] = {
        "coreclr_initialize",
        "coreclr_execute_assembly",
        "coreclr_create_delegate",
        "coreclr_shutdown",
        "coreclr_shutdown_2",
    };

    bool passed = true;
    for (const char* name : required_symbols) {
        dlerror();
        void* symbol = dlsym(runtime, name);
        const char* error = dlerror();
        if (error != nullptr || symbol == nullptr) {
            std::fprintf(stderr, "missing %s: %s\n", name, error == nullptr ? "null symbol" : error);
            passed = false;
        } else {
            std::printf("found %s\n", name);
        }
    }

    if (dlclose(runtime) != 0) {
        std::fprintf(stderr, "dlclose failed: %s\n", dlerror());
        return 4;
    }
    return passed ? 0 : 5;
}
