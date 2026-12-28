// Senaryo 6d ve 6e için LD_PRELOAD kitaplığı: sorunlu bir tahtayı taklit eder. Alıcının kendisi test kodu içermez.
//   STUCK_CLOSE_MS   video boru hattının kapanması bu kadar sürer (takılan ekran sürücüsü)
//   STUCK_TOUCH_FILE bu dosya oluşunca pencereye bir dokunuş gönderilir; içeriği "x y" veya "text <düğme yazısı>"
//   STUCK_AVAHI_MS   Avahi istemcisinin kurulması bu kadar sürer (yanıt vermeyen avahi-daemon)
#include <QFile>
#include <QGuiApplication>
#include <QPointingDevice>
#include <QQuickItem>
#include <QQuickWindow>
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

struct AvahiPoll;
struct AvahiClient;
extern "C" AvahiClient* avahi_client_new(const AvahiPoll* poll, int flags, void* callback, void* userdata, int* error) {
    static const auto real = reinterpret_cast<decltype(&avahi_client_new)>(dlsym(RTLD_NEXT, "avahi_client_new"));
    if (const char* ms = std::getenv("STUCK_AVAHI_MS")) {
        std::fputs("stuck_board: Avahi takıldı\n", stderr);
        std::this_thread::sleep_for(std::chrono::milliseconds(std::atoi(ms)));
    }
    return real(poll, flags, callback, userdata, error);
}

static QQuickItem* visibleItemWithText(QQuickItem* item, const QString& text) {
    if (!item->isVisible())
        return nullptr;
    if (item->property("text").toString() == text)
        return item;
    for (QQuickItem* child : item->childItems()) {
        if (QQuickItem* found = visibleItemWithText(child, text))
            return found;
    }
    return nullptr;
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
        const QByteArray target = file.readAll().trimmed();
        file.remove();
        static QPointingDevice* device = QTest::createTouchDevice();
        QWindow* window = QGuiApplication::topLevelWindows().value(0);
        QPoint point;
        if (target.startsWith("text ")) {
            auto* quick = qobject_cast<QQuickWindow*>(window);
            QQuickItem* item = quick ? visibleItemWithText(quick->contentItem(), QString::fromUtf8(target.mid(5))) : nullptr;
            if (!item) {
                std::fputs("stuck_board: düğme bulunamadı\n", stderr);
                return;
            }
            point = item->mapToScene(QPointF(item->width() / 2, item->height() / 2)).toPoint();
        } else {
            const QList<QByteArray> at = target.split(' ');
            point = QPoint(at.value(0).toInt(), at.value(1).toInt());
        }
        QTest::touchEvent(window, device).press(0, point, window);
        QTest::touchEvent(window, device).release(0, point, window);
        std::fputs("stuck_board: dokunuş işlendi\n", stderr);
    });
    timer->start(100);
}
Q_COREAPP_STARTUP_FUNCTION(watchForTouch)
