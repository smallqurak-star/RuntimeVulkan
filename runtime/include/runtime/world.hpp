#pragma once
#include "runtime/components.hpp"
#include <algorithm>
#include <cstdint>
#include <memory>
#include <stdexcept>
#include <string>
#include <typeindex>
#include <unordered_map>
#include <utility>
#include <vector>
namespace runtime {
struct EntityHash { std::size_t operator()(Entity e) const noexcept { return (static_cast<std::size_t>(e.generation)<<32u)^e.index; } };
class World {
 struct Slot { std::uint32_t generation{1}; bool alive{}; std::string name; std::string persistentId; };
 struct PoolBase { virtual ~PoolBase()=default; virtual void erase(Entity)=0; virtual bool contains(Entity) const noexcept=0; };
 template<class T> struct Pool final:PoolBase { std::unordered_map<Entity,T,EntityHash> data; void erase(Entity e) override { data.erase(e); } bool contains(Entity e) const noexcept override { return data.contains(e); } };
 std::vector<Slot> slots_; std::vector<std::uint32_t> free_; std::unordered_map<std::string,Entity> persistentIdIndex_; std::unordered_map<std::type_index,std::unique_ptr<PoolBase>> pools_;
 template<class T> Pool<T>* findPool() noexcept { auto i=pools_.find(typeid(T));return i==pools_.end()?nullptr:static_cast<Pool<T>*>(i->second.get()); }
 template<class T> const Pool<T>* findPool() const noexcept { auto i=pools_.find(typeid(T));return i==pools_.end()?nullptr:static_cast<const Pool<T>*>(i->second.get()); }
public:
 Entity create(std::string name={}); void clear() noexcept; bool destroy(Entity) noexcept; bool isAlive(Entity) const noexcept; const std::string* name(Entity) const noexcept; const std::string* persistentId(Entity) const noexcept; bool setPersistentId(Entity,std::string); std::size_t aliveCount() const noexcept; std::size_t componentCount(Entity) const noexcept; std::vector<Entity> entities() const;
 template<class T,class... A> T& emplace(Entity e,A&&... a) { if(!isAlive(e))throw std::invalid_argument("stale entity");auto*p=findPool<T>();if(!p){auto q=std::make_unique<Pool<T>>();p=q.get();pools_.emplace(typeid(T),std::move(q));}auto [i,inserted]=p->data.try_emplace(e,std::forward<A>(a)...);if(!inserted)i->second=T(std::forward<A>(a)...);return i->second; }
 template<class T> T* tryGet(Entity e) noexcept { if(!isAlive(e))return nullptr;auto*p=findPool<T>();if(!p)return nullptr;auto i=p->data.find(e);return i==p->data.end()?nullptr:&i->second; }
 template<class T> const T* tryGet(Entity e) const noexcept { if(!isAlive(e))return nullptr;auto*p=findPool<T>();if(!p)return nullptr;auto i=p->data.find(e);return i==p->data.end()?nullptr:&i->second; }
 template<class T> bool remove(Entity e) noexcept { auto*p=findPool<T>();return p&&isAlive(e)&&p->data.erase(e)!=0; }
 template<class T> std::vector<Entity> with() const { std::vector<Entity> out;auto*p=findPool<T>();if(!p)return out;for(auto&[e,v]:p->data){(void)v;if(isAlive(e))out.push_back(e);}std::sort(out.begin(),out.end(),[](Entity a,Entity b){return a.index<b.index;});return out; }
};
}
