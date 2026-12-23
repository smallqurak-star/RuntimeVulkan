#include "../editor/include/runtime_editor/detail/utf16_decoder.hpp"

#include <cassert>

int main() {
    using runtime_editor::detail::Utf16Decoder;
    Utf16Decoder decoder;
    const auto bmp = decoder.push(u'A');
    assert(bmp.count == 1 && bmp.values[0] == U'A');
    const auto high = decoder.push(static_cast<char16_t>(0xD83D));
    assert(high.count == 0);
    const auto pair = decoder.push(static_cast<char16_t>(0xDE03));
    assert(pair.count == 1 && pair.values[0] == static_cast<char32_t>(0x1F603));
    const auto loneLow = decoder.push(static_cast<char16_t>(0xDC00));
    assert(loneLow.count == 1 && loneLow.values[0] == static_cast<char32_t>(0xFFFD));
    decoder.push(static_cast<char16_t>(0xD800));
    const auto interrupted = decoder.push(u'B');
    assert(interrupted.count == 2);
    assert(interrupted.values[0] == static_cast<char32_t>(0xFFFD) && interrupted.values[1] == U'B');
    decoder.push(static_cast<char16_t>(0xD800));
    const auto repeatedHigh = decoder.push(static_cast<char16_t>(0xD801));
    assert(repeatedHigh.count == 1 && repeatedHigh.values[0] == static_cast<char32_t>(0xFFFD));
    const auto flushed = decoder.flush();
    assert(flushed.count == 1 && flushed.values[0] == static_cast<char32_t>(0xFFFD));
}
