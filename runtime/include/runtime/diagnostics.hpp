#pragma once
#include <cstdint>
#include <deque>
#include <string>
#include <vector>
namespace runtime {
enum class LogLevel:unsigned char { Trace,Info,Warning,Error };
struct Diagnostic { std::uint64_t sequence{};LogLevel level{};std::string category;std::string message; };
class DiagnosticLog {
 std::size_t capacity_;std::uint64_t next_{1};std::deque<Diagnostic> entries_;
public:
 explicit DiagnosticLog(std::size_t capacity=256):capacity_(capacity){}
 void write(LogLevel,std::string category,std::string message);std::size_t errorCount()const noexcept;const std::deque<Diagnostic>& entries()const noexcept{return entries_;}
};
}
