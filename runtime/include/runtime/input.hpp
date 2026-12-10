#pragma once
#include <array>
#include <cstdint>
namespace runtime {
enum class Key:std::uint16_t { Unknown=0, W=0x57,A=0x41,S=0x53,D=0x44, Up=0x26,Down=0x28,Left=0x25,Right=0x27,Space=0x20,Delete=0x2E,R=0x52,Count=256 };
class InputState {
    std::array<bool,256> held_{}, pressed_{}, released_{}; int mouseX_{},mouseY_{}; bool mouseDown_{},mousePressed_{},mouseReleased_{},focused_{true};
public:
    void beginFrame() noexcept {pressed_.fill(false);released_.fill(false);mousePressed_=false;mouseReleased_=false;}
    void keyEvent(std::uint16_t key,bool down) noexcept;
    bool isDown(Key key) const noexcept {return held_[static_cast<std::uint16_t>(key)];}
    bool pressed(Key key) const noexcept {return pressed_[static_cast<std::uint16_t>(key)];}
    bool released(Key key) const noexcept {return released_[static_cast<std::uint16_t>(key)];}
    void mouseMove(int x,int y) noexcept {mouseX_=x;mouseY_=y;}
    void mouseButton(bool down) noexcept;
    int mouseX() const noexcept{return mouseX_;} int mouseY() const noexcept{return mouseY_;}
    bool mouseDown() const noexcept{return mouseDown_;} bool mousePressed() const noexcept{return mousePressed_;} bool mouseReleased() const noexcept{return mouseReleased_;}
    void focus(bool focused) noexcept;
};
} // namespace runtime
