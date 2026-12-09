package io.github.ozkanceng.yansit.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectCandidatesTest {
    @Test
    fun liveAnswerGoesFirstThenStoreThenTried() {
        val (hosts, port) = ConnectCandidates.refresh(
            liveHosts = listOf("192.168.57.20"),
            livePort = 47801,
            storedHosts = listOf("192.168.57.20", "192.168.12.7"),
            storedPort = 47800,
            current = listOf("192.168.12.7", "10.0.0.4"),
            currentPort = 47800,
        )
        assertEquals(listOf("192.168.57.20", "192.168.12.7", "10.0.0.4"), hosts)
        assertEquals(47801, port)
    }

    @Test
    fun withoutFreshInformationTheTriedListStays() {
        val (hosts, port) = ConnectCandidates.refresh(null, null, null, null, listOf("192.168.12.7"), 47800)
        assertEquals(listOf("192.168.12.7"), hosts)
        assertEquals(47800, port)
    }

    @Test
    fun storedPortWinsOverTriedWhenNoLiveAnswer() {
        val (_, port) = ConnectCandidates.refresh(null, null, listOf("192.168.1.5"), 47810, listOf("192.168.1.5"), 47800)
        assertEquals(47810, port)
    }

    @Test
    fun abandonsStaleOnlyWhenNoFoundAddressIsBeingTried() {
        assertTrue(ConnectCandidates.abandonsStale(listOf("192.168.57.20"), listOf("192.168.12.7")))
        assertFalse(ConnectCandidates.abandonsStale(listOf("192.168.57.20", "192.168.12.7"), listOf("192.168.12.7")))
        assertFalse(ConnectCandidates.abandonsStale(emptyList(), listOf("192.168.12.7")))
    }
}
