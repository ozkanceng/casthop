#include "media/PipelineCloser.h"

#include "common/Exit.h"

#include <gst/gst.h>

#include <QLoggingCategory>

#include <condition_variable>
#include <mutex>
#include <thread>
#include <utility>

Q_LOGGING_CATEGORY(lcCloser, "yansit.media")

namespace yansit::media {

/// Shared with the thread, which may outlive the closer.
struct PipelineCloser::Job {
    std::mutex mutex;
    std::condition_variable changed;
    PipelineCloser* owner = nullptr; ///< null once given up
    bool finished = false;
};

PipelineCloser::PipelineCloser(QString what, QObject* parent) : QObject(parent), m_what(std::move(what)) {
    m_patience.setSingleShot(true);
    m_patience.setInterval(kPatience);
    connect(&m_patience, &QTimer::timeout, this, [this] {
        giveUp();
        emit closed(false);
    });
}

PipelineCloser::~PipelineCloser() { giveUp(); }

void PipelineCloser::close(GstElement* pipeline) {
    Q_ASSERT(!m_job);
    m_job = std::make_shared<Job>();
    m_job->owner = this;
    m_patience.start();
    std::thread([job = m_job, pipeline] {
        gst_element_set_state(pipeline, GST_STATE_NULL);
        gst_object_unref(pipeline);
        std::lock_guard lock(job->mutex);
        job->finished = true;
        job->changed.notify_all();
        if (PipelineCloser* owner = job->owner)
            QMetaObject::invokeMethod(owner, [owner, job] { owner->onFinished(job); }, Qt::QueuedConnection);
        else
            removeStrayThread();
    }).detach();
}

void PipelineCloser::onFinished(const std::shared_ptr<Job>& job) {
    if (job != m_job)
        return; // waitUntil() has seen it already
    m_patience.stop();
    m_job.reset();
    emit closed(true);
}

void PipelineCloser::waitUntil(std::chrono::steady_clock::time_point deadline) {
    if (!m_job)
        return;
    {
        std::unique_lock lock(m_job->mutex);
        if (m_job->changed.wait_until(lock, deadline, [this] { return m_job->finished; })) {
            lock.unlock();
            m_patience.stop();
            m_job.reset();
            return;
        }
    }
    giveUp();
}

void PipelineCloser::giveUp() {
    m_patience.stop();
    if (!m_job)
        return;
    const std::shared_ptr<Job> job = std::exchange(m_job, nullptr);
    std::lock_guard lock(job->mutex);
    job->owner = nullptr;
    if (job->finished)
        return;
    addStrayThread();
    qCWarning(lcCloser).noquote() << m_what << "zamanında kapanmadı, beklenmeyecek";
}

} // namespace yansit::media
