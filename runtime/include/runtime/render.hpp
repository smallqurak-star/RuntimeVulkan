#pragma once
#include "runtime/math.hpp"
#include "runtime/world.hpp"
#include <span>
#include <string_view>
#include <vector>
namespace runtime {
struct Vertex { float x{},y{};Color color{}; };
struct DrawRect { Rect rect;Color color; };
struct DrawCircle { Vec2 center;float radius{};Color color; };
struct DrawLine { Vec2 start,end;float thickness{1};Color color; };
struct DrawText { Vec2 position;float height{18};Color color;std::string text; };
class DrawList {
    std::vector<DrawRect> rectangles_;std::vector<DrawCircle> circles_;std::vector<DrawLine> lines_;std::vector<DrawText> texts_;
public:
    void clear() {rectangles_.clear();circles_.clear();lines_.clear();texts_.clear();}
    void rectangle(Rect r,Color c){rectangles_.push_back({r,c});}
    void circle(Vec2 p,float radius,Color c){circles_.push_back({p,radius,c});}
    void line(Vec2 a,Vec2 b,float width,Color c){lines_.push_back({a,b,width,c});}
    void text(Vec2 pos,float size,Color c,std::string_view value){texts_.push_back({pos,size,c,std::string(value)});}
    const auto& rectangles() const noexcept{return rectangles_;}const auto& circles()const noexcept{return circles_;}const auto& lines()const noexcept{return lines_;}const auto& texts()const noexcept{return texts_;}
};
void drawWorld(const World& world,DrawList& output);
} // namespace runtime
