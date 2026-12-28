import CastHopProtocol
import CastHopReceiver
@testable import CastHopSender
import CastHopTransport
import Foundation
import Network
import XCTest

/// Live loopback TLS 1.3 end-to-end reliability tests exercising real `ReceiverService` + `ConnectFlow` + `PinnedTLS`.
final class ConnectionReliabilityE2ETests: XCTestCase {
    private func startReceiver(port: UInt16, name: String) throws -> (ReceiverService, ReceiverSnapshot) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("casthop-e2e-\(UUID().uuidString)")
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }

        var options = ReceiverOptions()
        options.name = name
        options.port = port
        options.dataDirectory = dir
        options.qrHosts = ["127.0.0.1"]
        options.headless = true
        options.audio = false

        let service = ReceiverService(options: options)
        let ready = expectation(description: "receiver \(name) waiting")
        var firstSnapshot: ReceiverSnapshot?
        let lock = NSLock()
        service.onChange = { snap in
            lock.lock()
            let done = firstSnapshot != nil
            if !done && snap.state == .waiting && !snap.qrUri.isEmpty {
                firstSnapshot = snap
                lock.unlock()
                ready.fulfill()
            } else {
                lock.unlock()
            }
        }
        service.start()
        wait(for: [ready], timeout: 5)
        addTeardownBlock { service.shutdown() }
        return (service, try XCTUnwrap(firstSnapshot))
    }

    private func freePort() throws -> UInt16 {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        XCTAssertGreaterThanOrEqual(fd, 0)
        defer { close(fd) }
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = 0
        addr.sin_addr = in_addr(s_addr: inet_addr("127.0.0.1"))
        let bindRc = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        XCTAssertEqual(bindRc, 0)
        var bound = sockaddr_in()
        var len = socklen_t(MemoryLayout<sockaddr_in>.size)
        let nameRc = withUnsafeMutablePointer(to: &bound) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { getsockname(fd, $0, &len) }
        }
        XCTAssertEqual(nameRc, 0)
        return UInt16(bigEndian: bound.sin_port)
    }

    private func makeStore() -> SharedStore {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("casthop-store-\(UUID().uuidString)")
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        return SharedStore(directory: dir)
    }

    private func device(_ store: SharedStore) -> DeviceInfo {
        DeviceInfo(name: "Test-iPad", deviceId: store.deviceId, appVersion: "0.4.2", videoCodecs: [Codec.h264],
                   audioCodecs: nil, maxWidth: 1920, maxHeight: 1080, maxFps: 60)
    }

    func testQrPairSpentTokenFallbackAndSameDeviceTakeoverEndToEnd() async throws {
        let portA = try freePort()
        let portB = try freePort()
        let (_, snapA) = try startReceiver(port: portA, name: "ETAP-A")
        let (_, snapB) = try startReceiver(port: portB, name: "ETAP-B")

        let qrA = try QrPayload.parse(snapA.qrUri)
        let qrB = try QrPayload.parse(snapB.qrUri)
        let store = makeStore()
        let dev = device(store)

        // 1. Initial QR pairing via ConnectFlow.pair (flushes BYE cleanly).
        let pairedResult = await ConnectFlow.pair(target: .qr(qrA), device: dev, store: store, nowMs: 1000)
        let remembered: RememberedReceiver
        switch pairedResult {
        case .success(let r): remembered = r
        case .failure(let f): return XCTFail("Initial pair failed: \(f)")
        }

        // 2. Five consecutive one-tap remembered connections succeed on first try.
        for i in 1...5 {
            let res = await ConnectFlow.open(target: .remembered(remembered), device: dev, requestPairing: false, store: store)
            switch res {
            case .success(let s):
                await s.control.sendAndWait(.bye(reason: ByeReason.userStop), timeoutMs: 250)
                s.control.close()
            case .failure(let f):
                return XCTFail("Remembered connect #\(i) failed: \(f)")
            }
        }

        // 3. Unclean session still open + scanning spent QR token from the SAME tablet:
        //    (a) TLS verifies Board A's fingerprint,
        //    (b) Spent QR token triggers silent fallback to stored pairKey,
        //    (c) Same device auto-takes over its own open session without approval!
        let lingering: Session
        switch await ConnectFlow.open(target: .remembered(remembered), device: dev, requestPairing: false, store: store) {
        case .success(let s): lingering = s
        case .failure(let f): return XCTFail("Open lingering session failed: \(f)")
        }
        defer { lingering.control.abort() }

        final class Flag: @unchecked Sendable {
            private let lock = NSLock()
            private var value = false
            func set() { lock.lock(); value = true; lock.unlock() }
            func get() -> Bool { lock.lock(); defer { lock.unlock() }; return value }
        }
        let pendingFired = Flag()
        let spentQrResult = await ConnectFlow.open(target: .qr(qrA), device: dev, requestPairing: true, store: store) { _ in
            pendingFired.set()
        }
        switch spentQrResult {
        case .success(let s):
            XCTAssertFalse(pendingFired.get(), "Same device must take over its own session without approval")
            await s.control.sendAndWait(.bye(reason: ByeReason.userStop), timeoutMs: 250)
            s.control.close()
        case .failure(let f):
            return XCTFail("Spent QR fallback to paired key failed: \(f)")
        }

        // 4. DHCP IP-swap detection: racing Board B's port with Board A's expected fingerprint reports fingerprintMismatch.
        let swapQueue = DispatchQueue(label: "casthop.test.swap")
        let race = await PinnedTLS.connectFirst(hosts: ["127.0.0.1"], port: qrB.port, expected: qrA.certFingerprint,
                                                queue: swapQueue, timeoutMs: 3000)
        switch race {
        case .connected(_, let c):
            c.framed.abort()
            XCTFail("Must never connect to a board with a different certificate fingerprint")
        case .failed(_, let mismatch, _):
            XCTAssertNotNil(mismatch)
        }
    }

    /// A board that starts answering some seconds after the first try: the teacher taps once and waits.
    func testReceiverThatStartsLateIsStillReached() async throws {
        let port = try freePort()
        let (service, snap) = try startReceiver(port: port, name: "ETAP-Late")
        let store = makeStore()
        let dev = device(store)
        let remembered: RememberedReceiver
        switch await ConnectFlow.pair(target: .qr(try QrPayload.parse(snap.qrUri)), device: dev, store: store, nowMs: 1000) {
        case .success(let r): remembered = r
        case .failure(let f): return XCTFail("Pairing failed: \(f)")
        }
        service.shutdown()
        try await Task.sleep(nanoseconds: 500_000_000)

        let connecting = Task {
            await ConnectFlow.open(target: .remembered(remembered), device: dev, requestPairing: false, store: store)
        }
        try await Task.sleep(nanoseconds: 5_000_000_000) // longer than one whole attempt on a closed port
        service.start()
        switch await connecting.value {
        case .success(let s):
            await s.control.sendAndWait(.bye(reason: ByeReason.userStop), timeoutMs: 250)
            s.control.close()
        case .failure(let f):
            XCTFail("The late receiver was given up: \(f)")
        }
    }

    func testCancellingStopsTheRetries() async throws {
        let port = try freePort() // nobody listens
        let store = makeStore()
        let dev = device(store)
        let startUs = MonotonicClock.nowUs()
        let connecting = Task {
            await ConnectFlow.open(target: .manual(host: "127.0.0.1", port: port, pin: "123456"), device: dev,
                                   requestPairing: true, store: store)
        }
        try await Task.sleep(nanoseconds: 1_500_000_000)
        connecting.cancel()
        if case .success = await connecting.value { XCTFail("Nobody listens") }
        XCTAssertLessThan(MonotonicClock.nowUs() - startUs, 8_000_000)
    }

    func testOnlyUnreachableReceiversAreTriedAgain() {
        for failure in [MirrorFailure.unreachable, .clientIsolation] {
            XCTAssertNotNil(ConnectRetry.pauseMs(after: failure, elapsedMs: 45_000), "\(failure)")
            XCTAssertNil(ConnectRetry.pauseMs(after: failure, elapsedMs: ConnectRetry.silentWindowMs), "\(failure)")
        }
        XCTAssertNotNil(ConnectRetry.pauseMs(after: .refused, elapsedMs: 5_000))
        XCTAssertNil(ConnectRetry.pauseMs(after: .refused, elapsedMs: ConnectRetry.clearWindowMs))
        for failure in MirrorFailure.allCases where ![.unreachable, .clientIsolation, .refused].contains(failure) {
            XCTAssertNil(ConnectRetry.pauseMs(after: failure, elapsedMs: 0), "\(failure)")
        }
    }

    // MARK: A remembered receiver that is no longer at its stored address

    private struct Paired {
        var store: SharedStore
        var device: DeviceInfo
        var receiver: RememberedReceiver
    }

    /// Pairs over loopback, then stores `hosts` as the only known addresses.
    private func pairedReceiver(port: UInt16, snapshot: ReceiverSnapshot, movedFrom hosts: [String]) async throws -> Paired {
        let store = makeStore()
        let dev = device(store)
        let result = await ConnectFlow.pair(target: .qr(try QrPayload.parse(snapshot.qrUri)), device: dev, store: store, nowMs: 1000)
        var receiver = try result.get()
        receiver.hosts = hosts
        return Paired(store: store, device: dev, receiver: receiver)
    }

    private func found(_ receiver: RememberedReceiver, hosts: [String]) -> DiscoveredReceiver {
        DiscoveredReceiver(name: "ETAP", endpoint: .hostPort(host: "127.0.0.1", port: NWEndpoint.Port(rawValue: receiver.port)!),
                           fingerprintPrefix: receiver.fingerprint.prefix(16), hosts: hosts)
    }

    private func finish(_ result: Result<Session, MirrorFailure>, file: StaticString = #filePath, line: UInt = #line) async {
        switch result {
        case .success(let s):
            await s.control.sendAndWait(.bye(reason: ByeReason.userStop), timeoutMs: 250)
            s.control.close()
        case .failure(let f): XCTFail("Not connected: \(f)", file: file, line: line)
        }
    }

    private final class Log<T>: @unchecked Sendable {
        private let lock = NSLock()
        private var values: [T] = []
        func add(_ v: T) { lock.withLock { values.append(v) } }
        var all: [T] { lock.withLock { values } }
    }

    /// The hotspot came back with another subnet: Bonjour runs from the start and the old address is not waited for.
    func testNewHotspotAddressIsUsedWithoutWaitingForTheOldOne() async throws {
        let port = try freePort()
        let (_, snap) = try startReceiver(port: port, name: "ETAP-Moved")
        let p = try await pairedReceiver(port: port, snapshot: snap, movedFrom: [Self.silentHost])
        var network = ReceiverNetwork()
        let hit = found(p.receiver, hosts: ["127.0.0.1"])
        network.find = { _, _ in
            try? await Task.sleep(nanoseconds: 300_000_000)
            return hit
        }
        network.hotspotHosts = { [] }
        let steps = Log<SearchStep>()
        let startUs = MonotonicClock.nowUs()
        let result = await ConnectFlow.open(target: .remembered(p.receiver), device: p.device, requestPairing: false,
                                            store: p.store, network: network, onSearch: { steps.add($0) })
        XCTAssertLessThan(MonotonicClock.nowUs() - startUs, 3_000_000)
        XCTAssertEqual(steps.all, [.savedAddress, .network, .newAddress])
        XCTAssertEqual(p.store.receivers().first?.hosts.first, "127.0.0.1")
        await finish(result)
    }

    /// DHCP gave the old address to another board and this one shows up only in the second round.
    func testAnotherBoardAtTheOldAddressIsNotTheEnd() async throws {
        let port = try freePort()
        let (_, snap) = try startReceiver(port: port, name: "ETAP-Mine")
        let (_, other) = try startReceiver(port: try freePort(), name: "ETAP-Other")
        let p = try await pairedReceiver(port: port, snapshot: snap, movedFrom: ["10.0.0.9"])
        let otherFingerprint = try QrPayload.parse(other.qrUri).certFingerprint
        var network = ReceiverNetwork()
        network.connect = { hosts, port, fingerprint in
            hosts == ["10.0.0.9"]
                ? .failed(refused: false, fingerprintMismatch: .fingerprintMismatch(expected: fingerprint, actual: otherFingerprint), incompatible: false)
                : await ConnectFlow.connectDirect(hosts: hosts, port: port, fingerprint: fingerprint)
        }
        let searches = Log<Int>()
        let hit = found(p.receiver, hosts: ["127.0.0.1"])
        network.find = { _, _ in
            searches.add(1)
            return searches.all.count < 2 ? nil : hit
        }
        network.hotspotHosts = { [] }
        await finish(await ConnectFlow.open(target: .remembered(p.receiver), device: p.device, requestPairing: false,
                                            store: p.store, network: network))
        XCTAssertEqual(searches.all.count, 2)
    }

    /// Bonjour names this address, so a different certificate there is a warning and not an old address.
    func testWrongCertificateAtTheFoundAddressIsShown() async throws {
        let (_, snap) = try startReceiver(port: try freePort(), name: "ETAP-Mine")
        let otherPort = try freePort()
        _ = try startReceiver(port: otherPort, name: "ETAP-Other")
        var p = try await pairedReceiver(port: otherPort, snapshot: snap, movedFrom: ["127.0.0.1"])
        p.receiver.port = otherPort
        var network = ReceiverNetwork()
        let hit = found(p.receiver, hosts: ["127.0.0.1"])
        network.find = { _, _ in hit }
        network.hotspotHosts = { [] }
        let result = await ConnectFlow.open(target: .remembered(p.receiver), device: p.device, requestPairing: false,
                                            store: p.store, network: network)
        guard case .failure(.wrongReceiver) = result else { return XCTFail("\(result)") }
    }

    func testHotspotWithoutBonjourIsScanned() async throws {
        let port = try freePort()
        let (_, snap) = try startReceiver(port: port, name: "ETAP-Hotspot")
        let p = try await pairedReceiver(port: port, snapshot: snap, movedFrom: [])
        var network = ReceiverNetwork()
        network.find = { _, timeoutMs in
            try? await Task.sleep(nanoseconds: UInt64(timeoutMs) * 1_000_000)
            return nil
        }
        network.scanAfterMs = 200
        // More addresses than are tried at a time; the receiver is the last one.
        network.hotspotHosts = { (1...80).map { "10.255.255.\($0)" } + ["127.0.0.1"] }
        await finish(await ConnectFlow.open(target: .remembered(p.receiver), device: p.device, requestPairing: false,
                                            store: p.store, network: network))
        XCTAssertEqual(p.store.receivers().first?.hosts.first, "127.0.0.1")
    }

    func testCancellingEndsTheSearchAtOnce() async throws {
        let store = makeStore()
        let r = RememberedReceiver(name: "ETAP", hosts: [Self.silentHost], port: 47800, fingerprint: Data(repeating: 7, count: 32),
                                   keyId: Data(repeating: 1, count: 16), pairKey: Data(repeating: 2, count: 32), lastUsedMs: 1)
        let dev = device(store)
        let connecting = Task {
            await ConnectFlow.open(target: .remembered(r), device: dev, requestPairing: false, store: store)
        }
        try await Task.sleep(nanoseconds: 500_000_000)
        let startUs = MonotonicClock.nowUs()
        connecting.cancel()
        if case .success = await connecting.value { XCTFail("Nobody listens") }
        XCTAssertLessThan(MonotonicClock.nowUs() - startUs, 1_000_000)
    }

    /// One stored address refuses, the other is silent: the receiver may be asleep, so it is not "CastHop is closed".
    func testOneRefusingAddressDoesNotDecideForTheOthers() async throws {
        let result = await PinnedTLS.connectFirst(hosts: ["127.0.0.1", Self.silentHost], port: try freePort(),
                                                  expected: Data(repeating: 7, count: 32),
                                                  queue: DispatchQueue(label: "casthop.test.refused"), timeoutMs: 700)
        guard case .failed(refused: false, _, _) = result else { return XCTFail("\(result)") }
    }

    /// Non-routable: never answers.
    private static let silentHost = "10.255.255.1"
}
