#include "common/Exit.h"

#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <thread>

namespace yansit {

namespace {

std::atomic<int> g_stray{0};
std::atomic<bool> g_exiting{false};
std::atomic<bool> g_done{false};

} // namespace

void exitAtLatest(std::chrono::milliseconds patience) {
    if (g_exiting.exchange(true))
        return;
    std::thread([patience] {
        std::this_thread::sleep_for(patience);
        if (g_done)
            return;
        std::fputs("kapanış zamanında bitmedi, süreç sonlandırılıyor\n", stderr);
        exitNow(EXIT_FAILURE);
    }).detach();
}

void exitInOrder() { g_done = true; }

void addStrayThread() { ++g_stray; }

void removeStrayThread() { --g_stray; }

int strayThreads() { return g_stray.load(); }

void exitNow(int code) {
    std::fflush(nullptr);
    std::_Exit(code);
}

} // namespace yansit
