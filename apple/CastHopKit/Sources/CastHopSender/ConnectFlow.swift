import CastHopProtocol
import CastHopTransport
import Foundation
import Network

/// A receiver found on the network (PROTOCOL.md §8). It gives only a prefix of its fingerprint: the full one is pinned at
/// pairing.
public struct DiscoveredReceiver: Identifiable, Equatable, Sendable {
    public var name: String
    public var endpoint: NWEndpoint
    public var fingerprintPrefix: Data
    public var kind: String?
    /// Optional IPv4 addresses published in the mDNS TXT `ip=` field (immune to `.local` hostname collisions).
    public var hosts: [String]

    public var id: String { "\(endpoint)" }
    public var shortId: String { BoardIdentity.shortId(fingerprintPrefix) }

    public init(name: String, endpoint: NWEndpoint, fingerprintPrefix: Data, kind: String? = nil, hosts: [String] = []) {
        self.name = name
        self.endpoint = endpoint
        self.fingerprintPrefix = fingerprintPrefix
        self.kind = kind
        self.hosts = hosts
    }
}

/// Finds receivers with Bonjour. Callbacks run on `queue`.
public final class ReceiverBrowser: @unchecked Sendable {
    private let browser: NWBrowser
    private let queue = DispatchQueue(label: "casthop.browser")

    /// The current list after each change.
    public var onChange: (([DiscoveredReceiver]) -> Void)?
    /// Called if Bonjour browsing fails (e.g. local network permission denied or multicast unavailable).
    public var onFailed: (() -> Void)?

    public init() {
        let parameters = NWParameters()
        parameters.includePeerToPeer = false
        browser = NWBrowser(for: .bonjourWithTXTRecord(type: DiscoveryTxt.serviceType, domain: nil), using: parameters)
    }

    public func start() {
        browser.stateUpdateHandler = { [weak self] state in
            if case .failed = state {
                self?.onFailed?()
            }
        }
        browser.browseResultsChangedHandler = { [weak self] results, _ in
            let found = results.compactMap(Self.parse).sorted { $0.name < $1.name }
            self?.onChange?(found)
        }
        browser.start(queue: queue)
    }

    public func stop() { browser.cancel() }

    private static func parse(_ result: NWBrowser.Result) -> DiscoveredReceiver? {
        guard case .bonjour(let record) = result.metadata else { return nil }
        guard let txt = DiscoveryTxt.parse(record.dictionary) else { return nil }
        return DiscoveredReceiver(name: txt.name ?? instanceName(result.endpoint), endpoint: result.endpoint,
                                  fingerprintPrefix: txt.fingerprintPrefix, kind: txt.kind, hosts: txt.hosts)
    }

    private static func instanceName(_ endpoint: NWEndpoint) -> String {
        if case .service(let name, _, _, _) = endpoint { return name }
        return "CastHop"
    }

    /// The receiver whose certificate starts with `fingerprint`, if it appears within `timeoutMs`. Cancelling the task
    /// ends the search.
    public static func find(fingerprint: Data, timeoutMs: Int) async -> DiscoveredReceiver? {
        let browser = ReceiverBrowser()
        let once = Once<DiscoveredReceiver?>()
        let hit = await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                guard once.begin(continuation) else {
                    continuation.resume(returning: nil)
                    return
                }
                browser.onChange = { found in
                    if let hit = found.first(where: { fingerprint.starts(with: $0.fingerprintPrefix) }) { once.finish(hit) }
                }
                browser.queue.asyncAfter(deadline: .now() + .milliseconds(timeoutMs)) { once.finish(nil) }
                browser.start()
            }
        } onCancel: {
            once.finish(nil)
        }
        browser.stop()
        return hit
    }
}

private final class Once<T>: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<T, Never>?
    private var finished = false

    /// False if it was finished before it began.
    func begin(_ c: CheckedContinuation<T, Never>) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard !finished else { return false }
        continuation = c
        return true
    }

    func finish(_ value: T) {
        lock.lock()
        finished = true
        let c = continuation
        continuation = nil
        lock.unlock()
        c?.resume(returning: value)
    }
}

