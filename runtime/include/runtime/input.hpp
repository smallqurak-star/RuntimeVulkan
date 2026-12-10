#pragma once
#include <array>
#include <cstdint>
namespace runtime {
enum class Key : std::uint16_t { W=87,A=65,S=83,D=68,Space=32,Escape=27,Count=256 };
class InputState {
 std::array<bool,256> down_{},pressed_{},released_{};std::array<bool,3> mouse_{},mousePressed_{},mouseReleased_{};int mouseX_{},mouseY_{};bool focused_{true};
public:
 void beginFrame() noexcept;void keyEvent(Key,bool) noexcept;void keyEvent(std::uint16_t,bool) noexcept;void mouseButton(unsigned,bool) noexcept;void mouseMove(int,int) noexcept;void focusLost() noexcept;
 bool down(Key k)const noexcept{return down_[static_cast<std::size_t>(k)];}bool pressed(Key k)const noexcept{return pressed_[static_cast<std::size_t>(k)];}bool released(Key k)const noexcept{return released_[static_cast<std::size_t>(k)];}
 bool mouseDown(unsigned b)const noexcept{return b<mouse_.size()&&mouse_[b];}bool mousePressed(unsigned b=0)const noexcept{return b<mousePressed_.size()&&mousePressed_[b];}bool mouseReleased(unsigned b=0)const noexcept{return b<mouseReleased_.size()&&mouseReleased_[b];}int mouseX()const noexcept{return mouseX_;}int mouseY()const noexcept{return mouseY_;}bool focused()const noexcept{return focused_;}
};
}
