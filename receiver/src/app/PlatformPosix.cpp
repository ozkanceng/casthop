#include "app/Platform.h"

#include "common/Exit.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QLoggingCategory>
#include <QObject>
#include <QSaveFile>
#include <QSocketNotifier>
#include <QStandardPaths>

#include <cerrno>
#include <chrono>
#include <csignal>
#include <filesystem>
#include <optional>
#include <string>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>

Q_LOGGING_CATEGORY(lcPlatform, "yansit.platform")

namespace yansit::platform {

namespace {

int g_signalPipe[2] = {-1, -1};
int g_deadlinePipe[2] = {-1, -1};

void onSignal(int) {
    const char c = 1;
    [[maybe_unused]] auto n = ::write(g_signalPipe[1], &c, 1);
    n = ::write(g_deadlinePipe[1], &c, 1);
}

const QString kLegacyEntry = QStringLiteral("io.github.ozkanceng.yansit.receiver.desktop");

QString entryName() { return QLatin1String(kDesktopId) + QStringLiteral(".desktop"); }

QString autostartFile(const QString& configHome) { return configHome + QStringLiteral("/autostart/") + entryName(); }

QString autostartFile() {
    return autostartFile(QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation));
}

bool writeAutostart(const QString& path, const QString& command) {
    QDir().mkpath(QFileInfo(path).absolutePath());
    QSaveFile f(path);
    if (!f.open(QIODevice::WriteOnly)) {
        qCWarning(lcPlatform) << "otomatik başlatma dosyası yazılamadı:" << path;
        return false;
    }
    f.write("[Desktop Entry]\nType=Application\nName=CastHop\nName[en]=CastHop\n"
            "Icon=io.github.ozkanceng.yansit.receiver\nExec=\"" + command.toUtf8() + "\"\n"
            "X-GNOME-Autostart-enabled=true\nNoDisplay=false\n");
    if (!f.commit()) {
        qCWarning(lcPlatform) << "otomatik başlatma dosyası yazılamadı:" << path;
        return false;
    }
    return true;
}

/// An autostart entry the user turned off in the desktop's startup settings.
bool turnedOff(const QByteArray& entry) {
    for (const QByteArray& line : entry.split('\n')) {
        const QByteArray l = line.trimmed();
        if (l == "Hidden=true" || l == "X-GNOME-Autostart-enabled=false")
            return true;
    }
    return false;
}

/// Inodes of the sockets listening on `port`, as /proc/net names them.
QStringList listeningInodes(std::uint16_t port) {
    QStringList inodes;
    const QByteArray suffix = ':' + QByteArray::number(port, 16).toUpper().rightJustified(4, '0');
    for (const char* table : {"/proc/net/tcp", "/proc/net/tcp6"}) {
        QFile f(QString::fromLatin1(table));
        if (!f.open(QIODevice::ReadOnly))
            continue;
        for (const QByteArray& line : f.readAll().split('\n')) {
            const QList<QByteArray> c = line.simplified().split(' ');
            if (c.size() > 9 && c[1].endsWith(suffix) && c[3] == "0A") // 0A: LISTEN
                inodes << QString::fromLatin1(c[9]);
        }
    }
    return inodes;
}

QString linkTarget(const std::filesystem::path& link) {
    std::error_code ec;
    const auto target = std::filesystem::read_symlink(link, ec);
    return ec ? QString() : QString::fromStdString(target.string());
}

struct ListeningCopy {
    pid_t pid;
    QString inode;
};

/// This user's process that runs one of `programs` and listens on `port`.
std::optional<ListeningCopy> findListener(std::uint16_t port, const QStringList& programs) {
    const QStringList inodes = listeningInodes(port);
    if (inodes.isEmpty())
        return std::nullopt;
    const QStringList processes = QDir(QStringLiteral("/proc")).entryList(QDir::Dirs | QDir::NoDotAndDotDot);
    for (const QString& entry : processes) {
        bool number = false;
        const pid_t pid = entry.toInt(&number);
        if (!number || pid == ::getpid())
            continue;
        const std::filesystem::path dir = std::filesystem::path("/proc") / entry.toStdString();
        struct stat st {};
        if (::stat(dir.c_str(), &st) != 0 || st.st_uid != ::getuid())
            continue;
        // An update leaves "/usr/bin/casthop (deleted)" here.
        QString exe = linkTarget(dir / "exe");
        exe.remove(QStringLiteral(" (deleted)"));
        if (!programs.contains(QFileInfo(exe).fileName()))
            continue;
        std::error_code ec;
        for (auto fd = std::filesystem::directory_iterator(dir / "fd", ec); !ec && fd != std::filesystem::end(fd); fd.increment(ec))
            for (const QString& inode : inodes)
                if (linkTarget(fd->path()) == QStringLiteral("socket:[%1]").arg(inode))
                    return ListeningCopy{pid, inode};
    }
    return std::nullopt;
}

} // namespace

