import CastHopProtocol
import XCTest
@testable import CastHopSender

final class SharedStateTests: XCTestCase {
    private func store() -> SharedStore {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        return SharedStore(directory: dir)
    }

    private func receiver(_ tag: UInt8, usedAt: Int64) -> RememberedReceiver {
        RememberedReceiver(name: "r\(tag)", hosts: ["192.168.1.\(tag)"], port: 47800, fingerprint: Data(repeating: tag, count: 32),
                           keyId: Data(repeating: 1, count: 16), pairKey: Data(repeating: 2, count: 32), lastUsedMs: usedAt)
    }

    func testDeviceIdIsStable() {
        let s = store()
        let first = s.deviceId
        XCTAssertEqual(first.count, ControlCodec.idSize)
        XCTAssertEqual(s.deviceId, first)
    }

    func testReceiversAreLatestFirstAndReplaced() {
        let s = store()
        s.save(receiver(1, usedAt: 10))
        s.save(receiver(2, usedAt: 20))
        XCTAssertEqual(s.receivers().map(\.name), ["r2", "r1"])
        var renamed = receiver(1, usedAt: 30)
        renamed.name = "new"
        s.save(renamed)
        XCTAssertEqual(s.receivers().map(\.name), ["new", "r2"])
        s.touch(fingerprint: receiver(2, usedAt: 0).fingerprint, nowMs: 40)
        XCTAssertEqual(s.receivers().map(\.name), ["r2", "new"])
    }

    func testListIsBounded() {
        let s = store()
        for i in 1...25 { s.save(receiver(UInt8(i), usedAt: Int64(i))) }
        XCTAssertEqual(s.receivers().count, 20)
        XCTAssertEqual(s.receivers().first?.name, "r25")
    }

    func testRemovingTheSelectedReceiverClearsTheSelection() {
        let s = store()
        let r = receiver(1, usedAt: 1)
        s.save(r)
        s.selectedFingerprint = r.fingerprint
        XCTAssertEqual(s.selectedReceiver, r)
        s.remove(fingerprint: r.fingerprint)
        XCTAssertNil(s.selectedFingerprint)
        XCTAssertNil(s.selectedReceiver)
    }

    func testPresetIsRememberedPerReceiver() {
        let s = store()
        let r = receiver(1, usedAt: 1)
        XCTAssertNil(s.preset(fingerprint: r.fingerprint))
        s.savePreset(.weakNetwork, fingerprint: r.fingerprint)
        XCTAssertNil(s.preset(fingerprint: r.fingerprint), "an unknown receiver keeps no entry")
        s.save(r)
        s.savePreset(.weakNetwork, fingerprint: r.fingerprint)
        XCTAssertEqual(s.preset(fingerprint: r.fingerprint), .weakNetwork)
        XCTAssertNil(s.preset(fingerprint: receiver(2, usedAt: 2).fingerprint))
        s.savePreset(nil, fingerprint: r.fingerprint)
        XCTAssertNil(s.preset(fingerprint: r.fingerprint))
        s.savePreset(.balanced, fingerprint: r.fingerprint)
        s.remove(fingerprint: r.fingerprint)
        s.save(r)
        XCTAssertNil(s.preset(fingerprint: r.fingerprint), "removing a receiver forgets its preset")
    }

    func testASessionStartsWhereTheNetworkLastSettled() {
        XCTAssertEqual(Preset.start(chosen: .best, remembered: nil), .best)
        XCTAssertEqual(Preset.start(chosen: .best, remembered: .weakNetwork), .weakNetwork)
        XCTAssertEqual(Preset.start(chosen: .balanced, remembered: .best), .balanced)
        XCTAssertEqual(Preset.start(chosen: .weakNetwork, remembered: .balanced), .weakNetwork)
        // The last resort is for one lesson, not for the next; only the teacher's own choice starts there.
        XCTAssertEqual(Preset.start(chosen: .best, remembered: .ultraLow), .weakNetwork)
        XCTAssertEqual(Preset.start(chosen: .ultraLow, remembered: nil), .ultraLow)
    }

    func testQualityIsBalancedUntilChosen() {
        XCTAssertEqual(SenderSettings().preset, .balanced)
        XCTAssertEqual(store().settings.preset, .balanced)
    }

    func testSoundIsOffUntilTurnedOn() {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        XCTAssertFalse(SenderSettings().audioEnabled)
        XCTAssertFalse(SharedStore(directory: dir).settings.audioEnabled)
    }

    func testSettingsAndStatusSurviveAReload() {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        let first = SharedStore(directory: dir)
        var settings = SenderSettings()
        settings.preset = .weakNetwork
        settings.overrides = StreamOverrides(longSide: 1280, fps: 30, maxBitrateBps: 8_000_000)
        first.settings = settings
        var status = BroadcastStatus()
        status.phase = .ended
        status.failure = .takenOver
        first.status = status

        let second = SharedStore(directory: dir)
        XCTAssertEqual(second.settings, settings)
        XCTAssertEqual(second.status, status)
    }

