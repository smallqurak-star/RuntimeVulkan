#ifndef RUNTIME_SCRIPT_RUNTIME_PACKAGE_H
#define RUNTIME_SCRIPT_RUNTIME_PACKAGE_H

#include <stdint.h>

/* Fixed-width metadata for a future managed runtime/compiler package. */
#define RUNTIME_SCRIPT_PACKAGE_ABI_VERSION 1u
#define RUNTIME_SCRIPT_PACKAGE_RUNTIME_ID_CAPACITY 64u
#define RUNTIME_SCRIPT_PACKAGE_VERSION_CAPACITY 32u
#define RUNTIME_SCRIPT_PACKAGE_COMPILER_ID_CAPACITY 64u
#define RUNTIME_SCRIPT_PACKAGE_COMPILER_VERSION_CAPACITY 32u
#define RUNTIME_SCRIPT_PACKAGE_SHA256_CAPACITY 65u
#define RUNTIME_SCRIPT_PACKAGE_LICENSE_ID_CAPACITY 48u
#define RUNTIME_SCRIPT_PACKAGE_PATH_CAPACITY 192u

typedef struct RuntimeScriptPackageDescriptor {
    uint32_t packageAbiVersion;
    uint32_t scriptAbiVersion;
    uint8_t available;
    uint8_t reserved[3];
    char runtimeId[RUNTIME_SCRIPT_PACKAGE_RUNTIME_ID_CAPACITY];
    char runtimeVersion[RUNTIME_SCRIPT_PACKAGE_VERSION_CAPACITY];
    char compilerId[RUNTIME_SCRIPT_PACKAGE_COMPILER_ID_CAPACITY];
    char compilerVersion[RUNTIME_SCRIPT_PACKAGE_COMPILER_VERSION_CAPACITY];
    char artifactSha256[RUNTIME_SCRIPT_PACKAGE_SHA256_CAPACITY];
    char licenseId[RUNTIME_SCRIPT_PACKAGE_LICENSE_ID_CAPACITY];
    char artifactRelativePath[RUNTIME_SCRIPT_PACKAGE_PATH_CAPACITY];
} RuntimeScriptPackageDescriptor;

typedef enum RuntimeScriptPackageValidationCode {
    RUNTIME_SCRIPT_PACKAGE_VALID = 0,
    RUNTIME_SCRIPT_PACKAGE_NULL_DESCRIPTOR = 1,
    RUNTIME_SCRIPT_PACKAGE_ABI_MISMATCH = 2,
    RUNTIME_SCRIPT_PACKAGE_SCRIPT_ABI_MISMATCH = 3,
    RUNTIME_SCRIPT_PACKAGE_INVALID_AVAILABILITY = 4,
    RUNTIME_SCRIPT_PACKAGE_MISSING_IDENTITY = 5,
    RUNTIME_SCRIPT_PACKAGE_INVALID_SHA256 = 6,
    RUNTIME_SCRIPT_PACKAGE_INVALID_PATH = 7
} RuntimeScriptPackageValidationCode;

static inline uint32_t runtimeScriptPackageStringLength(const char* value, uint32_t capacity) {
    if (value == 0 || capacity == 0) return 0;
    for (uint32_t i = 0; i < capacity; ++i) {
        if (value[i] == '\0') return i;
    }
    return 0;
}

static inline int runtimeScriptPackageStringPresent(const char* value, uint32_t capacity) {
    return runtimeScriptPackageStringLength(value, capacity) > 0;
}

static inline int runtimeScriptPackageSha256Valid(const char* value) {
    const uint32_t length = runtimeScriptPackageStringLength(value, RUNTIME_SCRIPT_PACKAGE_SHA256_CAPACITY);
    if (length != 64u) return 0;
    for (uint32_t i = 0; i < length; ++i) {
        const char c = value[i];
        const int digit = c >= '0' && c <= '9';
        const int lower = c >= 'a' && c <= 'f';
        const int upper = c >= 'A' && c <= 'F';
        if (!digit && !lower && !upper) return 0;
    }
    return 1;
}

static inline int runtimeScriptPackagePathValid(const char* value) {
    const uint32_t length = runtimeScriptPackageStringLength(value, RUNTIME_SCRIPT_PACKAGE_PATH_CAPACITY);
    if (length == 0u) return 0;
    uint32_t segmentLength = 0u;
    uint32_t segmentDots = 0u;
    for (uint32_t i = 0; i <= length; ++i) {
        const char c = i == length ? '/' : value[i];
        if (c == '\\' || c == ':') return 0;
        if (c == '/') {
            if (segmentLength == 0u || segmentDots == segmentLength || (segmentDots == 2u && segmentLength == 2u)) return 0;
            segmentLength = 0u;
            segmentDots = 0u;
            continue;
        }
        ++segmentLength;
        if (c == '.') ++segmentDots;
    }
    return 1;
}

static inline RuntimeScriptPackageValidationCode runtimeScriptPackageValidate(
    const RuntimeScriptPackageDescriptor* descriptor,
    uint32_t expectedScriptAbiVersion) {
    if (descriptor == 0) return RUNTIME_SCRIPT_PACKAGE_NULL_DESCRIPTOR;
    if (descriptor->packageAbiVersion != RUNTIME_SCRIPT_PACKAGE_ABI_VERSION) {
        return RUNTIME_SCRIPT_PACKAGE_ABI_MISMATCH;
    }
    if (descriptor->scriptAbiVersion != expectedScriptAbiVersion) {
        return RUNTIME_SCRIPT_PACKAGE_SCRIPT_ABI_MISMATCH;
    }
    if (descriptor->available > 1u) return RUNTIME_SCRIPT_PACKAGE_INVALID_AVAILABILITY;
    if (!runtimeScriptPackageStringPresent(descriptor->runtimeId, RUNTIME_SCRIPT_PACKAGE_RUNTIME_ID_CAPACITY) ||
        !runtimeScriptPackageStringPresent(descriptor->runtimeVersion, RUNTIME_SCRIPT_PACKAGE_VERSION_CAPACITY) ||
        !runtimeScriptPackageStringPresent(descriptor->compilerId, RUNTIME_SCRIPT_PACKAGE_COMPILER_ID_CAPACITY) ||
        !runtimeScriptPackageStringPresent(descriptor->compilerVersion, RUNTIME_SCRIPT_PACKAGE_COMPILER_VERSION_CAPACITY) ||
        !runtimeScriptPackageStringPresent(descriptor->licenseId, RUNTIME_SCRIPT_PACKAGE_LICENSE_ID_CAPACITY)) {
        return RUNTIME_SCRIPT_PACKAGE_MISSING_IDENTITY;
    }
    if (!runtimeScriptPackageSha256Valid(descriptor->artifactSha256)) {
        return RUNTIME_SCRIPT_PACKAGE_INVALID_SHA256;
    }
    if (!runtimeScriptPackagePathValid(descriptor->artifactRelativePath)) {
        return RUNTIME_SCRIPT_PACKAGE_INVALID_PATH;
    }
    return RUNTIME_SCRIPT_PACKAGE_VALID;
}

#endif
