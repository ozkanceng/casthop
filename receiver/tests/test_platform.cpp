#ifndef _WIN32

#include "app/Platform.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QTemporaryDir>

#include <gtest/gtest.h>

#include <arpa/inet.h>
#include <csignal>
#include <netinet/in.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <unistd.h>

namespace {

/// A process of this test program that listens on a port, like a copy of CastHop left running by an update.
struct Listener {
    pid_t pid = -1;
    std::uint16_t port = 0;

    explicit Listener(bool answersSigterm) {
        const int fd = ::socket(AF_INET, SOCK_STREAM, 0);
        sockaddr_in a{};
        a.sin_family = AF_INET;
        a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        socklen_t size = sizeof(a);
        EXPECT_EQ(::bind(fd, reinterpret_cast<sockaddr*>(&a), size), 0);
        EXPECT_EQ(::listen(fd, 1), 0);
        EXPECT_EQ(::getsockname(fd, reinterpret_cast<sockaddr*>(&a), &size), 0);
        port = ntohs(a.sin_port);
        std::signal(SIGTERM, answersSigterm ? SIG_DFL : SIG_IGN); // inherited, so there is no moment without it
        pid = ::fork();
        if (pid == 0)
            for (;;)
                ::pause();
        std::signal(SIGTERM, SIG_DFL);
        ::close(fd);
    }
    ~Listener() {
        ::kill(pid, SIGKILL);
        ::waitpid(pid, nullptr, 0);
    }
    bool running() const { return ::waitpid(pid, nullptr, WNOHANG) == 0; }
};

bool canListen(std::uint16_t port) {
    const int fd = ::socket(AF_INET, SOCK_STREAM, 0);
    sockaddr_in a{};
    a.sin_family = AF_INET;
    a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    a.sin_port = htons(port);
    const bool ok = ::bind(fd, reinterpret_cast<sockaddr*>(&a), sizeof(a)) == 0 && ::listen(fd, 1) == 0;
    ::close(fd);
    return ok;
}

QStringList thisProgram() { return {QFileInfo(QFile::symLinkTarget(QStringLiteral("/proc/self/exe"))).fileName()}; }

const QString kLegacy = QStringLiteral("io.github.ozkanceng.yansit.receiver.desktop");
const QString kEntry = QStringLiteral("io.github.ozkanceng.casthop.receiver.desktop");

void writeFile(const QString& path, const QByteArray& text) {
    QDir().mkpath(path.left(path.lastIndexOf(QLatin1Char('/'))));
    QFile f(path);
    ASSERT_TRUE(f.open(QIODevice::WriteOnly));
    f.write(text);
}

QByteArray readFile(const QString& path) {
    QFile f(path);
    return f.open(QIODevice::ReadOnly) ? f.readAll() : QByteArray();
}

struct Dirs {
    QTemporaryDir root;
    QString dataHome = root.path() + QStringLiteral("/home/.local/share");
    QString system = root.path() + QStringLiteral("/usr/share");
    QString config = root.path() + QStringLiteral("/home/.config");

    QString legacyMenu() const { return dataHome + QStringLiteral("/applications/") + kLegacy; }
    QString legacyAutostart() const { return config + QStringLiteral("/autostart/") + kLegacy; }
    QString autostart() const { return config + QStringLiteral("/autostart/") + kEntry; }
    bool migrate() const {
        return yansit::platform::migrateLegacyEntries(dataHome, {system}, config, QStringLiteral("/usr/bin/casthop"));
    }
};

} // namespace

TEST(OtherCopy, QuitsWhenAsked) {
    Listener copy(true);
    EXPECT_TRUE(yansit::platform::closeListener(copy.port, thisProgram(), 3000));
    EXPECT_TRUE(canListen(copy.port));
    EXPECT_FALSE(copy.running());
}

TEST(OtherCopy, EndedWhenItNoLongerAnswers) {
    Listener copy(false);
    EXPECT_TRUE(yansit::platform::closeListener(copy.port, thisProgram(), 200));
    EXPECT_TRUE(canListen(copy.port));
    EXPECT_FALSE(copy.running());
}

TEST(OtherCopy, OtherProgramsAndPortsAreLeftAlone) {
    Listener copy(true);
    EXPECT_FALSE(yansit::platform::closeOtherCopy(copy.port)); // the port belongs to a program that is not CastHop
    EXPECT_FALSE(yansit::platform::closeListener(std::uint16_t(copy.port - 1), thisProgram(), 200));
    EXPECT_TRUE(copy.running());
}

TEST(LegacyEntries, OldMenuEntryGoesOnceCastHopIsInstalled) {
    Dirs d;
    writeFile(d.legacyMenu(), "[Desktop Entry]\nName=Yansıt Alıcı\nExec=/home/t/.local/opt/yansit/yansit-receiver\n");
    writeFile(d.system + QStringLiteral("/applications/") + kEntry, "[Desktop Entry]\nName=CastHop\n");
    EXPECT_TRUE(d.migrate());
    EXPECT_FALSE(QFile::exists(d.legacyMenu()));
}

TEST(LegacyEntries, OldMenuEntryStaysWithoutAReplacement) {
    Dirs d;
    writeFile(d.legacyMenu(), "[Desktop Entry]\nName=Yansıt Alıcı\n");
    EXPECT_FALSE(d.migrate());
    EXPECT_TRUE(QFile::exists(d.legacyMenu()));
}

TEST(LegacyEntries, AutostartMovesToTheNewNameAndThisProgram) {
    Dirs d;
    writeFile(d.legacyAutostart(), "[Desktop Entry]\nName=Yansıt Alıcı\nExec=\"/usr/bin/yansit-receiver\"\n");
    EXPECT_TRUE(d.migrate());
    EXPECT_FALSE(QFile::exists(d.legacyAutostart()));
    const QByteArray entry = readFile(d.autostart());
    EXPECT_TRUE(entry.contains("\nName=CastHop\n")) << entry.constData();
    EXPECT_TRUE(entry.contains("\nExec=\"/usr/bin/casthop\"\n")) << entry.constData();
}

TEST(LegacyEntries, AutostartTurnedOffStaysOff) {
    Dirs d;
    writeFile(d.legacyAutostart(), "[Desktop Entry]\nName=Yansıt Alıcı\nX-GNOME-Autostart-enabled=false\n");
    EXPECT_TRUE(d.migrate());
    EXPECT_FALSE(QFile::exists(d.legacyAutostart()));
    EXPECT_FALSE(QFile::exists(d.autostart()));
}

TEST(LegacyEntries, NothingToDo) {
    Dirs d;
    EXPECT_FALSE(d.migrate());
    EXPECT_FALSE(QFile::exists(d.autostart()));
}

#endif
