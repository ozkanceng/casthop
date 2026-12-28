@testable import CastHopTransport
import XCTest

final class PhoneHotspotTests: XCTestCase {
    private func subnet(_ interface: String, _ address: String, _ prefix: Int) -> LocalSubnet {
        LocalSubnet(interface: interface, address: PinnedTLS.ipv4Value(address)!, mask: ~UInt32(0) << UInt32(32 - prefix))
    }

    private func hosts(_ subnet: LocalSubnet, expensive: Bool = false) -> [String] {
        PhoneHotspot.hosts(subnets: [subnet], wifiInterfaces: ["en0"], wifiIsExpensive: expensive)
    }

    func testIPhoneHotspotIsKnownByItsSubnet() {
        let sharing = hosts(subnet("bridge100", "172.20.10.1", 28))
        XCTAssertEqual(sharing.count, 13)
        XCTAssertEqual(sharing.first, "172.20.10.2")
        XCTAssertEqual(sharing.last, "172.20.10.14")
        XCTAssertEqual(hosts(subnet("en0", "172.20.10.5", 28)).first, "172.20.10.1")
    }

    func testOtherHotspotsAreKnownByIos() {
        let found = hosts(subnet("en0", "10.142.87.20", 24), expensive: true)
        XCTAssertEqual(found.count, 253)
        XCTAssertFalse(found.contains("10.142.87.20"))
    }

    func testOtherNetworksAreNeverScanned() {
        XCTAssertEqual(hosts(subnet("en0", "192.168.1.50", 24)), [])
        XCTAssertEqual(hosts(subnet("en0", "172.20.10.5", 24)), [])
        XCTAssertEqual(hosts(subnet("en0", "10.4.12.20", 16), expensive: true), [])
        XCTAssertEqual(hosts(subnet("pdp_ip0", "10.4.12.20", 28), expensive: true), [])
        XCTAssertEqual(hosts(subnet("bridge100", "192.168.2.1", 24)), [])
    }
}
