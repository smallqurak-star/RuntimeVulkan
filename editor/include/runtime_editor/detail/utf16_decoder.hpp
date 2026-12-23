#pragma once

#include <array>
#include <cstdint>

namespace runtime_editor::detail {

struct Utf16Output {
    std::array<char32_t, 2> values{};
    std::uint8_t count{};
};

class Utf16Decoder final {
public:
    Utf16Output push(char16_t unit) noexcept {
        Utf16Output output;
        if (isHighSurrogate(unit)) {
            if (pendingHigh_ != 0) output.values[output.count++] = replacementCharacter;
            pendingHigh_ = unit;
            return output;
        }

        if (isLowSurrogate(unit)) {
            if (pendingHigh_ == 0) {
                output.values[output.count++] = replacementCharacter;
            } else {
                const auto high = static_cast<std::uint32_t>(pendingHigh_ - 0xD800);
                const auto low = static_cast<std::uint32_t>(unit - 0xDC00);
                output.values[output.count++] = static_cast<char32_t>(0x10000 + (high << 10) + low);
                pendingHigh_ = 0;
            }
            return output;
        }

        if (pendingHigh_ != 0) {
            output.values[output.count++] = replacementCharacter;
            pendingHigh_ = 0;
        }
        output.values[output.count++] = static_cast<char32_t>(unit);
        return output;
    }

    Utf16Output flush() noexcept {
        Utf16Output output;
        if (pendingHigh_ != 0) {
            output.values[output.count++] = replacementCharacter;
            pendingHigh_ = 0;
        }
        return output;
    }

private:
    static constexpr char32_t replacementCharacter = 0xFFFD;

    static constexpr bool isHighSurrogate(char16_t unit) noexcept {
        return unit >= 0xD800 && unit <= 0xDBFF;
    }

    static constexpr bool isLowSurrogate(char16_t unit) noexcept {
        return unit >= 0xDC00 && unit <= 0xDFFF;
    }

    char16_t pendingHigh_{};
};

} // namespace runtime_editor::detail
