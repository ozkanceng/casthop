#pragma once

#include "media/AudioPipeline.h"
#include "media/VideoPipeline.h"
#include "net/Identity.h"
#include "session/PairingManager.h"
#include "session/SessionManager.h"

#include <QHash>
#include <QObject>
#include <QPointer>
#include <QString>
#include <QStringList>
#include <QTimer>
#include <QVariantMap>

#include <chrono>
#include <memory>
#include <optional>

class QSslSocket;

namespace yansit {

namespace net {
class Connection;
class Server;
} // namespace net

class NetInfo;
namespace net {
class MdnsPublisher;
}

/**
 * Alıcının çekirdeği: TLS sunucusu, bağlantılar, oturum durum makinesi ve video boru hattını
 * birbirine bağlar. Arayüzden bağımsızdır (başsız modda da çalışır); QML özellikleri bilgi amaçlıdır.
 */
class ReceiverService : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString stateName READ stateName NOTIFY stateChanged)
    Q_PROPERTY(QString receiverName READ receiverName NOTIFY receiverNameChanged)
    Q_PROPERTY(QString shortId READ shortId NOTIFY receiverNameChanged)
    Q_PROPERTY(int videoWidth READ videoWidth NOTIFY videoSizeChanged)
    Q_PROPERTY(int videoHeight READ videoHeight NOTIFY videoSizeChanged)
    /// The picture came turned 90° clockwise (FrameFlags::Rotated); the view turns it back.
    Q_PROPERTY(bool videoRotated READ videoRotated NOTIFY videoRotatedChanged)
    Q_PROPERTY(QVariantList trustedSenders READ trustedSenders NOTIFY trustedChanged)
    Q_PROPERTY(int port READ port CONSTANT)
    Q_PROPERTY(QString qrUri READ qrUri NOTIFY credentialsChanged)
    Q_PROPERTY(QString qrImageSource READ qrImageSource NOTIFY credentialsChanged)
    Q_PROPERTY(QString pin READ pin NOTIFY credentialsChanged)
    Q_PROPERTY(QStringList addresses READ addresses NOTIFY credentialsChanged)
    Q_PROPERTY(QString senderName READ senderName NOTIFY stateChanged)
    /// While reconnecting: seconds until the session ends and the QR screen returns.
    Q_PROPERTY(int reconnectSecondsLeft READ reconnectSecondsLeft NOTIFY reconnectSecondsLeftChanged)
    Q_PROPERTY(QString pendingSenderName READ pendingSenderName NOTIFY pendingChanged)
    Q_PROPERTY(int pendingTimeoutMs READ pendingTimeoutMs NOTIFY pendingChanged)
    Q_PROPERTY(QString renderer READ renderer NOTIFY rendererChanged)
    Q_PROPERTY(QString errorMessage READ errorMessage NOTIFY errorChanged)
    Q_PROPERTY(QVariantMap stats READ stats NOTIFY statsChanged)

public:
    enum class State { Starting, Waiting, Connecting, Streaming, Paused, Reconnecting, Failed };

    struct Options {
        QString name;
        /// True when name was explicitly configured via CLI or Settings (skip automatic suffix).
        bool customName = false;
        quint16 port = 47800;
        /// Kalıcı veriler (TLS kimliği, eşleştirmeler).
        QString dataDir;
        media::VideoPipeline::SinkMode sinkMode = media::VideoPipeline::SinkMode::Gl;
        std::chrono::milliseconds approvalTimeout{std::chrono::seconds(20)};
        /// Boş değilse QR'daki adresler bunlar olur (test/özel ağ).
        QStringList qrHosts;
        /// Boş değilse eşleştirme bilgileri her değişimde bu JSON dosyasına yazılır (otomasyon).
        QString pairingFile;
        /// Boş değilse her oturum sonunda istatistik satırı (JSON Lines) eklenir.
        QString statsFile;
        std::uint16_t displayWidth = 1920;
        std::uint16_t displayHeight = 1080;
        std::uint8_t displayRefresh = 60;
        /// The port is taken by an older copy of this program (left running by an update): close it and take over.
        bool replaceOtherCopy = false;
        /** Göndericinin sesini tahtadan çal (PROTOCOL.md WELCOME audio_enabled). */
        bool audio = true;
    };

    explicit ReceiverService(Options options, QObject* parent = nullptr);
    ~ReceiverService() override;

    /// Kimliği yükler ve dinlemeye başlar. Başarısızsa errorMessage dolar.
    bool start();
    /// Etkin oturuma BYE(RECEIVER_CLOSING) gönderir ve bağlantıları kapatır. Returns after about a second at the latest.
    void shutdown();

    State state() const { return m_state; }
    QString stateName() const;
    QString receiverName() const { return m_options.name; }
    QString shortId() const;
    int port() const { return m_options.port; }
    QString qrUri() const { return m_qrUri; }
    /// QrImageProvider kaynağı; QR yoksa boş.
    QString qrImageSource() const;
    QString pin() const;
    QStringList addresses() const { return m_addresses; }
    QString senderName() const;
    int reconnectSecondsLeft() const { return m_reconnectSecondsLeft; }
    QString pendingSenderName() const;
    int pendingTimeoutMs() const { return int(m_options.approvalTimeout.count()); }
    /// "gl", "cpu" or "" when headless.
    QString renderer() const;
    QString errorMessage() const { return m_error; }
    QVariantMap stats() const { return m_statsMap; }
    const protocol::Key32& fingerprint() const { return m_identity.fingerprint; }

    media::VideoPipeline* video() const { return m_video; }

    Q_INVOKABLE void setVideoItem(QObject* item);
    /// Leaves GL rendering; the UI swaps its video item and streaming continues.
    void switchToCpuRenderer(const QString& reason);
    Q_INVOKABLE void approvePending();
    Q_INVOKABLE void denyPending();
    Q_INVOKABLE void stopSession();
    /// Ad değişince QR, mDNS ve yeni oturumların WELCOME'u güncellenir.
    Q_INVOKABLE void setReceiverName(const QString& name);
    /// Yeni oturumlarda geçerli olur.
    Q_INVOKABLE void setAudioEnabled(bool on);
    /// Eşleştirilmiş tableti unutur (bir dahaki bağlantıda QR/PIN gerekir).
    Q_INVOKABLE void forgetSender(const QString& keyIdHex);

    int videoWidth() const { return m_videoWidth; }
    int videoHeight() const { return m_videoHeight; }
    bool videoRotated() const { return m_videoRotated; }
    /// Her öğe: {keyId, name}.
    QVariantList trustedSenders() const;

