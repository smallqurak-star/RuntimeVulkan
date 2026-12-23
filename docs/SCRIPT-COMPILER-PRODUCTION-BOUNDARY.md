# Production Script Compiler Adapter Boundary

Status: Stage 5 contract boundary. This document defines the production
compiler-adapter admission rules. It does not claim that RuntimeVulkan ships a
managed compiler, loads CoreCLR, or executes project C# code.

## Purpose

The compiler is a replaceable tool process behind an explicit engine-owned
contract. A project choice must never cause the app to scan a directory, pick a
newest executable, load an arbitrary shared library, or silently fall back to a
different compiler. The Android host may register an adapter only when its
identity is consistent with the runtime package pin and the requested target.

The adapter boundary has three separate responsibilities:

1. **Resolution** selects an explicitly registered adapter for the persisted
   project runtime choice.
2. **Admission** proves that the descriptor matches the engine's pinned
   runtime/compiler identity, target ABI, and target framework.
3. **Execution** runs the admitted compiler through the existing transactional
   output contract. Execution remains disabled until package trust, host
   loading, and managed-execution policy are independently enabled.

No one of these steps is evidence for the others. A valid descriptor is not a
trusted package; a trusted package is not a compiler process; a successful
compile is not permission to execute the resulting assembly.

## Pinned target

The first managed target is deliberately narrow and versioned:

| Field | Required value |
|---|---|
| Runtime ID | `dotnet-coreclr-android` |
| Runtime version | `11.0.1` |
| Compiler ID | `dotnet-sdk` |
| Compiler version | `11.0.101` |
| Target framework | `net11.0-android` |
| Supported ABIs | `arm64-v8a`, `x86_64` |

The values above are compatibility pins, not download instructions. A package
or adapter with a newer, older, or differently named toolchain is unavailable
until a deliberate pin change is reviewed, tested, and documented.

## Descriptor requirements

An adapter descriptor must provide at least:

- a non-empty stable adapter/compiler ID;
- an exact adapter/compiler version;
- the runtime ID it serves;
- the target ABI or target family it can produce;
- a deterministic relationship to the target framework used by the compile
  request.

Admission compares the descriptor to the selected `ScriptRuntimePin` using
exact, case-sensitive identity checks. The following mismatches are rejected
before the compiler is called:

- runtime ID differs from the project pin;
- compiler ID differs from the pin;
- compiler version differs from the pin;
- adapter target does not match the requested Android ABI;
- compile request target framework differs from the pinned framework;
- the selected ABI is not in the pin's supported ABI set;
- the project requests managed compilation but no explicit adapter is
  registered.

The registry is an in-memory allow-list. It does not discover adapters from
the project, APK, assets, or external directories. Duplicate runtime
registrations are an error rather than a last-registration-wins policy.

## Resolution and admission flow

```text
project manifest
    |
    v
ProjectScriptRuntime.NONE ------------------------> SKIPPED (native only)
    |
    v
managed-adapter choice
    |
    v
explicit registry lookup by runtime ID
    |                         \
    | missing                  \ found
    v                           v
UNAVAILABLE              descriptor/pin/ABI/TFM checks
                                  |             \
                                  | mismatch    \ match
                                  v               v
                             UNAVAILABLE      ADMITTED
                                                    |
                                                    v
                               package trust + host + execution gate
                                                    |
                                      disabled ------+------ enabled
                                      (current)              |
                                                              v
                                                   ScriptCompilerRunner
```

The resolution result must retain a structured diagnostic. It must identify
the failed phase and the mismatching field without exposing a path to an
untrusted executable or attempting to execute it. A managed project never
silently changes to native-only because the adapter is absent or mismatched.

## Compile request and output rules

An admitted adapter receives a deterministic `ScriptBuildPlan` and a
`ScriptCompileRequest`. The request contains the project root, output
directory, input plan, target framework, and engine API version. The adapter
may write only through `ScriptOutputTransaction`:

1. create or replace files inside the transaction staging directory;
2. use project-relative artifact paths;
3. reject absolute paths, traversal (`..`), empty paths, and paths that resolve
   outside staging;
4. register every final artifact with byte count and SHA-256;
5. commit only after the complete artifact set is present.

The runner publishes the staging directory atomically. A compiler failure,
cancellation, unsafe output, or commit failure removes staging and preserves
the previously published output. An output directory is never considered
valid merely because one DLL exists; the adapter must publish the complete set
required by its descriptor and target.

Diagnostics are structured and stable:

| Phase | Use |
|---|---|
| `VALIDATION` | pin, ABI, target-framework, input, or policy rejection |
| `COMPILATION` | compiler process or source diagnostic |
| `OUTPUT_COMMIT` | artifact validation, publication, or rollback failure |

Each diagnostic should include severity, machine-readable code, optional
project-relative path, optional line/column, and a human-readable message.
The engine does not parse arbitrary compiler text into a successful result and
does not publish partial output.

## Trust and execution separation

The production compiler boundary is downstream of runtime package trust and
upstream of managed execution:

- The signed runtime-package verifier validates package identity, archive
  contents, host layout, and hashes.
- The private installer validates extraction and receipt integrity, then
  exposes metadata through the active-package inspection API.
- The trust-root and bridge policies decide whether the package may be
  registered for this process.
- The compiler admission policy decides whether a registered adapter matches
  the exact pin and request.
- The managed-execution gate remains the final decision before loading or
  invoking managed code.

At the current Stage 5 boundary, the runtime trust root is intentionally not
configured in the release APK, the bridge is not proven, no production
compiler adapter is registered at app startup, and managed execution remains
disabled. Tests may use in-memory fake adapters to exercise transaction and
diagnostic behavior; those tests must not be described as production C#
execution.

## Acceptance matrix

| Case | Expected result | Must not happen |
|---|---|---|
| Native-only project | `SKIPPED` with informational diagnostic | Compiler lookup or process start |
| Managed project, no adapter | `UNAVAILABLE` with stable code | Fallback to native-only |
| Wrong runtime ID | `UNAVAILABLE` | Adapter invocation |
| Wrong compiler ID/version | `UNAVAILABLE` | Tool substitution |
| Wrong ABI or target framework | `UNAVAILABLE` | Cross-target output publication |
| Matching descriptor, trust/host disabled | Metadata admitted, execution disabled | CLR load or script callback |
| Matching descriptor, all gates enabled | Compile through transaction | Partial output or direct output writes |
| Compiler failure/cancel | Failed result, prior output preserved | Destructive replacement |
| Duplicate registration | Registration error | Last-registration-wins behavior |

## Implementation sequence

The implementation should proceed in this order:

1. Keep the pin in one engine-owned source of truth and expose it to policy
   code without duplicating literals.
2. Validate descriptor identity, ABI, and target framework before invoking an
   adapter.
3. Add focused tests for every mismatch and for the matching metadata-only
   path.
4. Register no production adapter until the signed host package, Android
   bridge inventory, and release trust root are complete.
5. Connect the admitted adapter to a real compiler process only after process
   cancellation, resource limits, diagnostics, and output rollback have been
   tested on both supported ABIs.
6. Enable managed execution as a separate reviewed change, with device smoke
   evidence and an explicit version/patch record.

This order keeps a compiler identity check from being mistaken for a working
runtime and keeps a working diagnostic probe from becoming an accidental code
execution path.