public enum ConnectTarget: Sendable {
    case qr(QrPayload)
    case discovered(DiscoveredReceiver, pin: String)
    case manual(host: String, port: UInt16, pin: String)
    case remembered(RememberedReceiver)
}

/// How long to keep trying to reach a receiver (mirrors Android `ConnectRetry`). A board's Wi-Fi asleep between lessons, a
/// hotspot that was just turned on or a CastHop that is still starting often answers only after several seconds.
///
/// Only for attempts that ended before the receiver saw the PIN or QR token: these work once.
enum ConnectRetry {
    /// No answer at all: the receiver may still be waking up.
    static let silentWindowMs = 60_000
    /// A clear answer (port closed): the teacher has something to do and should hear it soon.
    static let clearWindowMs = 15_000
    private static let pause = 1_000

    /// Pause before the next attempt, or nil when `failure` should be shown now.
    static func pauseMs(after failure: MirrorFailure, elapsedMs: Int) -> Int? {
        let window: Int
        switch failure {
        case .unreachable, .clientIsolation: window = silentWindowMs
        case .refused: window = clearWindowMs
        default: return nil
        }
        return elapsedMs + pause < window ? pause : nil
    }
}

/// What finding a remembered receiver needs from the network. A test stands in for parts of it.
struct ReceiverNetwork: Sendable {
    var connect: @Sendable ([String], UInt16, Data) async -> PinnedTLS.ConnectFirstResult = {
        await ConnectFlow.connectDirect(hosts: $0, port: $1, fingerprint: $2)
    }
    var find: @Sendable (Data, Int) async -> DiscoveredReceiver? = { await ReceiverBrowser.find(fingerprint: $0, timeoutMs: $1) }
    /// Every address of the phone hotspot this device is on. Empty on any network that is not surely a hotspot.
    var hotspotHosts: @Sendable () async -> [String] = { await PhoneHotspot.hosts() }
    var scan: @Sendable ([String], UInt16, Data) async -> PinnedTLS.ConnectFirstResult = {
        await ConnectFlow.scan(hosts: $0, port: $1, fingerprint: $2)
    }
    /// A hotspot's multicast and a board's Wi-Fi in power saving can take several seconds to answer.
    var lookupMs = 8000
    /// On a hotspot Bonjour gets this long before the addresses are tried one by one; it goes on meanwhile.
    var scanAfterMs = 4500
}

/// The attempts Bonjour can make pointless by finding the receiver elsewhere.
private final class Races: @unchecked Sendable {
    typealias Race = Task<PinnedTLS.ConnectFirstResult, Never>
    private let lock = NSLock()
    private let saved: Race
    private var scan: Race?
    private var isFound = false

    init(_ saved: Race) { self.saved = saved }

    func found(at hosts: [String], tried: [String]) {
        lock.lock()
        isFound = true
        let scan = scan
        lock.unlock()
        if !hosts.isEmpty, Set(hosts).isDisjoint(with: tried) { saved.cancel() }
        scan?.cancel()
    }

    func scanning(_ race: Race) {
        lock.lock()
        scan = race
        let stop = isFound
        lock.unlock()
        if stop { race.cancel() }
    }

    func cancel() {
        saved.cancel()
        lock.lock()
        isFound = true
        let scan = scan
        lock.unlock()
        scan?.cancel()
    }

    /// The result of `lookup` if it comes within `timeoutMs`; the lookup goes on otherwise.
    func awaitFound(_ lookup: Task<DiscoveredReceiver?, Never>, timeoutMs: Int) async -> DiscoveredReceiver? {
        let once = Once<DiscoveredReceiver?>()
        return await withCheckedContinuation { continuation in
            _ = once.begin(continuation)
            Task { once.finish(await lookup.value) }
            Task {
                try? await Task.sleep(nanoseconds: UInt64(max(0, timeoutMs)) * 1_000_000)
                once.finish(nil)
            }
        }
    }
}

/// Finding the receiver and authenticating, with the failure already put in the teacher's terms.
public enum ConnectFlow {
    private static let connectTimeoutMs = 5000
    /// Long enough for one repeated SYN (after 1 s) to a receiver whose Wi-Fi sleeps, and its TLS handshake.
    private static let scanTimeoutMs = 1500
    /// 254 addresses in about 6 s.
    private static let scanParallel = 64
    private static let transientRetryDelayNs: UInt64 = 350_000_000
    private static let connectQueue = DispatchQueue(label: "casthop.connect.flow", qos: .userInteractive)

