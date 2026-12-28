#pragma once

#include <QObject>
#include <QTimer>

#include <chrono>
#include <memory>

typedef struct _GstElement GstElement;

namespace yansit::media {

/**
 * Brings a pipeline to GST_STATE_NULL on a thread of its own. That step waits for the streaming threads, the graphics
 * driver and the sound server without any time limit; on the interface thread it froze the window.
 *
 * One pipeline at a time: a successor must wait for `closed`, because both would use the same video item or sound
 * device. A pipeline that does not close within `kPatience` is given up, with the thread that waits for it.
 */
class PipelineCloser : public QObject {
    Q_OBJECT

public:
    static constexpr std::chrono::milliseconds kPatience{3000};

    explicit PipelineCloser(QString what, QObject* parent = nullptr);
    /// Does not wait; see `waitUntil`.
    ~PipelineCloser() override;

    /// Takes over the caller's reference. Must not be called while `busy()`.
    void close(GstElement* pipeline);
    bool busy() const { return m_job != nullptr; }
    /// For the end of the program: waits for the pipeline until `deadline`, then gives it up.
    void waitUntil(std::chrono::steady_clock::time_point deadline);

signals:
    /// `busy()` is false again. `inTime` is false if the pipeline was given up: what it used may stay blocked.
    void closed(bool inTime);

private:
    struct Job;
    void onFinished(const std::shared_ptr<Job>& job);
    void giveUp();

    QString m_what;
    QTimer m_patience;
    std::shared_ptr<Job> m_job;
};

} // namespace yansit::media
