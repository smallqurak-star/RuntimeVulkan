#pragma once
#include "runtime/assets.hpp"
#include "runtime/systems.hpp"`r`n#include "runtime/world.hpp"
#include <string>
namespace runtime {
struct SceneLoadResult { bool success{};std::string error;std::size_t objects{};AssetHandle handle{}; };
class SceneLoader {
public:
    static constexpr std::uint32_t schemaVersion=1;
    SceneLoadResult load(World&,AssetStore&,std::string_view relativePath="scenes/runtime.scene") const;
};
} // namespace runtime

