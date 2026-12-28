#pragma once

#include "net/MdnsBackend.h"
#include "protocol/Bytes.h"

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <thread>
#include <vector>

namespace yansit::net {

inline constexpr const char* kMdnsServiceType = "_yansit._tcp";

/// PROTOCOL.md §8: `v=1`, `name=<ad>`, `fp=<parmak izinin ilk 16 baytı, base64url>`, isteğe bağlı `ip=<ipv4,...>`.
std::vector<std::string> mdnsTxt(const std::string& name, const protocol::Key32& fingerprint,
                                 const std::vector<std::string>& hosts = {});

/// DNS-SD örnek adı en fazla 63 bayt; UTF-8 karakter ortasından kesilmez.
std::string mdnsInstanceName(const std::string& name);

/// Sertifika parmak izinin ilk 2 baytından 4 haneli kalıcı büyük-harf hex kimlik (örn. "A4F2").
/// mDNS TXT `fp=` ilk 16 baytı taşıdığından keşif, eşleşme ve bekleme ekranında birebir aynıdır.
std::string shortBoardId(const protocol::Key32& fingerprint);

/// ETAP/Pardus imajlarındaki genel varsayılan makine adları mı? (örn. "etap", "pardus", "localhost").
bool isGenericHostName(const std::string& hostName);

/// Özel ad girilmemişse genel makine adlarını parmak izi sonekiyle benzersizleştirir (örn. "etap-A4F2").
std::string defaultBoardName(const std::string& hostName, const protocol::Key32& fingerprint);

/**
 * `_yansit._tcp` hizmetini yayınlar (yalnız bulma kolaylığı; kimlik doğrulama yine PIN/eşleştirmedir). Linux'ta Avahi
 * (`MdnsAvahi.cpp`): daemon yoksa sessizce bekler, ad çakışmasında önerilen alternatif adı kullanır. Windows'ta
 * `DnsServiceRegister` (`MdnsWindows.cpp`). Yayın başarısız olsa da QR akışı etkilenmez.
 *
 * No call here waits for the system service: one that does not answer (Avahi's calls wait up to 25 s each for D-Bus)
 * must not freeze the window. That happened when the tablet's hotspot went away and the board's address with it.
 */
class MdnsPublisher {
public:
    using BackendFactory = std::function<std::unique_ptr<MdnsBackend>()>;

    MdnsPublisher();
    explicit MdnsPublisher(BackendFactory factory);
    ~MdnsPublisher();
    MdnsPublisher(const MdnsPublisher&) = delete;
    MdnsPublisher& operator=(const MdnsPublisher&) = delete;

    /// Yayını başlatır veya içeriğini günceller (ad/port/parmak izi/IP listesi değişince).
    void publish(const std::string& name, std::uint16_t port, const protocol::Key32& fingerprint,
                 const std::vector<std::string>& hosts = {});
    /// Withdraws the record. Returns after a second at the latest.
    void stop();

private:
    struct Worker;
    BackendFactory m_factory;
    std::shared_ptr<Worker> m_worker;
    std::thread m_thread;
};

} // namespace yansit::net
