#pragma once
#include "runtime/components.hpp"
#include <cstddef>
#include <filesystem>
#include <optional>
#include <span>
#include <string>
#include <string_view>
#include <vector>`r`n#include <unordered_map>
namespace runtime {
enum class AssetKind:std::uint8_t { Scene=1,Material=2,Audio=3,Texture=4,Unknown=255 };
struct AssetInfo { AssetHandle handle;AssetKind kind{};std::filesystem::path relativePath;std::size_t bytes{};std::uint32_t references{}; };
class AssetStore {
    struct Record { std::uint32_t generation{1};bool loaded{};AssetKind kind{};std::filesystem::path path;std::vector<std::byte> bytes;std::uint32_t references{}; };
    std::filesystem::path root_;std::vector<Record> records_;std::vector<std::uint32_t> free_;std::unordered_map<std::string,std::uint32_t> byPath_;
    std::optional<std::filesystem::path> resolve(std::string_view) const;
public:
    explicit AssetStore(std::filesystem::path root):root_(std::move(root)){}
    AssetHandle load(std::string_view relativePath,AssetKind kind);
    bool retain(AssetHandle) noexcept; bool release(AssetHandle) noexcept;bool unload(AssetHandle) noexcept;
    bool reload(AssetHandle);std::optional<std::string_view> text(AssetHandle) const noexcept;
    std::optional<std::span<const std::byte>> bytes(AssetHandle) const noexcept;
    std::vector<AssetInfo> list() const;
    bool valid(AssetHandle) const noexcept;
};
} // namespace runtime

