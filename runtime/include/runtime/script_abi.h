#ifndef RUNTIME_SCRIPT_ABI_H
#define RUNTIME_SCRIPT_ABI_H

#include <stdint.h>

/* This header is C and C# interop friendly: no STL, templates, or ownership. */
#define RUNTIME_SCRIPT_ABI_VERSION 1u

typedef struct RuntimeScriptHandle {
    uint32_t index;
    uint32_t generation;
} RuntimeScriptHandle;

typedef enum RuntimeScriptValueType {
    RUNTIME_SCRIPT_VALUE_NONE = 0,
    RUNTIME_SCRIPT_VALUE_BOOL = 1,
    RUNTIME_SCRIPT_VALUE_INT32 = 2,
    RUNTIME_SCRIPT_VALUE_FLOAT32 = 3,
    RUNTIME_SCRIPT_VALUE_HANDLE = 4
} RuntimeScriptValueType;

typedef struct RuntimeScriptValue {
    uint32_t type;
    uint32_t reserved;
    union {
        uint8_t booleanValue;
        int32_t int32Value;
        float float32Value;
        RuntimeScriptHandle handleValue;
    } data;
} RuntimeScriptValue;

#endif
