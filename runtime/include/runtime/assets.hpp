#pragma once
#include "runtime/identity.hpp"
#include <cstddef>
#include <filesystem>
#include <optional>
#include <span>
#include <string_view>
#include <unordered_map>
#include <vector>
namespace runtime {
enum class AssetKind:std::uint8_t { Mesh=1,Material=2,Scene=3,Audio=4,Texture=5,Unknown=255 };
class AssetStore {
 struct Record { std::uint32_t generation{1};bool loaded{};AssetKind kind{};std::filesystem::path path;std::vector<std::byte> data;std::uint32_t references{}; };
 std::filesystem::path root_;std::vector<Record> records_;std::vector<std::uint32_t> free_;std::unordered_map<std::string,std::uint32_t> byPath_;
 std::optional<std::filesystem::path> resolve(std::string_view)const;
public:
 explicit AssetStore(std::filesystem::path root):root_(std::move(root)){}
 AssetHandle load(std::string_view,AssetKind);bool valid(AssetHandle)const noexcept;bool retain(AssetHandle)noexcept;bool release(AssetHandle)noexcept;bool unload(AssetHandle)noexcept;bool reload(AssetHandle);
 std::uint32_t referenceCount(AssetHandle)const noexcept;std::optional<std::span<const std::byte>> bytes(AssetHandle)const noexcept;
};
}
