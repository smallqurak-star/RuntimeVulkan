#pragma once
#include "runtime/math.hpp"
#include "runtime/world.hpp"
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>
namespace runtime {
enum class LogLevel:std::uint8_t { Trace,Info,Warning,Error };
struct LogEntry { std::uint64_t sequence{};LogLevel level{};std::string category;std::string message; };
class DiagnosticLog {
    std::vector<LogEntry> entries_;std::uint64_t sequence_{};std::size_t capacity_;
public:
    explicit DiagnosticLog(std::size_t capacity=256):capacity_(capacity){}
    void write(LogLevel level,std::string_view category,std::string message);
    const std::vector<LogEntry>& entries() const noexcept{return entries_;}
    std::size_t errors()const noexcept;
};
struct RuntimeStats { float framesPerSecond{};float frameMilliseconds{};std::size_t entityCount{};std::size_t assetCount{};std::uint64_t physicsSteps{};std::uint64_t collisionCount{}; };
} // namespace runtime
