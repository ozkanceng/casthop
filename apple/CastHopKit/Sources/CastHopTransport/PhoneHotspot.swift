import Foundation
import Network

struct LocalSubnet: Equatable {
    var interface: String
    var address: UInt32
    var mask: UInt32

    var prefixLength: Int { mask.nonzeroBitCount }
}

/// The addresses of the phone hotspot this device shares or is connected to, for the search of a receiver when the hotspot
/// carries no multicast. A school network must never be scanned, so anything not surely a hotspot counts as none.
public enum PhoneHotspot {
    private static let iPhoneGateway: UInt32 = 0xAC14_0A01 // 172.20.10.1
    private static let pathTimeoutMs = 1000

    /// Every other address of the hotspot; empty if there is none.
    public static func hosts() async -> [String] {
        let subnets = PinnedTLS.localIpv4Subnets()
        let wifi = await wifiPath()
        return hosts(subnets: subnets, wifiInterfaces: wifi.interfaces, wifiIsExpensive: wifi.isExpensive)
    }

    /// iPhones always use 172.20.10.0/28, for the one that shares (on a bridge) and for those that join. Another phone's
    /// hotspot is told by iOS itself: Wi-Fi counts as expensive only when it is a personal hotspot.
    static func hosts(subnets: [LocalSubnet], wifiInterfaces: Set<String>, wifiIsExpensive: Bool) -> [String] {
        let iPhone = subnets.first {
            $0.prefixLength == 28 && $0.address & $0.mask == iPhoneGateway & $0.mask
                && ($0.interface.hasPrefix("bridge") || wifiInterfaces.contains($0.interface))
        }
        let other = wifiIsExpensive ? subnets.first { wifiInterfaces.contains($0.interface) } : nil
        guard let subnet = iPhone ?? other, (24...30).contains(subnet.prefixLength) else { return [] }
        let base = subnet.address & subnet.mask
        return (1..<(~subnet.mask)).map { base | $0 }.filter { $0 != subnet.address }.map {
            "\($0 >> 24).\($0 >> 16 & 0xFF).\($0 >> 8 & 0xFF).\($0 & 0xFF)"
        }
    }

    private static func wifiPath() async -> (interfaces: Set<String>, isExpensive: Bool) {
        let monitor = NWPathMonitor(requiredInterfaceType: .wifi)
        defer { monitor.cancel() }
        let queue = DispatchQueue(label: "casthop.hotspot")
        let path: NWPath? = await withCheckedContinuation { continuation in
            // Both callbacks run on `queue`.
            nonisolated(unsafe) var waiting: CheckedContinuation<NWPath?, Never>? = continuation
            monitor.pathUpdateHandler = { path in
                waiting?.resume(returning: path)
                waiting = nil
            }
            queue.asyncAfter(deadline: .now() + .milliseconds(pathTimeoutMs)) {
                waiting?.resume(returning: nil)
                waiting = nil
            }
            monitor.start(queue: queue)
        }
        guard let path, path.status == .satisfied else { return ([], false) }
        return (Set(path.availableInterfaces.filter { $0.type == .wifi }.map(\.name)), path.isExpensive)
    }
}