    private struct EstablishedLink {
        var endpoint: ReceiverEndpoint
        var connection: PinnedConnection?
        var connectedHost: String?
        var freshHosts: [String]
    }

    static func connectDirect(hosts: [String], port: UInt16, fingerprint: Data?) async -> PinnedTLS.ConnectFirstResult {
        await PinnedTLS.connectFirst(hosts: PinnedTLS.prioritizeHosts(hosts), port: port, expected: fingerprint,
                                     queue: connectQueue, timeoutMs: connectTimeoutMs)
    }

    /// `connectDirect` for the many addresses of a hotspot: a few at a time and with a short patience.
    static func scan(hosts: [String], port: UInt16, fingerprint: Data) async -> PinnedTLS.ConnectFirstResult {
        await PinnedTLS.connectFirst(hosts: hosts, port: port, expected: fingerprint, queue: connectQueue,
                                     timeoutMs: scanTimeoutMs, maxParallel: scanParallel)
    }

    private static func mapConnectFailure(
        refused: Bool,
        fingerprintMismatch: TransportError?,
        incompatible: Bool,
        manual: Bool = false
    ) -> MirrorFailure {
        if fingerprintMismatch != nil { return .wrongReceiver }
        if incompatible { return .incompatible }
        if refused { return .refused }
        return manual ? .clientIsolation : .unreachable
    }

    /// Establishes a verified TLS link directly (no separate raw TCP probe), retrying once on cold ARP / Wi-Fi wake
    /// timeouts. A remembered receiver is also looked for at other addresses (`findRemembered`).
    private static func establish(for target: ConnectTarget, store: SharedStore, network: ReceiverNetwork,
                                  onSearch: @escaping @Sendable (SearchStep) -> Void) async -> Result<EstablishedLink, MirrorFailure> {
        switch target {
        case .qr(let qr):
            var first = await connectDirect(hosts: qr.hosts, port: qr.port, fingerprint: qr.certFingerprint)
            if case .failed(let refused, let mismatch, let incompatible) = first,
               !refused, mismatch == nil, !incompatible {
                try? await Task.sleep(nanoseconds: transientRetryDelayNs)
                first = await connectDirect(hosts: qr.hosts, port: qr.port, fingerprint: qr.certFingerprint)
            }
            switch first {
            case .connected(let host, let conn):
                if store.receivers().contains(where: { $0.fingerprint == qr.certFingerprint }) {
                    store.updateHosts(qr.hosts, port: qr.port, fingerprint: qr.certFingerprint, preferredHost: host)
                }
                return .success(EstablishedLink(
                    endpoint: ReceiverEndpoint(host: host, port: qr.port, fingerprint: qr.certFingerprint),
                    connection: conn,
                    connectedHost: host,
                    freshHosts: qr.hosts
                ))
            case .failed(let refused, let mismatch, let incompatible):
                return .failure(mapConnectFailure(refused: refused, fingerprintMismatch: mismatch, incompatible: incompatible))
            }

        case .discovered(let found, _):
            return .success(EstablishedLink(
                endpoint: ReceiverEndpoint(endpoint: found.endpoint, fingerprint: nil, fingerprintPrefix: found.fingerprintPrefix),
                connection: nil,
                connectedHost: nil,
                freshHosts: found.hosts
            ))

        case .manual(let host, let port, _):
            var first = await connectDirect(hosts: [host], port: port, fingerprint: nil)
            if case .failed(let refused, let mismatch, let incompatible) = first,
               !refused, mismatch == nil, !incompatible {
                try? await Task.sleep(nanoseconds: transientRetryDelayNs)
                first = await connectDirect(hosts: [host], port: port, fingerprint: nil)
            }
            switch first {
            case .connected(let connectedHost, let conn):
                return .success(EstablishedLink(
                    endpoint: ReceiverEndpoint(host: connectedHost, port: port, fingerprint: nil),
                    connection: conn,
                    connectedHost: connectedHost,
                    freshHosts: [connectedHost]
                ))
            case .failed(let refused, let mismatch, let incompatible):
                return .failure(mapConnectFailure(refused: refused, fingerprintMismatch: mismatch, incompatible: incompatible, manual: true))
            }

        case .remembered(let r):
            return await findRemembered(r, store: store, network: network, onSearch: onSearch)
        }
    }

