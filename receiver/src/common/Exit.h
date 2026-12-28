#pragma once

#include <chrono>

/// The program must always be able to end. Closing a driver or asking a system service can hang, and a window that
/// cannot be closed leaves a board that only a forced quit or a restart gets out of.
namespace yansit {

/// Ends the process after `patience`, whatever still runs then. Returns at once; only the first call counts.
void exitAtLatest(std::chrono::milliseconds patience);
/// The program has closed down in order: only returning from main() is left.
void exitInOrder();

/// A thread its owner stopped waiting for, because a call in it does not return.
void addStrayThread();
void removeStrayThread();
/// While there are any, the process must end without the usual cleanup: that would wait for them, or free what they use.
int strayThreads();

/// Ends the process at once, without cleanup.
[[noreturn]] void exitNow(int code);

} // namespace yansit
