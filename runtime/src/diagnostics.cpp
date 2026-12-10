#include "runtime/diagnostics.hpp"
namespace runtime {
void DiagnosticLog::write(LogLevel l,std::string c,std::string m){if(!capacity_)return;if(entries_.size()==capacity_)entries_.pop_front();entries_.push_back({next_++,l,std::move(c),std::move(m)});}
std::size_t DiagnosticLog::errorCount()const noexcept{std::size_t n=0;for(auto&e:entries_)if(e.level==LogLevel::Error)++n;return n;}
}
