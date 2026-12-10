#include "runtime/world.hpp"
namespace runtime {
Entity World::create(std::string n){std::uint32_t i;if(free_.empty()){i=static_cast<std::uint32_t>(slots_.size());slots_.push_back({});}else{i=free_.back();free_.pop_back();}auto&s=slots_[i];s.alive=true;s.name=std::move(n);return {i,s.generation};}
void World::clear()noexcept{for(std::uint32_t i=0;i<slots_.size();++i)if(slots_[i].alive)destroy({i,slots_[i].generation});}
bool World::destroy(Entity e)noexcept{if(!isAlive(e))return false;auto&s=slots_[e.index];s.alive=false;s.name.clear();if(++s.generation==0)++s.generation;free_.push_back(e.index);for(auto&[type,p]:pools_){(void)type;p->erase(e);}return true;}
bool World::isAlive(Entity e)const noexcept{return e.index<slots_.size()&&slots_[e.index].alive&&slots_[e.index].generation==e.generation;}
const std::string* World::name(Entity e)const noexcept{return isAlive(e)?&slots_[e.index].name:nullptr;}
std::size_t World::aliveCount()const noexcept{return static_cast<std::size_t>(std::count_if(slots_.begin(),slots_.end(),[](auto&s){return s.alive;}));}
std::vector<Entity> World::entities()const{std::vector<Entity> out;out.reserve(aliveCount());for(std::uint32_t i=0;i<slots_.size();++i)if(slots_[i].alive)out.push_back({i,slots_[i].generation});return out;}
}
