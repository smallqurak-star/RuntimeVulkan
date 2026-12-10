#pragma once
#include "runtime/world.hpp"
#include <cstdint>
#include <string_view>

namespace runtime { std::uint64_t stableStringId(std::string_view value) noexcept; }
