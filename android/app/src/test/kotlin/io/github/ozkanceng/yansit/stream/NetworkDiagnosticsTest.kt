package io.github.ozkanceng.yansit.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NetworkDiagnosticsTest {
    private fun ip(s: String) = NetworkDiagnostics.ipv4ToInt(s)!!

    @Test
    fun parsesDottedQuad() {
        assertEquals(0xC0A80114.toInt(), ip("192.168.1.20"))
        assertNull(NetworkDiagnostics.ipv4ToInt("192.168.1"))
        assertNull(NetworkDiagnostics.ipv4ToInt("192.168.1.256"))
        assertNull(NetworkDiagnostics.ipv4ToInt("fe80::1"))
    }

    @Test
    fun subnetComparison() {
        assertTrue(NetworkDiagnostics.sameSubnet(ip("192.168.1.10"), ip("192.168.1.20"), 24))
        assertFalse(NetworkDiagnostics.sameSubnet(ip("192.168.1.10"), ip("192.168.2.20"), 24))
        assertTrue(NetworkDiagnostics.sameSubnet(ip("10.10.5.1"), ip("10.10.200.7"), 16))
        assertTrue(NetworkDiagnostics.sameSubnet(ip("172.16.0.1"), ip("172.16.0.1"), 32))
        assertFalse(NetworkDiagnostics.sameSubnet(ip("172.16.0.1"), ip("172.16.0.2"), 32))
    }

    @Test
    fun tellsTheCrowdedBandFromTheOthers() {
        assertTrue(NetworkDiagnostics.is24GHz(2422)) // channel 3, both classrooms seen so far
        assertTrue(NetworkDiagnostics.is24GHz(2484))
        assertFalse(NetworkDiagnostics.is24GHz(5180))
        assertFalse(NetworkDiagnostics.is24GHz(5955)) // 6 GHz
    }

    @Test
    fun detectsHotspotInterfacesAndValidatesIpv4() {
        assertTrue(NetworkDiagnostics.isValidIpv4("192.168.43.102"))
        assertFalse(NetworkDiagnostics.isValidIpv4("192.168.43.300"))
        assertFalse(NetworkDiagnostics.isValidIpv4("etap.local"))

        assertTrue(NetworkDiagnostics.isHotspotInterfaceName("ap0"))
        assertTrue(NetworkDiagnostics.isHotspotInterfaceName("swlan0"))
        assertTrue(NetworkDiagnostics.isHotspotInterfaceName("wlan1"))
        assertTrue(NetworkDiagnostics.isHotspotInterfaceName("rndis0"))
        assertFalse(NetworkDiagnostics.isHotspotInterfaceName("wlan0"))
        assertFalse(NetworkDiagnostics.isHotspotInterfaceName("rmnet_data0"))

        val hotspotIfaces = listOf(
            NetworkDiagnostics.LocalInterface("rmnet_data0", ip("100.64.1.2"), 24),
            NetworkDiagnostics.LocalInterface("swlan0", ip("192.168.43.1"), 24),
        )
        assertTrue(NetworkDiagnostics.hasHotspotInterface(hotspotIfaces))
        assertFalse(
            NetworkDiagnostics.hasHotspotInterface(
                listOf(NetworkDiagnostics.LocalInterface("wlan0", ip("192.168.1.50"), 24)),
            ),
        )
    }

    @Test
    fun prioritizesSameSubnetHostsFirst() {
        val prefixes = listOf(ip("192.168.43.1") to 24)
        val ordered = NetworkDiagnostics.prioritizeHosts(
            listOf("10.0.1.24", "192.168.1.10", "192.168.43.88", "10.0.1.24"),
            prefixes,
        )
        assertEquals(listOf("192.168.43.88", "10.0.1.24", "192.168.1.10"), ordered)
    }

    @Test
    fun recognisesOnlyCertainPhoneHotspots() {
        fun hotspot(address: String, prefix: Int, gateway: String, metered: Boolean) =
            NetworkDiagnostics.isHotspotClient(ip(address), prefix, ip(gateway), metered)

        assertTrue(hotspot("172.20.10.4", 28, "172.20.10.1", metered = false)) // iPhone
        assertTrue(hotspot("192.168.43.88", 24, "192.168.43.1", metered = true)) // Android up to 10
        assertTrue(hotspot("10.142.87.20", 24, "10.142.87.213", metered = true)) // Android 11+

        assertFalse(hotspot("192.168.1.50", 24, "192.168.1.1", metered = false)) // school or home router
        assertFalse(hotspot("192.168.1.50", 24, "192.168.1.1", metered = true)) // the same, set to metered by hand
        assertFalse(hotspot("192.168.1.50", 24, "192.168.1.254", metered = true))
        assertFalse(hotspot("192.168.43.88", 24, "192.168.43.1", metered = false))
        assertFalse(hotspot("10.4.12.20", 16, "10.4.200.9", metered = true)) // large school network
        assertFalse(hotspot("10.4.12.20", 22, "10.4.12.77", metered = true))
        assertFalse(hotspot("172.20.10.4", 16, "172.20.10.1", metered = false))
    }

    @Test
    fun listsTheOtherAddressesOfASmallSubnet() {
        val iphone = NetworkDiagnostics.subnetHosts(ip("172.20.10.4"), 28)
        assertEquals(13, iphone.size)
        assertEquals("172.20.10.1", iphone.first())
        assertEquals("172.20.10.14", iphone.last())
        assertFalse("172.20.10.4" in iphone)
        assertEquals(253, NetworkDiagnostics.subnetHosts(ip("192.168.43.1"), 24).size)
        assertEquals(emptyList<String>(), NetworkDiagnostics.subnetHosts(ip("10.4.12.20"), 23))
    }
}
