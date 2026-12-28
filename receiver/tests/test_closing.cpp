#include "app/HangWatch.h"
#include "common/Exit.h"
#include "common/GuiStep.h"
#include "media/CallbackLink.h"
#include "media/PipelineCloser.h"

#include <gst/gst.h>
#include <gtest/gtest.h>

#include <QCoreApplication>
#include <QElapsedTimer>
#include <QEventLoop>
#include <QMutex>
#include <QStringList>

#include <atomic>
#include <chrono>
#include <optional>
#include <thread>

using namespace std::chrono_literals;
using yansit::media::PipelineCloser;

namespace {

std::atomic<int> g_closeDelayMs{0};
std::atomic<int> g_closed{0};

/// An element whose driver takes `g_closeDelayMs` to close.
struct SlowBin {
    GstBin parent;
};
struct SlowBinClass {
    GstBinClass parent;
};
G_DEFINE_TYPE(SlowBin, slow_bin, GST_TYPE_BIN)

GstStateChangeReturn slowChangeState(GstElement* e, GstStateChange change) {
    if (change == GST_STATE_CHANGE_READY_TO_NULL) {
        std::this_thread::sleep_for(std::chrono::milliseconds(g_closeDelayMs));
        ++g_closed;
    }
    return GST_ELEMENT_CLASS(slow_bin_parent_class)->change_state(e, change);
}
void slow_bin_class_init(SlowBinClass* klass) { GST_ELEMENT_CLASS(klass)->change_state = slowChangeState; }
void slow_bin_init(SlowBin*) {}

GstElement* readyPipeline(int closeDelayMs) {
    g_closeDelayMs = closeDelayMs;
    g_closed = 0;
    GstElement* pipeline = gst_pipeline_new(nullptr);
    gst_bin_add(GST_BIN(pipeline), GST_ELEMENT(g_object_new(slow_bin_get_type(), nullptr)));
    gst_element_set_state(pipeline, GST_STATE_READY);
    return pipeline;
}

struct Closing : ::testing::Test {
    Closing() { gst_init(nullptr, nullptr); }

    /// Runs the event loop until `done` or the limit.
    template <typename Done>
    bool spin(int limitMs, Done done) {
        QElapsedTimer t;
        t.start();
        while (!done()) {
            if (t.elapsed() > limitMs)
                return false;
            QCoreApplication::processEvents(QEventLoop::AllEvents, 10);
            std::this_thread::sleep_for(1ms);
        }
        return true;
    }

    int argc = 1;
    char name[6] = "tests";
    char* argv[2] = {name, nullptr};
    QCoreApplication app{argc, argv};
};

QMutex logMutex;
QStringList logLines;
void collect(QtMsgType, const QMessageLogContext&, const QString& text) {
    QMutexLocker lock(&logMutex);
    logLines << text;
}

} // namespace

TEST_F(Closing, APipelineClosesInTheBackground) {
    PipelineCloser closer(QStringLiteral("test"));
    std::optional<bool> result;
    QObject::connect(&closer, &PipelineCloser::closed, [&](bool inTime) { result = inTime; });
    QElapsedTimer t;
    GstElement* pipeline = readyPipeline(400);
    t.start();
    closer.close(pipeline);
    EXPECT_LT(t.elapsed(), 200);
    EXPECT_TRUE(closer.busy());
    ASSERT_TRUE(spin(5000, [&] { return result.has_value(); }));
    EXPECT_TRUE(*result);
    EXPECT_FALSE(closer.busy());
    EXPECT_EQ(g_closed, 1);
    EXPECT_EQ(yansit::strayThreads(), 0);
}

TEST_F(Closing, AStuckPipelineIsGivenUp) {
    PipelineCloser closer(QStringLiteral("test"));
    std::optional<bool> result;
    QObject::connect(&closer, &PipelineCloser::closed, [&](bool inTime) { result = inTime; });
    closer.close(readyPipeline(4500));
    ASSERT_TRUE(spin(4400, [&] { return result.has_value(); }));
    EXPECT_FALSE(*result);
    EXPECT_FALSE(closer.busy());
    EXPECT_EQ(yansit::strayThreads(), 1);
    EXPECT_TRUE(spin(5000, [] { return yansit::strayThreads() == 0; }));
}

TEST_F(Closing, TheEndOfTheProgramWaitsOnlyUntilTheDeadline) {
    PipelineCloser closer(QStringLiteral("test"));
    closer.close(readyPipeline(100));
    closer.waitUntil(std::chrono::steady_clock::now() + 5s);
    EXPECT_FALSE(closer.busy());
    EXPECT_EQ(yansit::strayThreads(), 0);

    QElapsedTimer t;
    closer.close(readyPipeline(1500));
    t.start();
    closer.waitUntil(std::chrono::steady_clock::now() + 200ms);
    EXPECT_LT(t.elapsed(), 1000);
    EXPECT_FALSE(closer.busy());
    EXPECT_EQ(yansit::strayThreads(), 1);
    EXPECT_TRUE(spin(5000, [] { return yansit::strayThreads() == 0; }));
}

TEST(CallbackLink, NoCallbackArrivesAfterDetach) {
    int calls = 0;
    const auto link = std::make_shared<yansit::media::CallbackLink<int>>(&calls);
    void* held = link->hold(link);
    const auto call = [&] { link->from(held).with([](int& n) { ++n; }); };
    call();
    link->detach();
    call();
    link->release(held);
    EXPECT_EQ(calls, 1);
}

TEST_F(Closing, AHangingInterfaceIsLoggedWithItsStep) {
    logLines.clear();
    const auto previous = qInstallMessageHandler(collect);
    {
        const yansit::HangWatch watch(200ms);
        spin(300, [] { return false; });
        {
            const yansit::GuiStep step("test adımı");
            std::this_thread::sleep_for(700ms);
        }
        spin(300, [] { return false; });
    }
    qInstallMessageHandler(previous);
    EXPECT_EQ(yansit::GuiStep::current(), nullptr);
    ASSERT_EQ(logLines.size(), 2) << logLines.join(QLatin1Char('|')).toStdString();
    EXPECT_TRUE(logLines[0].contains(QStringLiteral("test adımı")));
    EXPECT_TRUE(logLines[1].contains(QStringLiteral("yeniden yanıt veriyor")));
}

TEST(ExitDeathTest, AHangingProgramEndsInTime) {
    ::testing::FLAGS_gtest_death_test_style = "threadsafe";
    EXPECT_EXIT(
        {
            yansit::exitAtLatest(100ms);
            std::this_thread::sleep_for(30s);
        },
        ::testing::ExitedWithCode(EXIT_FAILURE), "bitmedi");
}
