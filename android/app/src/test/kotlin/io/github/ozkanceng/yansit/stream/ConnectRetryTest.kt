package io.github.ozkanceng.yansit.stream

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
}