bool closeListener(std::uint16_t port, const QStringList& programs, int patienceMs) {
    const std::optional<ListeningCopy> copy = findListener(port, programs);
    if (!copy)
        return false;
    // The socket is what counts: a dying process loses its program path before its sockets are closed.
    const auto gone = [&](int waitMs) {
        for (int waited = 0; listeningInodes(port).contains(copy->inode); waited += 50) {
            if (waited >= waitMs)
                return false;
            std::this_thread::sleep_for(std::chrono::milliseconds(50));
        }
        return true;
    };
    qCInfo(lcPlatform) << "açık kalan CastHop kopyası kapatılıyor, pid" << copy->pid;
    ::kill(copy->pid, SIGTERM);
    if (gone(patienceMs))
        return true;
    qCWarning(lcPlatform) << "kopya yanıt vermiyor, sonlandırılıyor, pid" << copy->pid;
    ::kill(copy->pid, SIGKILL);
    return gone(2000);
}

bool closeOtherCopy(std::uint16_t port) {
    return closeListener(port, {QStringLiteral("casthop"), QStringLiteral("yansit-receiver")}, 3000);
}

void prepareRuntime() {}

void attachParentConsole() {}

void onQuitRequested(QObject* context, std::function<void()> quit) {
    // SIGINT/SIGTERM through a self-pipe: only async-signal-safe calls run in the handler.
    if (::pipe(g_signalPipe) != 0 || ::pipe(g_deadlinePipe) != 0)
        return;
    // The process also ends when the interface thread hangs and never gets to `quit`.
    std::thread([] {
        char c;
        while (::read(g_deadlinePipe[0], &c, 1) < 0 && errno == EINTR) {
        }
        exitAtLatest(kQuitPatience);
    }).detach();
    auto* notifier = new QSocketNotifier(g_signalPipe[0], QSocketNotifier::Read, context);
    QObject::connect(notifier, &QSocketNotifier::activated, context, [notifier, quit = std::move(quit)] {
        char c;
        [[maybe_unused]] const auto n = ::read(g_signalPipe[0], &c, 1);
        notifier->setEnabled(false);
        quit();
    });
    struct sigaction sa {};
    sa.sa_handler = onSignal;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGINT, &sa, nullptr);
    sigaction(SIGTERM, &sa, nullptr);
}

QString gstPluginFile(const char* plugin) { return QStringLiteral("libgst%1.so").arg(QLatin1String(plugin)); }

QStringList defaultGstPluginDirs() {
    return {QStringLiteral("/usr/lib/x86_64-linux-gnu/gstreamer-1.0"), QStringLiteral("/usr/lib/aarch64-linux-gnu/gstreamer-1.0")};
}

bool autostartEnabled() { return QFile::exists(autostartFile()); }

bool setAutostartEnabled(bool on, const QString& command) {
    const QString path = autostartFile();
    if (!on) {
        if (QFile::remove(path))
            return true;
        qCWarning(lcPlatform) << "otomatik başlatma dosyası silinemedi:" << path;
        return false;
    }
    return writeAutostart(path, command);
}

bool migrateLegacyEntries(const QString& dataHome, const QStringList& dataDirs, const QString& configHome,
                          const QString& command) {
    bool changed = false;
    const QString legacyMenu = dataHome + QStringLiteral("/applications/") + kLegacyEntry;
    if (QFile::exists(legacyMenu)) {
        // Without a CastHop entry, the old one is the only way to start the program from the menu.
        bool replaced = QFile::exists(dataHome + QStringLiteral("/applications/") + entryName());
        for (const QString& dir : dataDirs)
            replaced = replaced || QFile::exists(dir + QStringLiteral("/applications/") + entryName());
        if (replaced && QFile::remove(legacyMenu)) {
            qCInfo(lcPlatform) << "eski menü kaydı kaldırıldı:" << legacyMenu;
            changed = true;
        }
    }
    const QString legacyAutostart = configHome + QStringLiteral("/autostart/") + kLegacyEntry;
    QFile old(legacyAutostart);
    if (old.open(QIODevice::ReadOnly)) {
        const bool on = !turnedOff(old.readAll());
        old.close();
        if ((!on || writeAutostart(autostartFile(configHome), command)) && QFile::remove(legacyAutostart)) {
            qCInfo(lcPlatform) << "eski otomatik başlatma kaydı taşındı:" << legacyAutostart;
            changed = true;
        }
    }
    return changed;
}

void migrateLegacyEntries(const QString& command) {
    const QString dataHome = QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation);
    QStringList dataDirs = QStandardPaths::standardLocations(QStandardPaths::GenericDataLocation);
    dataDirs.removeAll(dataHome);
    migrateLegacyEntries(dataHome, dataDirs, QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation),
                         command);
}

} // namespace yansit::platform
