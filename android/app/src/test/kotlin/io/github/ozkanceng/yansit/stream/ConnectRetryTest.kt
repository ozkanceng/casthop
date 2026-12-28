package io.github.ozkanceng.yansit.stream

import io.github.ozkanceng.yansit.protocol.Bytes
import io.github.ozkanceng.yansit.protocol.client.ConnectFirstResult
import io.github.ozkanceng.yansit.protocol.client.FingerprintMismatchException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ConnectRetryTest {
    @Test
    fun silentBoardIsTriedForAMinute() {
        for (error in listOf(MirrorError.UNREACHABLE, MirrorError.CLIENT_ISOLATION)) {
            assertNotNull(ConnectRetry.pauseMs(error, 0), "$error")
            assertNotNull(ConnectRetry.pauseMs(error, 45_000), "$error")
            assertNull(ConnectRetry.pauseMs(error, ConnectRetry.SILENT_WINDOW_MS), "$error")
        }
    }

    @Test
    fun clearAnswerIsShownSoon() {
        for (error in listOf(MirrorError.REFUSED, MirrorError.DIFFERENT_NETWORK)) {
            assertNotNull(ConnectRetry.pauseMs(error, 5_000), "$error")
            assertNull(ConnectRetry.pauseMs(error, ConnectRetry.CLEAR_WINDOW_MS), "$error")
        }
    }

    @Test
    fun everythingElseIsShownAtOnce() {
        val retried = setOf(
            MirrorError.UNREACHABLE, MirrorError.CLIENT_ISOLATION, MirrorError.REFUSED, MirrorError.DIFFERENT_NETWORK,
        )
        val shown = MirrorError.entries - retried
        assertEquals(emptyList<MirrorError>(), shown.filter { ConnectRetry.pauseMs(it, 0) != null })
    }

    @Test
    fun boardThatShowedUpNowhereIsLookedForLonger() {
        val clear = ConnectRetry.CLEAR_WINDOW_MS
        assertNotNull(ConnectRetry.pauseMs(MirrorError.DIFFERENT_NETWORK, clear, notLocated = true))
        assertNull(ConnectRetry.pauseMs(MirrorError.DIFFERENT_NETWORK, ConnectRetry.SILENT_WINDOW_MS, notLocated = true))
        assertNull(ConnectRetry.pauseMs(MirrorError.REFUSED, clear, notLocated = true))
        assertNull(ConnectRetry.pauseMs(MirrorError.WRONG_BOARD, 0, notLocated = true))
    }

    @Test
    fun anotherBoardAtTheOldAddressIsNoSecurityWarning() {
        val other = Bytes.fromHex("00".repeat(32))
        val failed = ConnectFirstResult.Failed(false, FingerprintMismatchException(other, other), null, null)
        assertEquals(MirrorError.UNREACHABLE, connectError(failed, notLocated = true, sharesSubnet = true))
        // mDNS named this address, so the board itself shows another certificate; the same for a QR code.
        assertEquals(MirrorError.WRONG_BOARD, connectError(failed, notLocated = false, sharesSubnet = true))
    }
}