    func testRejectReasons() {
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.authFailed), .authFailed)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.sessionUnknown), .authFailed)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.busyDenied), .busyDenied)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.busyTimeout), .busyTimeout)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.rateLimited), .rateLimited)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.lockedOut), .lockedOut)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.versionUnsupported), .incompatible)
        XCTAssertEqual(MirrorFailure.from(rejectReason: RejectReason.malformed), .incompatible)
        XCTAssertEqual(MirrorFailure.from(rejectReason: 200), .internalError)
    }

    func testSessionEnds() {
        XCTAssertNil(MirrorFailure.from(end: .local(byeReason: ByeReason.userStop)))
        XCTAssertEqual(MirrorFailure.from(end: .local(byeReason: ByeReason.projectionStopped)), .broadcastEnded)
        XCTAssertEqual(MirrorFailure.from(end: .remote(byeReason: ByeReason.userStop)), .stoppedByReceiver)
        XCTAssertEqual(MirrorFailure.from(end: .remote(byeReason: ByeReason.takeover)), .takenOver)
        XCTAssertEqual(MirrorFailure.from(end: .remote(byeReason: ByeReason.receiverClosing)), .receiverClosed)
        XCTAssertEqual(MirrorFailure.from(end: .connectionLost(sessionExpired: true)), .connectionLost)
        XCTAssertEqual(MirrorFailure.from(end: .encoderFailed), .encoderFailed)
    }

    func testDarwinNotificationReachesAnObserver() {
        let arrived = expectation(description: "notification")
        let observation = DarwinNotifier.observe(.pause) { arrived.fulfill() }
        DarwinNotifier.post(.pause)
        wait(for: [arrived], timeout: 5)
        withExtendedLifetime(observation) {}
    }

    func testNicknamesFavoritesAndBoardIdentityDisambiguateEtapBoards() {
        let s = store()
        let b1 = RememberedReceiver(name: "etap", hosts: ["192.168.43.102"], port: 47800,
                                    fingerprint: Data([0xA4, 0xF2] + Array(repeating: UInt8(0), count: 30)),
                                    keyId: Data(repeating: 1, count: 16), pairKey: Data(repeating: 2, count: 32), lastUsedMs: 100)
        let b2 = RememberedReceiver(name: "etap", hosts: ["192.168.43.118"], port: 47800,
                                    fingerprint: Data([0x7C, 0x01] + Array(repeating: UInt8(0), count: 30)),
                                    keyId: Data(repeating: 1, count: 16), pairKey: Data(repeating: 2, count: 32), lastUsedMs: 500)
        s.save(b1)
        s.save(b2)
        s.setNickname("9-B Matematik", fingerprint: b1.fingerprint)
        s.setFavorite(true, fingerprint: b1.fingerprint)
        // Re-saving raw connection info must keep nickname & favorite intact.
        s.save(b1)

        let list = s.receivers()
        XCTAssertEqual(list.map(\.shortId), ["A4F2", "7C01"])
        XCTAssertEqual(list.first?.displayName, "9-B Matematik")
        XCTAssertTrue(list.first?.favorite == true)
        XCTAssertEqual(BoardIdentity.subtitle(hosts: b1.hosts, fingerprintOrPrefix: b1.fingerprint, rawName: b1.name,
                                              nickname: list.first?.nickname), "etap · IP .102 · #A4F2")
        XCTAssertEqual(BoardIdentity.subtitle(hosts: b2.hosts, fingerprintOrPrefix: b2.fingerprint, rawName: b2.name),
                       "IP .118 · #7C01")
        XCTAssertEqual(s.recentIps(), ["192.168.43.102", "192.168.43.118"])
        XCTAssertEqual(BoardIdentity.sanitizeOtp("482 917"), "482917")
        XCTAssertEqual(BoardIdentity.sanitizeOtp("Kod: 123-4567"), "123456")
    }

    func testHostMergingKeepsMultipleNetworkAddressesAndPrioritizesWinner() {
        let s = store()
        let b = RememberedReceiver(name: "etap", hosts: ["10.0.1.24", "192.168.1.24"], port: 47800,
                                   fingerprint: Data(repeating: 7, count: 32),
                                   keyId: Data(repeating: 1, count: 16), pairKey: Data(repeating: 2, count: 32), lastUsedMs: 100)
        s.save(b)
        // Switching to mobile hotspot must keep the school Wi-Fi IP as fallback, with hotspot first.
        s.updateHosts(["192.168.43.88"], port: 47800, fingerprint: b.fingerprint, preferredHost: "192.168.43.88")
        XCTAssertEqual(s.receivers().first?.hosts, ["192.168.43.88", "10.0.1.24", "192.168.1.24"])

        // DiscoveryTxt `ip=` round-trip preserves valid IPv4s and ignores bad entries.
        let txt = DiscoveryTxt.record(name: "etap", fingerprint: b.fingerprint, hosts: ["10.0.1.24", "fe80::1", "192.168.43.88"])
        let parsed = DiscoveryTxt.parse(txt)
        XCTAssertEqual(parsed?.hosts, ["10.0.1.24", "192.168.43.88"])
    }

    func testOnlineBoardsComeFirstAndKeepTheirOrder() {
        func board(_ byte: UInt8, used: Int64, favorite: Bool = false) -> RememberedReceiver {
            RememberedReceiver(name: "etap", hosts: [], port: 47800, fingerprint: Data(repeating: byte, count: 32),
                               keyId: Data(count: 16), pairKey: Data(count: 32), lastUsedMs: used, favorite: favorite)
        }
        let boards = BoardIdentity.sortReceivers([board(3, used: 200), board(2, used: 900), board(1, used: 100, favorite: true)])
        func order(_ online: UInt8...) -> [UInt8] {
            BoardIdentity.onlineFirst(boards, online: Set(online.map { Data(repeating: $0, count: 32) })).map { $0.fingerprint[0] }
        }
        XCTAssertEqual(order(), [1, 2, 3])
        XCTAssertEqual(order(3), [3, 1, 2])
        XCTAssertEqual(order(3, 2), [2, 3, 1])
        XCTAssertEqual(order(9), [1, 2, 3])
    }
}