    /// One round of finding a remembered receiver (mirrors Android `RememberedBoardSearch`). Its stored address is often out
    /// of date: a phone hotspot hands out new addresses each time it is turned on, and a school network may have given the
    /// old one to another board. So Bonjour runs next to the stored addresses, and on a hotspot that carries no multicast
    /// the few addresses of that hotspot are tried one by one. Wherever it is found, it has to show its own certificate.
    private static func findRemembered(_ r: RememberedReceiver, store: SharedStore, network: ReceiverNetwork,
                                       onSearch: @escaping @Sendable (SearchStep) -> Void) async -> Result<EstablishedLink, MirrorFailure> {
        func link(_ host: String, _ connection: PinnedConnection, _ hosts: [String]) -> Result<EstablishedLink, MirrorFailure> {
            .success(EstablishedLink(endpoint: ReceiverEndpoint(host: host, port: r.port, fingerprint: r.fingerprint),
                                     connection: connection, connectedHost: host, freshHosts: hosts))
        }
        onSearch(.savedAddress)
        let startUs = MonotonicClock.nowUs()
        let saved = Task { await network.connect(r.hosts, r.port, r.fingerprint) }
        let races = Races(saved)
        let lookup = Task {
            let found = await network.find(r.fingerprint, network.lookupMs)
            if let found { races.found(at: found.hosts, tried: r.hosts) }
            return found
        }
        defer { lookup.cancel() }

        return await withTaskCancellationHandler {
            let savedResult = await saved.value
            var refused = false
            var mismatched = false
            switch savedResult {
            case .connected(let host, let connection): return link(host, connection, r.hosts)
            case .failed(_, _, incompatible: true): return .failure(.incompatible)
            case .failed(let wasRefused, let mismatch, _):
                refused = wasRefused
                mismatched = mismatch != nil
            }
            if Task.isCancelled { return .failure(.unreachable) }

            onSearch(.network)
            let scanHosts = await network.hotspotHosts()
            var found: DiscoveredReceiver?
            if scanHosts.isEmpty {
                found = await lookup.value
            } else {
                let elapsedMs = Int((MonotonicClock.nowUs() - startUs) / 1000)
                found = await races.awaitFound(lookup, timeoutMs: network.scanAfterMs - elapsedMs)
                if found == nil, !Task.isCancelled {
                    let scan = Task { await network.scan(scanHosts, r.port, r.fingerprint) }
                    races.scanning(scan)
                    if case .connected(let host, let connection) = await scan.value {
                        store.updateHosts([host], port: r.port, fingerprint: r.fingerprint, preferredHost: host)
                        return link(host, connection, [host])
                    }
                    found = await lookup.value
                }
            }

            guard let found, !Task.isCancelled else {
                // Not located: a certificate seen at the old address is another receiver's (DHCP), no reason to give up.
                return .failure(mismatched ? .unreachable : refused ? .refused : .unreachable)
            }
            onSearch(.newAddress)
            if !found.hosts.isEmpty {
                switch await network.connect(found.hosts, r.port, r.fingerprint) {
                case .connected(let host, let connection):
                    store.updateHosts(found.hosts, port: r.port, fingerprint: r.fingerprint, preferredHost: host)
                    return link(host, connection, found.hosts)
                case .failed(_, .some, _): return .failure(.wrongReceiver)
                case .failed: break
                }
            }
            return .success(EstablishedLink(
                endpoint: ReceiverEndpoint(endpoint: found.endpoint, fingerprint: r.fingerprint),
                connection: nil,
                connectedHost: nil,
                freshHosts: found.hosts
            ))
        } onCancel: {
            lookup.cancel()
            races.cancel()
        }
    }

    private struct AttemptFailure: Error {
        var failure: MirrorFailure
        /// The receiver has not seen a one-time PIN or token, so the same attempt may go again.
        var retryable = false
    }

