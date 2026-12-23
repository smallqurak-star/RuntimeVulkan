#pragma once
#include "runtime/world.hpp"
#include <filesystem>
#include <string>
namespace runtime {
struct SceneResult { bool success{};std::string error;std::size_t objects{}; };
class SceneSerializer {
public:
    static constexpr unsigned schemaVersion=3;
    SceneResult save(const World&,const std::filesystem::path&)const;
    SceneResult load(World&,const std::filesystem::path&)const;
};
}
