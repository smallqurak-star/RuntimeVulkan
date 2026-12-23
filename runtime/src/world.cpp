#include "runtime/world.hpp"
#include <array>
#include <atomic>
#include <chrono>
#include <iomanip>
#include <random>
#include <sstream>

namespace runtime {
namespace {

std::string makePersistentId() {
    static std::atomic<std::uint64_t> sequence{};
    static const std::uint64_t seed = [] {
        std::random_device device;
        return (static_cast<std::uint64_t>(device()) << 32u) ^ device() ^
               static_cast<std::uint64_t>(std::chrono::steady_clock::now().time_since_epoch().count());
    }();
    const std::uint64_t value = sequence.fetch_add(1, std::memory_order_relaxed);
    std::mt19937_64 generator(seed ^ value);
    std::array<unsigned char, 16> bytes{};
    for (std::size_t index = 0; index < bytes.size(); index += sizeof(std::uint64_t)) {
        const std::uint64_t part = generator();
        for (std::size_t byte = 0; byte < sizeof(part); ++byte) {
            bytes[index + byte] = static_cast<unsigned char>((part >> (byte * 8u)) & 0xFFu);
        }
    }
    bytes[6] = static_cast<unsigned char>((bytes[6] & 0x0Fu) | 0x40u);
    bytes[8] = static_cast<unsigned char>((bytes[8] & 0x3Fu) | 0x80u);

    std::ostringstream text;
    text << std::hex << std::setfill('0');
    for (std::size_t index = 0; index < bytes.size(); ++index) {
        if (index == 4 || index == 6 || index == 8 || index == 10) text << '-';
        text << std::setw(2) << static_cast<unsigned>(bytes[index]);
    }
    return text.str();
}

} // namespace

Entity World::create(std::string n) {
    std::uint32_t index{};
    if (free_.empty()) {
        index = static_cast<std::uint32_t>(slots_.size());
        slots_.push_back({});
    } else {
        index = free_.back();
        free_.pop_back();
    }
    Slot& slot = slots_[index];
    slot.alive = true;
    slot.name = std::move(n);
    slot.persistentId = makePersistentId();
    const Entity entity{index, slot.generation};
    persistentIdIndex_[slot.persistentId] = entity;
    return entity;
}

void World::clear() noexcept {
    for (std::uint32_t index = 0; index < slots_.size(); ++index) {
        if (slots_[index].alive) destroy({index, slots_[index].generation});
    }
}

bool World::destroy(Entity entity) noexcept {
    if (!isAlive(entity)) return false;
    Slot& slot = slots_[entity.index];
    persistentIdIndex_.erase(slot.persistentId);
    slot.alive = false;
    slot.name.clear();
    slot.persistentId.clear();
    if (++slot.generation == 0) ++slot.generation;
    free_.push_back(entity.index);
    for (auto& [type, pool] : pools_) {
        (void)type;
        pool->erase(entity);
    }
    return true;
}

bool World::isAlive(Entity entity) const noexcept {
    return entity.index < slots_.size() && slots_[entity.index].alive && slots_[entity.index].generation == entity.generation;
}

const std::string* World::name(Entity entity) const noexcept {
    return isAlive(entity) ? &slots_[entity.index].name : nullptr;
}

const std::string* World::persistentId(Entity entity) const noexcept {
    return isAlive(entity) ? &slots_[entity.index].persistentId : nullptr;
}

bool World::setPersistentId(Entity entity, std::string id) {
    if (!isAlive(entity) || id.empty()) return false;
    const auto duplicate = persistentIdIndex_.find(id);
    if (duplicate != persistentIdIndex_.end() && duplicate->second != entity) return false;
    Slot& slot = slots_[entity.index];
    persistentIdIndex_.erase(slot.persistentId);
    slot.persistentId = std::move(id);
    persistentIdIndex_[slot.persistentId] = entity;
    return true;
}

std::size_t World::aliveCount() const noexcept {
    return static_cast<std::size_t>(std::count_if(slots_.begin(), slots_.end(), [](const Slot& slot) { return slot.alive; }));
}

std::size_t World::componentCount(Entity entity) const noexcept {
    if (!isAlive(entity)) return 0;
    std::size_t count = 0;
    for (const auto& [type, pool] : pools_) {
        (void)type;
        if (pool->contains(entity)) ++count;
    }
    return count;
}

std::vector<Entity> World::entities() const {
    std::vector<Entity> result;
    result.reserve(aliveCount());
    for (std::uint32_t index = 0; index < slots_.size(); ++index) {
        if (slots_[index].alive) result.push_back({index, slots_[index].generation});
    }
    return result;
}

} // namespace runtime