    /// Tries again while the receiver cannot be reached (`ConnectRetry`); cancelling the task ends that. `store` loses a
    /// pairing the receiver no longer knows.
    public static func open(target: ConnectTarget, device: DeviceInfo, requestPairing: Bool, store: SharedStore,
                            onSearch: @escaping @Sendable (SearchStep) -> Void = { _ in },
                            onPending: @escaping @Sendable (UInt32) -> Void = { _ in }) async -> Result<Session, MirrorFailure> {
        await open(target: target, device: device, requestPairing: requestPairing, store: store, network: ReceiverNetwork(),
                   onSearch: onSearch, onPending: onPending)
    }

    static func open(target: ConnectTarget, device: DeviceInfo, requestPairing: Bool, store: SharedStore,
                     network: ReceiverNetwork, onSearch: @escaping @Sendable (SearchStep) -> Void = { _ in },
                     onPending: @escaping @Sendable (UInt32) -> Void = { _ in }) async -> Result<Session, MirrorFailure> {
        let startUs = MonotonicClock.nowUs()
        var current = target
        while true {
            switch await openOnce(target: current, device: device, requestPairing: requestPairing, store: store, network: network,
                                  onSearch: onSearch, onPending: onPending) {
            case .success(let session): return .success(session)
            case .failure(let attempt):
                let elapsedMs = Int((MonotonicClock.nowUs() - startUs) / 1000)
                guard attempt.retryable, !Task.isCancelled,
                      let pauseMs = ConnectRetry.pauseMs(after: attempt.failure, elapsedMs: elapsedMs) else {
                    return .failure(attempt.failure)
                }
                try? await Task.sleep(nanoseconds: UInt64(pauseMs) * 1_000_000)
                if Task.isCancelled { return .failure(attempt.failure) }
                // Bonjour may have stored a new address meanwhile.
                if case .remembered(let r) = current,
                   let fresh = store.receivers().first(where: { $0.fingerprint == r.fingerprint }) {
                    current = .remembered(fresh)
                }
            }
        }
    }

    private static func openOnce(target: ConnectTarget, device: DeviceInfo, requestPairing: Bool, store: SharedStore,
                                 network: ReceiverNetwork, onSearch: @escaping @Sendable (SearchStep) -> Void,
                                 onPending: @escaping @Sendable (UInt32) -> Void) async -> Result<Session, AttemptFailure> {
        func failed(_ failure: MirrorFailure, retryable: Bool = false) -> Result<Session, AttemptFailure> {
            .failure(AttemptFailure(failure: failure, retryable: retryable))
        }
        var reusable = false
        if case .remembered = target { reusable = true } // a pairing key can be sent again
        let link: EstablishedLink
        switch await establish(for: target, store: store, network: network, onSearch: onSearch) {
        case .success(let l): link = l
        case .failure(let failure): return failed(failure, retryable: true)
        }
        let credentials: Credentials
        switch target {
        case .qr(let qr): credentials = .qrToken(qr.token)
        case .discovered(_, let pin), .manual(_, _, let pin): credentials = .pin(pin)
        case .remembered(let r): credentials = .paired(keyId: r.keyId, pairKey: r.pairKey)
        }
        var sent = false
        do {
            let connection: PinnedConnection
            if let verified = link.connection {
                connection = verified
            } else {
                connection = try await SenderClient.connect(to: link.endpoint)
            }
            sent = true
            var outcome = try await SenderClient.hello(connection: connection, endpoint: link.endpoint,
                                                       credentials: credentials, device: device,
                                                       requestPairing: requestPairing, onPending: onPending)

            // If a scanned QR token rotated or was already spent on an already-remembered board whose TLS fingerprint
            // was just cryptographically verified, seamlessly fall back once to its stored pairing key.
            if case .rejected(let reason, _) = outcome,
               reason == RejectReason.authFailed,
               case .qr(let qr) = target,
               let saved = store.receivers().first(where: { $0.fingerprint == qr.certFingerprint }) {
                if let fallback = try? await SenderClient.hello(
                    endpoint: link.endpoint,
                    credentials: .paired(keyId: saved.keyId, pairKey: saved.pairKey),
                    device: device,
                    requestPairing: false,
                    onPending: onPending
                ), case .accepted = fallback {
                    outcome = fallback
                }
            }

            switch outcome {
            case .accepted(let session):
                if case .remembered(let r) = target {
                    let remote = session.remoteAddress
                    let preferred = remote?.host ?? link.connectedHost
                    let port = remote?.port ?? r.port
                    let freshHosts = link.freshHosts.isEmpty ? (preferred.map { [$0] } ?? []) : link.freshHosts
                    store.updateHosts(freshHosts, port: port, fingerprint: r.fingerprint, preferredHost: preferred)
                }
                return .success(session)
            case .rejected(let reason, _):
                guard reason == RejectReason.authFailed else { return failed(.from(rejectReason: reason)) }
                switch target {
                case .qr: return failed(.authFailed)
                case .discovered, .manual: return failed(.wrongPin)
                case .remembered(let r):
                    store.remove(fingerprint: r.fingerprint)
                    return failed(.receiverForgot)
                }
            }
        } catch TransportError.fingerprintMismatch {
            return failed(.wrongReceiver)
        } catch TransportError.incompatibleReceiver {
            return failed(.incompatible)
        } catch TransportError.malformed, ClientError.unexpectedMessage, ClientError.unsupportedVersion {
            return failed(.incompatible)
        } catch ClientError.invalidPin {
            return failed(.wrongPin)
        } catch {
            return failed(.unreachable, retryable: !sent || reusable)
        }
    }

