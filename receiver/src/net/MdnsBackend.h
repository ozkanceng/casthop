#pragma once

#include "protocol/Bytes.h"

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace yansit::net {

/// The system's DNS-SD service. Every call may block for a long time (D-Bus, DNS Client), so `MdnsPublisher` makes them
/// all on a thread of its own.
class MdnsBackend {
public:
    virtual ~MdnsBackend() = default;
    virtual void publish(const std::string& name, std::uint16_t port, const protocol::Key32& fingerprint,
                         const std::vector<std::string>& hosts) = 0;
    virtual void stop() = 0;
};

/// Avahi (`MdnsAvahi.cpp`) or Windows (`MdnsWindows.cpp`).
std::unique_ptr<MdnsBackend> makeMdnsBackend();

} // namespace yansit::net
