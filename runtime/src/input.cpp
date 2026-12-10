#include "runtime/input.hpp"
namespace runtime {
void InputState::beginFrame()noexcept{pressed_.fill(false);released_.fill(false);mousePressed_.fill(false);mouseReleased_.fill(false);}
void InputState::keyEvent(Key k,bool d)noexcept{keyEvent(static_cast<std::uint16_t>(k),d);}
void InputState::keyEvent(std::uint16_t k,bool d)noexcept{if(k>=down_.size()||!focused_)return;if(d&&!down_[k])pressed_[k]=true;if(!d&&down_[k])released_[k]=true;down_[k]=d;}
void InputState::mouseButton(unsigned b,bool d)noexcept{if(b>=mouse_.size()||!focused_)return;if(d&&!mouse_[b])mousePressed_[b]=true;if(!d&&mouse_[b])mouseReleased_[b]=true;mouse_[b]=d;}
void InputState::mouseMove(int x,int y)noexcept{mouseX_=x;mouseY_=y;}
void InputState::focusLost()noexcept{focused_=false;for(std::size_t i=0;i<down_.size();++i)if(down_[i]){down_[i]=false;released_[i]=true;}for(std::size_t i=0;i<mouse_.size();++i)if(mouse_[i]){mouse_[i]=false;mouseReleased_[i]=true;}}
}