    /// First contact from the app: authenticates once, keeps the pairing and leaves. The extension then connects with the
    /// pairing key, which is how a broadcast can start without the single-use QR token or PIN.
    public static func pair(target: ConnectTarget, device: DeviceInfo, store: SharedStore, nowMs: Int64,
                            onPending: @escaping @Sendable (UInt32) -> Void = { _ in }) async -> Result<RememberedReceiver, MirrorFailure> {
        let session: Session
        switch await open(target: target, device: device, requestPairing: true, store: store, onPending: onPending) {
        case .success(let s): session = s
        case .failure(let failure): return .failure(failure)
        }
        let welcome = session.welcome
        let remote = session.remoteAddress
        // Wait briefly for BYE to flush so the receiver closes this pairing session cleanly before ReplayKit connects.
        await session.control.sendAndWait(.bye(reason: ByeReason.userStop), timeoutMs: 250)
        session.control.close()

        let existing = store.receivers().first { $0.fingerprint == session.fingerprint }
        let keyId = welcome.keyId ?? existing?.keyId
        let pairKey = welcome.pairKey ?? existing?.pairKey
        guard let keyId, let pairKey else { return .failure(.incompatible) }

        let hosts: [String]
        let port: UInt16
        let kind: String?
        switch target {
        case .qr(let qr):
            hosts = qr.hosts
            port = qr.port
            kind = nil
        case .manual(let host, let p, _):
            hosts = [host]
            port = p
            kind = nil
        case .discovered(let found, _):
            hosts = BoardIdentity.mergeHosts(primary: remote?.host, fresh: found.hosts, existing: [])
            port = remote?.port ?? 47800
            kind = found.kind
        case .remembered(let existingTarget):
            hosts = remote.map { [$0.host] } ?? existingTarget.hosts
            port = remote?.port ?? existingTarget.port
            kind = existingTarget.kind
        }
        let receiver = RememberedReceiver(name: welcome.receiverName, hosts: hosts, port: port, fingerprint: session.fingerprint,
                                          keyId: keyId, pairKey: pairKey, lastUsedMs: nowMs, kind: kind)
        store.save(receiver, preferredHost: remote?.host)
        return .success(store.receivers().first { $0.fingerprint == session.fingerprint } ?? receiver)
    }
}

extension Session {
    /// The IPv4 address the control connection reached.
    public var remoteAddress: (host: String, port: UInt16)? {
        guard case .hostPort(let host, let port)? = control.framed.connection.currentPath?.remoteEndpoint,
              case .ipv4(let address) = host else { return nil }
        let text = "\(address)".split(separator: "%").first.map(String.init) ?? "\(address)"
        return (text, port.rawValue)
    }
}
