// Senaryo 6d için LD_PRELOAD kitaplığı: sorunlu bir tahtayı taklit eder. Alıcının kendisi test kodu içermez.
//   STUCK_CLOSE_MS   video boru hattının kapanması bu kadar sürer (takılan ekran sürücüsü)
//   STUCK_TOUCH_FILE bu dosya oluşunca pencereye bir dokunuş gönderilir; içeriği "x y"
#include <QFile>
#include <QGuiApplication>
#include <QPointingDevice>
#include <QTimer>
#include <QWindow>
#include <QtTest/QtTest>

#include <dlfcn.h>
#include <gst/gst.h>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <thread>

extern "C" GstStateChangeReturn gst_element_set_state(GstElement* element, GstState state) {
    static const auto real =
        reinterpret_cast<GstStateChangeReturn (*)(GstElement*, GstState)>(dlsym(RTLD_NEXT, "gst_element_set_state"));
    const char* ms = std::getenv("STUCK_CLOSE_MS");
    if (ms && state == GST_STATE_NULL && g_str_has_prefix(GST_OBJECT_NAME(element), "yansit-video")) {
        std::fputs("stuck_board: kapanış takıldı\n", stderr);
        std::this_thread::sleep_for(std::chrono::milliseconds(std::atoi(ms)));
    }
    return real(element, state);
}

static void watchForTouch() {
    const QString path = qEnvironmentVariable("STUCK_TOUCH_FILE");
    if (path.isEmpty() || !qobject_cast<QGuiApplication*>(qApp))
        return;
    auto* timer = new QTimer(qApp);
    QObject::connect(timer, &QTimer::timeout, qApp, [path] {
        QFile file(path);
        if (!file.open(QIODevice::ReadOnly))
            return;
        const QList<QByteArray> at = file.readAll().trimmed().split(' ');
        file.remove();
        static QPointingDevice* device = QTest::createTouchDevice();
        QWindow* window = QGuiApplication::topLevelWindows().value(0);
        const QPoint point(at.value(0).toInt(), at.value(1).toInt());
        QTest::touchEvent(window, device).press(0, point, window);
        QTest::touchEvent(window, device).release(0, point, window);
        std::fputs("stuck_board: dokunuş işlendi\n", stderr);
    });
    timer->start(100);
}
Q_COREAPP_STARTUP_FUNCTION(watchForTouch)
