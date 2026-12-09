package io.github.ozkanceng.yansit.sender

import io.github.ozkanceng.yansit.protocol.Codec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StillRefreshTest {
    private val plan = StreamPlan(
        encoderName = "c2.fake.hevc.encoder",
        codec = Codec.H265,
        hardware = true,
        width = 1728,
        height = 1080,
        fps = 30,
        startBps = 1_950_000,
        minBps = 520_000,
        maxBps = 3_250_000,
    )

    @Test
    fun aStillScreenGetsTwiceTheRateWithinThePlansMaximum() {
        val r = StillRefresh()
        assertEquals(2_400_000, r.onStill(nowUs = 10_000_000, appliedBps = 1_200_000, plan = plan, healthy = true))
        assertTrue(r.active)

        val r2 = StillRefresh()
        assertEquals(3_250_000, r2.onStill(10_000_000, 1_950_000, plan, healthy = true)) // 3.9 M capped at the maximum
    }

    @Test
    fun aLowRateIsLiftedAtLeastToTheStartRate() {
        val r = StillRefresh()
        assertEquals(1_950_000, r.onStill(10_000_000, 600_000, plan, healthy = true))
    }

    @Test
    fun noRefreshWhenTheNetworkStruggles() {
        val r = StillRefresh()
        assertNull(r.onStill(10_000_000, 1_200_000, plan, healthy = false))
        assertFalse(r.active)
    }

    @Test
    fun noRefreshWhenAlreadyNearTheMaximum() {
        val r = StillRefresh()
        assertNull(r.onStill(10_000_000, 3_000_000, plan, healthy = true))
    }

    @Test
    fun atMostOneRefreshEveryThreeSeconds() {
        val r = StillRefresh()
        assertEquals(2_400_000, r.onStill(10_000_000, 1_200_000, plan, healthy = true))
        assertTrue(r.onMotion(10_400_000))
        assertNull(r.onStill(12_000_000, 1_200_000, plan, healthy = true)) // a blinking caret, 2 s later
        assertEquals(2_400_000, r.onStill(13_100_000, 1_200_000, plan, healthy = true))
    }

    @Test
    fun motionSetsTheRateBackOnceAndCongestionIsIgnoredBriefly() {
        val r = StillRefresh()
        assertFalse(r.onMotion(1_000_000)) // nothing to set back
        assertFalse(r.ignoresCongestion(1_000_000))

        r.onStill(10_000_000, 1_200_000, plan, healthy = true)
        assertTrue(r.ignoresCongestion(10_100_000))
        assertTrue(r.onMotion(11_000_000))
        assertFalse(r.active)
        assertFalse(r.onMotion(11_010_000))
        assertTrue(r.ignoresCongestion(11_400_000))
        assertFalse(r.ignoresCongestion(11_600_000))
    }
}
