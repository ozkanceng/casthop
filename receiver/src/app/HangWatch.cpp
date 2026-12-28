#include "app/HangWatch.h"

#include "common/GuiStep.h"

#include <QLoggingCategory>

Q_LOGGING_CATEGORY(lcHang, "yansit.hang")

namespace yansit {

namespace {

using Clock = std::chrono::steady_clock;

std::chrono::milliseconds since(Clock::rep beat) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - Clock::time_point(Clock::duration(beat)));
}

} // namespace

HangWatch::HangWatch(std::chrono::milliseconds limit, QObject* parent)
    : QObject(parent), m_limit(limit), m_lastBeat(Clock::now().time_since_epoch().count()) {
    m_beat.setInterval(m_limit / 8);
    connect(&m_beat, &QTimer::timeout, this, [this] { m_lastBeat = Clock::now().time_since_epoch().count(); });
    m_beat.start();
    m_thread = std::thread([this] { watch(); });
}

HangWatch::~HangWatch() {
    {
        std::lock_guard lock(m_mutex);
        m_stopping = true;
    }
    m_stop.notify_all();
    m_thread.join();
}

void HangWatch::watch() {
    Clock::rep hangingSince = 0;
    std::unique_lock lock(m_mutex);
    while (!m_stop.wait_for(lock, m_limit / 4, [this] { return m_stopping; })) {
        const Clock::rep beat = m_lastBeat;
        if (hangingSince != 0 && beat != hangingSince) {
            const auto length = std::chrono::duration_cast<std::chrono::milliseconds>(Clock::duration(beat - hangingSince));
            qCWarning(lcHang) << "arayüz yeniden yanıt veriyor," << qint64(length.count()) << "ms sürdü";
            hangingSince = 0;
        }
        if (hangingSince == 0 && since(beat) >= m_limit) {
            const char* step = GuiStep::current();
            qCWarning(lcHang) << "arayüz" << qint64(m_limit.count()) << "ms'dir yanıt vermiyor, adım:"
                              << (step ? step : "bilinmiyor (çizim veya olay işleme)");
            hangingSince = beat;
        }
    }
}

} // namespace yansit
