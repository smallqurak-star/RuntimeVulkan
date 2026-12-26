# Production Script Compiler Adapter Boundary

Status: Stage 5 contract boundary. This document defines production
compiler-adapter admission and the explicit external-process wrapper. It does
not claim that RuntimeVulkan ships a managed compiler, registers a compiler at
app startup, loads CoreCLR, or executes project C# code.

## Purpose

The compiler is a replaceable tool process behind an explicit engine-owned
contract. A project choice must never cause the app to scan a directory, pick a
newest executable, load an arbitrary shared library, or silently fall back to a
different compiler. The Android host may register an adapter only when its
identity is consistent with the runtime package pin and the requested target.

The adapter boundary has four separate responsibilities:

1. **Resolution** selects an explicitly registered adapter for the persisted
   project runtime choice.
2. **Admission** proves that the descriptor matches the engine's pinned
   runtime/compiler identity, target ABI, and target framework.
3. **Process isolation** starts only an explicitly configured executable with
   an argument vector, a cleared environment plus approved overrides, bounded
   output capture, and timeout/cancellation handling.
4. **Execution** runs the admitted compiler through the existing transactional
   output contract. Production registration remains absent until package
   trust, host loading, and managed-execution policy are independently enabled.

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

### External process adapter

`ScriptCompilerProcessAdapter` is now an implemented but explicitly
unregistered adapter. It is not added to the app-start registry. A future host
must provide a descriptor already admitted by `ScriptCompilerProductionPolicy`
and construct the adapter from a reviewed executable path and exact output
set. The current tests inject a fake `ScriptCompilerProcessFactory`; they do
not start a real .NET compiler or prove that compiler output is production
usable.

The process boundary enforces these rules:

- The executable is an explicit absolute canonical file. There is no PATH
  lookup, directory scan, latest-version selection, shell command string, or
  command fallback.
- Arguments are passed as a list to `ProcessBuilder`. The working directory is
  the canonical project root. The process receives the transaction staging
  directory as its output path, never the final published output directory.
- `ProcessBuilder`'s inherited environment is cleared. Only the defined
  allowlist (`DOTNET_ROOT`, `DOTNET_CLI_HOME`, `HOME`, `TMPDIR`, `TEMP`,
  `PATH`, `ANDROID_NDK_HOME`) may be supplied explicitly. An empty environment
  remains the default.
- The adapter declares a non-empty, safe, unique expected-artifact list before
  launch. After exit, the staging tree is walked without following links. Any
  symbolic link, unsupported entry, or difference between the actual file set
  and the declared set is rejected before transaction commit.
- stdout and stderr are drained concurrently. Captured output is bounded
  (64 KiB stdout and 128 KiB stderr by default); once a stream exceeds its
  limit, remaining bytes are still drained and discarded so the child cannot
  deadlock on a full pipe. Timeout and cancellation request termination of the
  direct child process and forcibly terminate it if needed. The current
  Android implementation does not supervise or terminate grandchildren.
  Before production SDK integration, the launcher must guarantee a
  single-process worker or add Android-compatible child-process supervision.
  Staged output is not published. Cancellation is checked again after process
  exit and before artifact registration/publication.
- The default timeout is 120 seconds. Limits are constructor-validated and
  may be changed only by explicit adapter construction.

This is a process-launch and output-safety seam, not a working SDK adapter:
there is no pinned compiler command line, response-file protocol, generated
assembly validation, or real compiler process integration test on Android.
There is no startup registration. The current product's release trust root is
unconfigured and managed execution remains disabled.

The separate `CompilerWorkerRequest` / `CompilerWorkerCompletion` DTOs and
`CompilerWorkerWireCodec` define a bounded metadata message only. `RVWK` wire
v1 has a 16 MiB maximum, fixed enum tags, explicit payload length, strict
UTF-8, canonical record ordering, and malformed/trailing/oversized packet
rejection. It does not carry source bytes and does not implement Binder or
service transport. The worker placement and future read-only manifest transfer
are recorded in [`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md).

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
| Process emits undeclared file or symlink | `FAILED` before commit | Publish untracked or linked output |
| Process times out, is cancelled, or exceeds output limit | Failed/cancelled, previous output preserved | Hung child or unbounded diagnostic memory |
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
5. Prove compiler host placement before implementing a real command. The
   Windows-hosted .NET SDK smoke is not an Android SDK host. The current
   preferred Android direction is the isolated worker in
   [`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md).
6. Pin the actual Android compiler artifact, references, notices, and version;
   validate offline arm64 execution and process/IPC supervision on device.
7. Register the Android worker only after trust-root, host, process-cancellation,
   resource-limit, diagnostic, and output-rollback checks pass.
8. Enable managed execution as a separate reviewed change, with device smoke
   evidence and an explicit version/patch record.

This order keeps a compiler identity check from being mistaken for a working
runtime and keeps a working diagnostic probe from becoming an accidental code
execution path.

The host-placement decision for the next compiler stage is recorded in
[`SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md`](SCRIPT-COMPILER-HOST-PLACEMENT-ADR.md).
The locally available SDK/workload is a Windows host toolchain; its presence
does not establish an Android SDK/MSBuild host. The selected direction is an
offline isolated Android CoreCLR/Roslyn worker, pending package/license and
on-device compatibility proof.
