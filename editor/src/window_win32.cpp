#include "runtime_editor/window.hpp"

namespace runtime_editor {
namespace {

constexpr wchar_t kWindowClassName[] = L"RuntimeVulkanEditorWindow";

ATOM registerWindowClass(HINSTANCE instance, WNDPROC procedure) {
    WNDCLASSEXW windowClass{};
    windowClass.cbSize = sizeof(windowClass);
    windowClass.style = CS_HREDRAW | CS_VREDRAW;
    windowClass.lpfnWndProc = procedure;
    windowClass.hInstance = instance;
    windowClass.hCursor = LoadCursorW(nullptr, MAKEINTRESOURCEW(32512));
    windowClass.lpszClassName = kWindowClassName;
    const ATOM atom = RegisterClassExW(&windowClass);
    return atom != 0 || GetLastError() == ERROR_CLASS_ALREADY_EXISTS ? 1 : 0;
}

std::int32_t signedLowWord(LPARAM value) noexcept { return static_cast<std::int16_t>(LOWORD(value)); }
std::int32_t signedHighWord(LPARAM value) noexcept { return static_cast<std::int16_t>(HIWORD(value)); }

} // namespace

Window::~Window() { destroy(); }

bool Window::create(const wchar_t* title, int width, int height) {
    if (hwnd_ != nullptr || title == nullptr || width <= 0 || height <= 0) return false;
    instance_ = GetModuleHandleW(nullptr);
    if (instance_ == nullptr || registerWindowClass(instance_, &Window::windowProcedure) == 0) return false;

    RECT bounds{0, 0, width, height};
    if (!AdjustWindowRect(&bounds, WS_OVERLAPPEDWINDOW, FALSE)) return false;
    hwnd_ = CreateWindowExW(0, kWindowClassName, title, WS_OVERLAPPEDWINDOW,
        CW_USEDEFAULT, CW_USEDEFAULT, bounds.right - bounds.left, bounds.bottom - bounds.top,
        nullptr, nullptr, instance_, this);
    if (hwnd_ == nullptr) return false;
    ShowWindow(hwnd_, SW_SHOW);
    UpdateWindow(hwnd_);
    return true;
}

void Window::destroy() noexcept {
    if (hwnd_ != nullptr && IsWindow(hwnd_)) DestroyWindow(hwnd_);
    hwnd_ = nullptr;
}

void Window::pumpEvents() {
    MSG message{};
    while (PeekMessageW(&message, nullptr, 0, 0, PM_REMOVE)) {
        if (message.message == WM_QUIT) {
            enqueue({WindowEventType::Close});
            continue;
        }
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
}

bool Window::pollEvent(WindowEvent& event) {
    if (events_.empty()) return false;
    event = events_.front();
    events_.pop_front();
    return true;
}

void Window::enqueue(WindowEvent event) { events_.push_back(event); }

void Window::enqueueText(const detail::Utf16Output& output) {
    for (std::uint8_t i = 0; i < output.count; ++i) {
        WindowEvent event{};
        event.type = WindowEventType::TextInput;
        event.text = output.values[i];
        enqueue(event);
    }
}

LRESULT CALLBACK Window::windowProcedure(HWND hwnd, UINT message, WPARAM wParam, LPARAM lParam) {
    auto* window = reinterpret_cast<Window*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (message == WM_NCCREATE) {
        const auto* create = reinterpret_cast<const CREATESTRUCTW*>(lParam);
        window = static_cast<Window*>(create->lpCreateParams);
        if (window == nullptr) return FALSE;
        SetLastError(ERROR_SUCCESS);
        const LONG_PTR previous = SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(window));
        if (previous == 0 && GetLastError() != ERROR_SUCCESS) return FALSE;
        window->hwnd_ = hwnd;
    }
    if (window == nullptr) return DefWindowProcW(hwnd, message, wParam, lParam);

    const LRESULT result = window->handleMessage(message, wParam, lParam);
    if (message == WM_NCDESTROY) {
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0);
        if (window->hwnd_ == hwnd) window->hwnd_ = nullptr;
    }
    return result;
}

LRESULT Window::handleMessage(UINT message, WPARAM wParam, LPARAM lParam) {
    switch (message) {
    case WM_CLOSE:
        enqueue({WindowEventType::Close});
        DestroyWindow(hwnd_);
        return 0;
    case WM_SIZE:
        enqueue({WindowEventType::Resize, 0, 0, static_cast<std::int32_t>(LOWORD(lParam)),
            static_cast<std::int32_t>(HIWORD(lParam))});
        return 0;
    case WM_KEYDOWN: case WM_SYSKEYDOWN:
        enqueue({WindowEventType::KeyDown, static_cast<std::uint32_t>(wParam), 0, 0, 0,
            (static_cast<std::uintptr_t>(lParam) & (1u << 30u)) != 0});
        break;
    case WM_KEYUP: case WM_SYSKEYUP:
        enqueue({WindowEventType::KeyUp, static_cast<std::uint32_t>(wParam)});
        break;
    case WM_CHAR:
        enqueueText(textDecoder_.push(static_cast<char16_t>(wParam)));
        return 0;
    case WM_MOUSEMOVE:
        enqueue({WindowEventType::MouseMove, 0, 0, signedLowWord(lParam), signedHighWord(lParam)});
        return 0;
    case WM_MOUSEWHEEL: {
        POINT position{signedLowWord(lParam), signedHighWord(lParam)};
        ScreenToClient(hwnd_, &position);
        WindowEvent event{};
        event.type = WindowEventType::MouseWheel;
        event.x = position.x;
        event.y = position.y;
        event.wheelDelta = static_cast<std::int16_t>(HIWORD(wParam));
        enqueue(event);
        return 0;
    }
    case WM_LBUTTONDOWN: case WM_RBUTTONDOWN: case WM_MBUTTONDOWN: {
        const std::uint8_t button = message == WM_LBUTTONDOWN ? 0 : message == WM_RBUTTONDOWN ? 1 : 2;
        SetCapture(hwnd_);
        enqueue({WindowEventType::MouseButtonDown, 0, button, signedLowWord(lParam), signedHighWord(lParam)});
        return 0;
    }
    case WM_LBUTTONUP: case WM_RBUTTONUP: case WM_MBUTTONUP: {
        const std::uint8_t button = message == WM_LBUTTONUP ? 0 : message == WM_RBUTTONUP ? 1 : 2;
        if ((wParam & (MK_LBUTTON | MK_RBUTTON | MK_MBUTTON)) == 0) ReleaseCapture();
        enqueue({WindowEventType::MouseButtonUp, 0, button, signedLowWord(lParam), signedHighWord(lParam)});
        return 0;
    }
    case WM_SETFOCUS: enqueue({WindowEventType::FocusGained}); return 0;
    case WM_KILLFOCUS:
        enqueueText(textDecoder_.flush());
        enqueue({WindowEventType::FocusLost});
        return 0;
    case WM_NCDESTROY:
        enqueueText(textDecoder_.flush());
        break;
    default: break;
    }
    return DefWindowProcW(hwnd_, message, wParam, lParam);
}

} // namespace runtime_editor
