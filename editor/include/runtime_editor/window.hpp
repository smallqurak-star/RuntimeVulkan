#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <Windows.h>

#include <cstdint>
#include <deque>

namespace runtime_editor {

enum class WindowEventType : std::uint8_t {
    Close, Resize, KeyDown, KeyUp, MouseMove, MouseButtonDown, MouseButtonUp,
    FocusGained, FocusLost
};

struct WindowEvent {
    WindowEventType type{};
    std::uint32_t key{};
    std::uint8_t mouseButton{};
    std::int32_t x{};
    std::int32_t y{};
    bool repeat{};
};

class Window final {
public:
    Window() = default;
    ~Window();
    Window(const Window&) = delete;
    Window& operator=(const Window&) = delete;
    Window(Window&&) = delete;
    Window& operator=(Window&&) = delete;

    bool create(const wchar_t* title, int width, int height);
    void destroy() noexcept;
    void pumpEvents();
    bool pollEvent(WindowEvent& event);

    HWND nativeHandle() const noexcept { return hwnd_; }
    HINSTANCE nativeInstance() const noexcept { return instance_; }
    bool isOpen() const noexcept { return hwnd_ != nullptr; }

private:
    static LRESULT CALLBACK windowProcedure(HWND hwnd, UINT message, WPARAM wParam, LPARAM lParam);
    LRESULT handleMessage(UINT message, WPARAM wParam, LPARAM lParam);
    void enqueue(WindowEvent event);

    HINSTANCE instance_{};
    HWND hwnd_{};
    std::deque<WindowEvent> events_;
};

} // namespace runtime_editor
