package io.github.ozkanceng.yansit.stream

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectCandidatesTest {
    @Test
    fun abandonsStaleOnlyWhenNoFoundAddressIsBeingTried() {
        assertTrue(ConnectCandidates.abandonsStale(listOf("192.168.57.20"), listOf("192.168.12.7")))
        assertFalse(ConnectCandidates.abandonsStale(listOf("192.168.57.20", "192.168.12.7"), listOf("192.168.12.7")))
        assertFalse(ConnectCandidates.abandonsStale(emptyList(), listOf("192.168.12.7")))
    }
}
