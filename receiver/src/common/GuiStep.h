#pragma once

#include <atomic>

namespace yansit {

/// Names what the interface thread is doing, for the log entry `HangWatch` writes when that thread stops answering.
/// Only fixed texts: nothing from a session or a pairing can end up in the log.
class GuiStep {
public:
    explicit GuiStep(const char* name) : m_previous(s_current.exchange(name)) {}
    ~GuiStep() { s_current = m_previous; }
    GuiStep(const GuiStep&) = delete;
    GuiStep& operator=(const GuiStep&) = delete;

    /// Null outside every named step.
    static const char* current() { return s_current.load(); }

private:
    static inline std::atomic<const char*> s_current{nullptr};
    const char* m_previous;
};

} // namespace yansit
