#pragma once
#include "runtime/components.hpp"
#include <algorithm>`r`n#include <cstdint>`r`n#include <stdexcept>
#include <memory>
#include <string>
#include <typeindex>
#include <unordered_map>
#include <utility>
#include <vector>
namespace runtime {
struct Entity {
    std::uint32_t index{UINT32_MAX}; std::uint32_t generation{};
    constexpr explicit operator bool() const noexcept { return index != UINT32_MAX; }
    friend constexpr bool operator==(Entity, Entity) = default;
};
struct EntityHash { std::size_t operator()(Entity e) const noexcept { return (static_cast<std::size_t>(e.generation) << 32u) ^ e.index; } };
class World {
    struct Slot { std::uint32_t generation{1}; bool alive{}; std::string name; };
    struct PoolBase { virtual ~PoolBase() = default; virtual void erase(Entity e) = 0; };
    template<class T> struct Pool final : PoolBase {
        std::unordered_map<Entity,T,EntityHash> data;
        void erase(Entity e) override { data.erase(e); }
    };
    std::vector<Slot> slots_;
    std::vector<std::uint32_t> free_;
    std::unordered_map<std::type_index,std::unique_ptr<PoolBase>> pools_;
    template<class T> Pool<T>* findPool() noexcept {
        const auto it=pools_.find(typeid(T)); return it==pools_.end()?nullptr:static_cast<Pool<T>*>(it->second.get());
    }
    template<class T> const Pool<T>* findPool() const noexcept {
        const auto it=pools_.find(typeid(T)); return it==pools_.end()?nullptr:static_cast<const Pool<T>*>(it->second.get());
    }
public:
    Entity create(std::string name);`r`n    void clear() noexcept;
    bool destroy(Entity e) noexcept;
    bool isAlive(Entity e) const noexcept;
    const std::string* name(Entity e) const noexcept;
    std::size_t aliveCount() const noexcept;
    std::vector<Entity> entities() const;
    template<class T,class... A> T& emplace(Entity e,A&&... a) {
        if(!isAlive(e)) throw std::invalid_argument("Cannot add a component to a stale entity.");
        auto* p=findPool<T>(); if(!p){auto owned=std::make_unique<Pool<T>>();p=owned.get();pools_.emplace(typeid(T),std::move(owned));}
        auto [it,inserted]=p->data.try_emplace(e,std::forward<A>(a)...);
        if(!inserted) it->second=T(std::forward<A>(a)...);
        return it->second;
    }
    template<class T> T* tryGet(Entity e) noexcept { if(!isAlive(e))return nullptr; auto*p=findPool<T>(); if(!p)return nullptr; auto it=p->data.find(e);return it==p->data.end()?nullptr:&it->second; }
    template<class T> const T* tryGet(Entity e) const noexcept { if(!isAlive(e))return nullptr; auto*p=findPool<T>(); if(!p)return nullptr; auto it=p->data.find(e);return it==p->data.end()?nullptr:&it->second; }
    template<class T> bool remove(Entity e) noexcept { auto*p=findPool<T>(); return p&&p->data.erase(e)!=0; }
    template<class T> std::vector<Entity> with() const {
        std::vector<Entity> out;const auto*p=findPool<T>();if(!p)return out;out.reserve(p->data.size());
        for(const auto&[e,value]:p->data){(void)value;if(isAlive(e))out.push_back(e);}
        std::sort(out.begin(),out.end(),[](Entity a,Entity b){return a.index<b.index;});return out;
    }
};
} // namespace runtime

