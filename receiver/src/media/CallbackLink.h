#pragma once

#include <memory>
#include <mutex>
#include <shared_mutex>
#include <utility>

namespace yansit::media {

/// The way from GStreamer's streaming threads to the object that built the pipeline. After `detach()` no callback
/// reaches it any more, so the pipeline can be closed on another thread and may even outlive the object.
template <typename Owner>
class CallbackLink {
public:
    explicit CallbackLink(Owner* owner) : m_owner(owner) {}

    template <typename Call>
    void with(Call&& call) {
        std::shared_lock lock(m_mutex);
        if (m_owner)
            std::forward<Call>(call)(*m_owner);
    }

    /// Waits for callbacks that are running; they are short and never wait for the interface thread.
    void detach() {
        std::unique_lock lock(m_mutex);
        m_owner = nullptr;
    }

    // User data of a GStreamer callback: a reference of its own, given back by the destroy notification.
    static void* hold(const std::shared_ptr<CallbackLink>& link) { return new std::shared_ptr<CallbackLink>(link); }
    static void release(void* data) { delete static_cast<std::shared_ptr<CallbackLink>*>(data); }
    static CallbackLink& from(void* data) { return **static_cast<std::shared_ptr<CallbackLink>*>(data); }

private:
    std::shared_mutex m_mutex;
    Owner* m_owner;
};

} // namespace yansit::media