signals:
    void stateChanged();
    void rendererChanged();
    void reconnectSecondsLeftChanged();
    /// The video item can no longer be used; the view creates a new one.
    void videoItemStuck();
    void credentialsChanged();
    void pendingChanged();
    void errorChanged();
    void statsChanged();
    void receiverNameChanged();
    void videoSizeChanged();
    void videoRotatedChanged();
    void trustedChanged();

private:
    media::AudioPipeline::SinkMode audioSinkMode() const;
    void accept(QSslSocket* socket);
    void onControl(net::Connection& c, protocol::ControlMessage msg, std::uint64_t recvUs);
    void onFirstMessage(net::Connection& c, protocol::ControlMessage&& msg);
    void onSessionMessage(net::Connection& c, protocol::ControlMessage&& msg, std::uint64_t recvUs);
    void onMedia(net::Connection& c, const protocol::FrameHeader& header, protocol::Bytes&& payload,
                 std::uint64_t recvUs);
    void onClosed(net::Connection& c);
    void apply(session::Actions actions);
    void refreshState();
    void tick();
    void sendReport();
    void sendToControl(const protocol::ControlMessage& msg);
    void updateCredentials();
    void writePairingFile();
    void finishSessionStats();
    void loadTrusted();
    void saveTrusted();
    void setError(const QString& message);
    session::ReceiverInfo receiverInfo() const;

    Options m_options;
    net::Identity m_identity;
    std::unique_ptr<session::PairingManager> m_pairing;
    std::unique_ptr<session::SessionManager> m_sessions;
    net::Server* m_server = nullptr;
    NetInfo* m_net = nullptr;
    std::unique_ptr<net::MdnsPublisher> m_mdns;
    media::VideoPipeline* m_video = nullptr;
    media::AudioPipeline* m_audio = nullptr;
    QHash<session::ConnId, QPointer<net::Connection>> m_conns;
    session::ConnId m_nextId = 0;
    QTimer m_tickTimer;
    QTimer m_reportTimer;

    State m_state = State::Starting;
    int m_reconnectSecondsLeft = 0;
    QString m_error;
    QString m_qrUri;
    QStringList m_addresses;
    QVariantMap m_statsMap;
    bool m_hadPending = false;
    bool m_mdnsPublished = false;

    // Etkin oturumun izlenen bilgileri.
    std::optional<protocol::Id16> m_sessionId;
    std::uint64_t m_sessionStartUs = 0;
    std::optional<std::uint64_t> m_firstFrameUs;
    bool m_paused = false;
    std::uint64_t m_lastReportUs = 0;
    std::uint64_t m_sessionC2dSumUs = 0;
    std::uint64_t m_sessionC2dCount = 0;
    std::uint64_t m_sessionAudioLatencySumUs = 0;
    std::uint64_t m_sessionAudioLatencyCount = 0;
    std::uint32_t m_senderBitrate = 0;
    std::uint16_t m_senderFpsX100 = 0;
    int m_videoWidth = 0;
    int m_videoHeight = 0;
    bool m_videoRotated = false;
};

} // namespace yansit
