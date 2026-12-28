#include "net/MdnsPublisher.h"

#include "common/Exit.h"

#include <QLoggingCategory>

#include <condition_variable>
#include <mutex>
#include <optional>
#include <thread>
#include <utility>

Q_DECLARE_LOGGING_CATEGORY(lcMdns)

namespace yansit::net {

namespace {

/// How long the program waits at the end for the record to be withdrawn.
constexpr std::chrono::milliseconds kStopPatience{1000};

struct Request {
    std::string name;
    std::uint16_t port = 0;
    protocol::Key32 fingerprint{};
    std::vector<std::string> hosts;
};

} // namespace

/// Shared with the thread, which may outlive the publisher when the system service does not answer.
struct MdnsPublisher::Worker {
    std::mutex mutex;
    std::condition_variable changed;
    std::optional<Request> next; ///< only the newest request counts
    bool stopping = false;
    bool finished = false;
    bool abandoned = false;

    void run(const BackendFactory& factory) {
        {
            const std::unique_ptr<MdnsBackend> backend = factory();
            std::unique_lock lock(mutex);
            while (true) {
                changed.wait(lock, [this] { return stopping || next; });
                if (stopping)
                    break;
                const Request request = *std::exchange(next, std::nullopt);
                lock.unlock();
                backend->publish(request.name, request.port, request.fingerprint, request.hosts);
                lock.lock();
            }
            lock.unlock();
            backend->stop();
        }
        std::lock_guard lock(mutex);
        finished = true;
        if (abandoned)
            removeStrayThread();
        changed.notify_all();
    }
};

MdnsPublisher::MdnsPublisher() : MdnsPublisher(makeMdnsBackend) {}

MdnsPublisher::MdnsPublisher(BackendFactory factory) : m_factory(std::move(factory)) {}

MdnsPublisher::~MdnsPublisher() { stop(); }

void MdnsPublisher::publish(const std::string& name, std::uint16_t port, const protocol::Key32& fingerprint,
                            const std::vector<std::string>& hosts) {
    if (!m_worker) {
        m_worker = std::make_shared<Worker>();
        m_thread = std::thread([worker = m_worker, factory = m_factory] { worker->run(factory); });
    }
    std::lock_guard lock(m_worker->mutex);
    m_worker->next = Request{name, port, fingerprint, hosts};
    m_worker->changed.notify_all();
}

void MdnsPublisher::stop() {
    if (!m_worker)
        return;
    const std::shared_ptr<Worker> worker = std::exchange(m_worker, nullptr);
    {
        std::unique_lock lock(worker->mutex);
        worker->stopping = true;
        worker->changed.notify_all();
        if (!worker->changed.wait_for(lock, kStopPatience, [&] { return worker->finished; })) {
            worker->abandoned = true;
            addStrayThread();
        }
    }
    if (worker->abandoned) {
        qCWarning(lcMdns) << "mDNS hizmeti yanıt vermiyor, kapanması beklenmeyecek";
        m_thread.detach();
    } else {
        m_thread.join();
    }
}

} // namespace yansit::net
