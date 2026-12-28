#include "common/Exit.h"
#include "net/MdnsPublisher.h"
#include "protocol/Qr.h"

#include <gtest/gtest.h>

#include <chrono>
#include <condition_variable>
#include <functional>
#include <memory>
#include <mutex>
#include <thread>

using namespace yansit::net;

TEST(Mdns, TxtRecordCarriesVersionNameAndFingerprintPrefix) {
    yansit::protocol::Key32 fp{};
    for (std::size_t i = 0; i < fp.size(); ++i)
        fp[i] = std::uint8_t(i);
    const auto txt = mdnsTxt("7-A Sınıfı", fp);
    ASSERT_EQ(txt.size(), 4u);
    EXPECT_EQ(txt[0], "v=1");
    EXPECT_EQ(txt[1], "name=7-A Sınıfı");
    // İlk 16 bayt, base64url dolgusuz: 22 karakter.
    EXPECT_EQ(txt[2], "fp=" + yansit::protocol::base64UrlNoPad(yansit::protocol::ByteView(fp.data(), 16)));
    EXPECT_EQ(txt[2].size(), 3u + 22u);
}

TEST(Mdns, InstanceNameIsTruncatedOnCharacterBoundary) {
    EXPECT_EQ(mdnsInstanceName(""), "CastHop");
    EXPECT_EQ(mdnsInstanceName("Tahta"), "Tahta");
    std::string longName(62, 'a');
    longName += "ğ"; // 2 bayt: 62 + 2 = 64 > 63 → "ğ" bölünmeden atılır
    EXPECT_EQ(mdnsInstanceName(longName), std::string(62, 'a'));
}

TEST(Mdns, PublisherWithoutDaemonDoesNotFail) {
    // CI'da avahi-daemon yok: NO_FAIL istemcisi bekler; başlatma/durdurma çökmeden çalışmalı.
    MdnsPublisher p;
    yansit::protocol::Key32 fp{};
    p.publish("Tahta", 47800, fp);
    p.publish("Tahta 2", 47800, fp);
    p.stop();
}

TEST(Mdns, DefaultBoardNameDisambiguatesGenericEtapHostnames) {
    yansit::protocol::Key32 fp{};
    fp[0] = 0xA4;
    fp[1] = 0xF2;
    EXPECT_EQ(shortBoardId(fp), "A4F2");
    EXPECT_TRUE(isGenericHostName("etap"));
    EXPECT_TRUE(isGenericHostName("ETAP"));
    EXPECT_TRUE(isGenericHostName("  pardus  "));
    EXPECT_TRUE(isGenericHostName(""));
    EXPECT_FALSE(isGenericHostName("9B-Matematik"));

    EXPECT_EQ(defaultBoardName("etap", fp), "etap-A4F2");
    EXPECT_EQ(defaultBoardName("pardus", fp), "pardus-A4F2");
    EXPECT_EQ(defaultBoardName("", fp), "CastHop-A4F2");
    EXPECT_EQ(defaultBoardName("Lab-3-Tahta", fp), "Lab-3-Tahta");
}

TEST(Mdns, TxtRecordIncludesOptionalValidIpv4Hints) {
    yansit::protocol::Key32 fp{};
    const auto txt = mdnsTxt("Tahta", fp, {"10.0.1.24", "fe80::1", "192.168.43.10", "invalid", "10.0.1.25", "10.0.1.26", "10.0.1.27"});
    ASSERT_EQ(txt.size(), 5u);
    EXPECT_EQ(txt[4], "ip=10.0.1.24,192.168.43.10,10.0.1.25,10.0.1.26");
}

namespace {

/// A system service whose calls do not return until the test lets them.
struct StuckService {
    std::mutex mutex;
    std::condition_variable changed;
    bool open = false;
    std::vector<std::string> published;

    void release() {
        std::lock_guard lock(mutex);
        open = true;
        changed.notify_all();
    }

    bool waitForRequest() {
        std::unique_lock lock(mutex);
        return changed.wait_for(lock, std::chrono::seconds(5), [this] { return !published.empty(); });
    }

    MdnsPublisher::BackendFactory factory(const std::shared_ptr<StuckService>& self) {
        struct Backend final : MdnsBackend {
            explicit Backend(std::shared_ptr<StuckService> s) : service(std::move(s)) {}
            void publish(const std::string& name, std::uint16_t, const yansit::protocol::Key32&,
                         const std::vector<std::string>&) override {
                std::unique_lock lock(service->mutex);
                service->published.push_back(name);
                service->changed.notify_all();
                service->changed.wait(lock, [this] { return service->open; });
            }
            void stop() override {}
            std::shared_ptr<StuckService> service;
        };
        return [self] { return std::make_unique<Backend>(self); };
    }
};

std::chrono::milliseconds timed(const std::function<void()>& work) {
    const auto start = std::chrono::steady_clock::now();
    work();
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start);
}

} // namespace

TEST(Mdns, AServiceThatDoesNotAnswerHoldsNothingUp) {
    using namespace std::chrono_literals;
    const auto service = std::make_shared<StuckService>();
    const yansit::protocol::Key32 fp{};
    {
        MdnsPublisher p(service->factory(service));
        EXPECT_LT(timed([&] {
                      p.publish("A", 1, fp);
                      p.publish("B", 1, fp);
                      p.publish("C", 1, fp);
                  }),
                  200ms);
        ASSERT_TRUE(service->waitForRequest());
        EXPECT_LT(timed([&] { p.stop(); }), 2000ms);
        EXPECT_EQ(yansit::strayThreads(), 1);
    }
    service->release();
    for (int i = 0; i < 500 && yansit::strayThreads() > 0; ++i)
        std::this_thread::sleep_for(10ms);
    EXPECT_EQ(yansit::strayThreads(), 0);
}

TEST(Mdns, OnlyTheNewestRequestIsPublished) {
    const auto service = std::make_shared<StuckService>();
    const yansit::protocol::Key32 fp{};
    MdnsPublisher p(service->factory(service));
    p.publish("A", 1, fp);
    ASSERT_TRUE(service->waitForRequest());
    p.publish("B", 1, fp);
    p.publish("C", 1, fp);
    service->release();
    std::unique_lock lock(service->mutex);
    EXPECT_TRUE(service->changed.wait_for(lock, std::chrono::seconds(5), [&] { return service->published.size() == 2; }));
    EXPECT_EQ(service->published.back(), "C");
}
