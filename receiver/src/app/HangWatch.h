#pragma once

#include <QObject>
#include <QTimer>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <mutex>
#include <thread>

namespace yansit {

/// Watches the interface thread from another one and logs when it stops answering, with the step it is in (`GuiStep`).
/// A frozen window leaves no other trace on the board.
class HangWatch : public QObject {
    Q_OBJECT

public:
    explicit HangWatch(std::chrono::milliseconds limit = std::chrono::seconds(2), QObject* parent = nullptr);
    ~HangWatch() override;

private:
    void watch();

    const std::chrono::milliseconds m_limit;
    QTimer m_beat;
    std::atomic<std::chrono::steady_clock::rep> m_lastBeat;
    std::mutex m_mutex;
    std::condition_variable m_stop;
    bool m_stopping = false;
    std::thread m_thread;
};

} // namespace yansit
