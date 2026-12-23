# Scene File Format

The runtime scene serializer writes schema version 3 and reads versions 1, 2, and 3. Versions 1 and 2 are migration inputs; loading either assigns new persistent object IDs in memory, and saving writes version 3.

## Version 3 Structure

Version 3 adds a canonical lowercase UUID to each object header. Component record meanings and validation remain the same as version 2.

```text
RUNTIME_SCENE 3
OBJECT "Object name" "123e4567-e89b-42d3-a456-426614174000" <component-count>
...
```

The ID identifies the authored scene object across save/reopen, reordering, and runtime reconstruction. It is not a process-local `Entity` handle. IDs must be unique within the scene; a malformed or duplicate ID rejects the entire load and leaves the destination world unchanged. Saving an object with no valid persistent ID fails rather than creating an ID as a side effect of save.

## Version 2 Structure (legacy)

Files are UTF-8-compatible text records. The current reader accepts ASCII field names and quoted object names, one record per line, and CRLF or LF line endings.

```text
RUNTIME_SCENE 2
OBJECT "Object name" <component-count>
TRANSFORM <position xyz> <rotation-radians xyz> <scale xyz>
CAMERA <vertical-fov-radians> <aspect> <near> <far>
MESH <primitive-enum> <visible-0-or-1>
BOX_COLLIDER <size xyz> <enabled-0-or-1> <trigger-0-or-1>
SPHERE_COLLIDER <radius> <enabled-0-or-1> <trigger-0-or-1>
RIGIDBODY <velocity xyz> <mass> <static-0-or-1>
ANIMATOR <time> <duration> <playing> <looping> <position-track> <rotation-track> <scale-track>
AUDIO <gain> <play-on-create-0-or-1>
```

Each track is encoded as a key count followed by repeated `<time> <x> <y> <z>` values. Key times must be finite, strictly increasing, and within the clip duration. A track is limited to 65,536 keys. An object is limited to 64 component records.

The component count is the number of following component records. Object names cannot contain carriage returns or line feeds. Unknown, duplicate, malformed, or unsupported component records reject the entire load. Saving also rejects runtime component types without a registered scene representation instead of silently dropping them. Loading occurs into a temporary `World`; the destination world is replaced only after the whole file validates.

## Persistence Boundaries

`Entity` and `AssetHandle` are process-local handles and are not written to scene files. Mesh and audio references that contain runtime asset handles cause save to fail with a diagnostic until the asset system provides stable persistent identities. The remaining mesh primitive/visibility and audio emitter gain/play-on-create settings are persisted.

Legacy v1/v2 files do not contain persistent IDs. Readers assign fresh IDs on each legacy load; once saved as v3, those assigned IDs become stable. Hierarchy, cross-object references, and prefab overrides may build on these IDs later.

## Write and Failure Semantics

The serializer validates and constructs the complete output before touching the destination. It creates a sibling temporary file exclusively, flushes and closes it, then renames it over the destination. Transient file-replacement contention is retried briefly. Serialization or write failure leaves the prior destination untouched. Failed temporary files are removed when possible. Flush/close does not promise survival across sudden power loss.

The format uses the classic `C` numeric locale and `max_digits10` float precision to preserve `float` values through text round-trips across machines with different regional settings. The reader rejects non-finite or invalid camera, collider, rigidbody, animator, and audio values. Unsupported schema versions fail without changing the destination world.

## Version 1 Migration

Version 1 stores object names, optional transforms, and optional built-in mesh primitive/visibility fields in a compact token stream. The reader retains support for those files. Version 1 did not store camera, physics, animation, or audio components; those cannot be recovered during migration.
