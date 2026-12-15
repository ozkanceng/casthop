package io.github.ozkanceng.yansit.sender

import io.github.ozkanceng.yansit.protocol.Codec
import io.github.ozkanceng.yansit.sender.StillRefresh.Kind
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

    private val sec = 1_000_000L
    private val calm = true

    /** A refresh that started at [at] and whose repeats add up to [bytes] by the time they are checked. */
    private fun StillRefresh.run(at: Long, bytes: Int, applied: Long = 1_200_000): List<StillRefresh.Step> {
        onStill()
        val first = poll(at, applied, plan, calm)
        onEncoded(bytes)
        val second = poll(at + sec, applied, plan, calm)
        return listOfNotNull(first, second)
    }

    @Test
    fun aStillScreenGetsTwiceTheRateWithinThePlansMaximum() {
        val r = StillRefresh()
        r.onStill()
        assertEquals(StillRefresh.Step(2_400_000, Kind.REFINE), r.poll(10 * sec, 1_200_000, plan, calm))
        assertTrue(r.active)

        val r2 = StillRefresh()
        r2.onStill()
        assertEquals(3_250_000, r2.poll(10 * sec, 1_950_000, plan, calm)?.bps) // 3.9 M capped at the maximum
    }

    @Test
    fun aLowRateIsLiftedAtLeastToTheStartRate() {
        val r = StillRefresh()
        r.onStill()
        assertEquals(1_950_000, r.poll(10 * sec, 600_000, plan, calm)?.bps)
    }

    @Test
    fun aBusyNetworkDelaysTheRefreshButNeverCancelsIt() {
        val r = StillRefresh()
        r.onStill()
        assertNull(r.poll(10 * sec, 1_200_000, plan, healthy = false))
        assertNull(r.poll(10 * sec + 250_000, 1_200_000, plan, healthy = false))
        assertFalse(r.active)
        assertEquals(2_400_000, r.poll(10 * sec + 500_000, 1_200_000, plan, healthy = true)?.bps)
    }

    @Test
    fun everyStopOfScrollStopScrollGetsItsRefresh() {
        val r = StillRefresh()
        for (stop in 0 until 5) {
            val at = (10 + 2 * stop) * sec // the old limit of one refresh in three seconds left every other stop soft
            r.onStill()
            assertEquals(2_400_000, r.poll(at, 1_200_000, plan, calm)?.bps, "stop $stop")
            assertTrue(r.onMotion(at + sec))
        }
    }

    @Test
    fun aBlinkingCaretDoesNotChangeTheRateAtEveryBlink() {
        val r = StillRefresh()
        var refreshes = 0
        for (blink in 0 until 20) { // the caret changes every 500 ms, so the screen is still 300 ms after each change
            val change = 10 * sec + blink * 500_000
            r.onMotion(change)
            r.onStill()
            if (r.poll(change + 300_000, 1_200_000, plan, calm) != null) refreshes++
        }
        assertTrue(refreshes <= 10, "$refreshes refreshes in 10 s")
    }

    @Test
    fun atTheMaximumThePictureIsStillRepeatedButTheRateStays() {
        val r = StillRefresh()
        r.onStill()
        assertEquals(StillRefresh.Step(3_000_000, Kind.REFINE), r.poll(10 * sec, 3_000_000, plan, calm))
        assertNull(r.poll(12 * sec, 3_000_000, plan, calm)) // a keyframe with the same bits would look worse
        assertFalse(r.onMotion(13 * sec)) // nothing to set back
    }

    @Test
    fun anEncoderThatCorrectsARepeatedPictureNeverGetsAKeyframe() {
        val r = StillRefresh()
        assertEquals(listOf(false), r.run(10 * sec, bytes = 60_000).map { it.kind == Kind.KEYFRAME })
        r.onMotion(12 * sec)
        assertEquals(listOf(false), r.run(20 * sec, bytes = 900).map { it.kind == Kind.KEYFRAME }) // already sharp: small repeats
    }

    @Test
    fun anEncoderThatSkipsRepeatsGetsAKeyframeInsteadAndSoonerOnceThatIsClear() {
        val r = StillRefresh()
        repeat(2) { i ->
            val steps = r.run((10 + 10 * i) * sec, bytes = 1_200)
            assertEquals(listOf(false, true), steps.map { it.kind == Kind.KEYFRAME })
            assertEquals(2_400_000, steps.last().bps)
            r.onMotion((15 + 10 * i) * sec)
        }
        assertEquals(listOf(true), r.run(30 * sec, bytes = 1_200).map { it.kind == Kind.KEYFRAME })
        r.onMotion(31 * sec)
        assertEquals(listOf(false), r.run(31 * sec + 500_000, bytes = 1_200).map { it.kind == Kind.KEYFRAME }) // at most one in 3 s
    }

    @Test
    fun aRefreshTheLinkCannotCarryGoesBackToTheNetworksRate() {
        val r = StillRefresh()
        r.onStill()
        r.poll(10 * sec, 1_200_000, plan, calm)
        assertTrue(r.onOverload())
        assertFalse(r.onOverload()) // once
        assertTrue(r.active && r.overloaded)
        assertNull(r.poll(12 * sec, 1_200_000, plan, calm)) // no keyframe on top
        assertFalse(r.onMotion(13 * sec)) // the rate is already back
        assertFalse(r.overloaded)
    }

    @Test
    fun aPauseOrReconnectEndsTheRefreshAndItStartsAgainOnTheSameScreen() {
        val r = StillRefresh()
        r.onStill()
        r.poll(10 * sec, 1_200_000, plan, calm)
        assertTrue(r.interrupt(11 * sec))
        assertNull(r.poll(11 * sec + 250_000, 1_200_000, plan, healthy = false))
        assertEquals(2_400_000, r.poll(14 * sec, 1_200_000, plan, calm)?.bps)
    }

    @Test
    fun motionSetsTheRateBackOnceAndCongestionIsIgnoredBriefly() {
        val r = StillRefresh()
        assertFalse(r.onMotion(sec)) // nothing to set back
        assertFalse(r.ignoresCongestion(sec))

        r.onStill()
        r.poll(10 * sec, 1_200_000, plan, calm)
        assertTrue(r.ignoresCongestion(10 * sec + 100_000))
        assertTrue(r.onMotion(11 * sec))
        assertFalse(r.active)
        assertFalse(r.onMotion(11 * sec + 10_000))
        assertTrue(r.ignoresCongestion(11 * sec + 400_000))
        assertFalse(r.ignoresCongestion(11 * sec + 600_000))
        assertNull(r.poll(12 * sec, 1_200_000, plan, calm)) // moving
    }

    /** Polls every 250 ms like the session and returns what happened when. */
    private fun StillRefresh.watch(fromUs: Long, toUs: Long, bytes: Int = 60_000): List<Pair<Long, StillRefresh.Step>> =
        (fromUs..toUs step 250_000).mapNotNull { t ->
            val step = poll(t, 1_200_000, plan, calm)
            onEncoded(bytes / 4)
            step?.let { t - fromUs to it }
        }

    @Test
    fun onceTheTextIsSharpTheEncoderSettlesUntilTheScreenMoves() {
        val r = StillRefresh()
        r.onStill()
        val steps = r.watch(10 * sec, 40 * sec)
        assertEquals(listOf(Kind.REFINE, Kind.SETTLE), steps.map { it.second.kind })
        assertEquals(3 * sec, steps[1].first)
        assertEquals(10_000, steps[1].second.bps)
        assertTrue(r.settled && r.active)
        assertFalse(r.onOverload()) // nothing is being sent
        assertTrue(r.onMotion(41 * sec)) // the network's rate comes back
        assertFalse(r.settled)
    }

    @Test
    fun theRateComesBackAfterSettlingEvenIfTheRefreshNeverRaisedIt() {
        val r = StillRefresh()
        r.onStill()
        for (t in 10 * sec..14 * sec step 250_000) r.poll(t, 3_000_000, plan, calm)
        assertTrue(r.settled)
        assertTrue(r.onMotion(15 * sec))
    }

    @Test
    fun aKeyframeGetsItsOwnTimeBeforeTheEncoderSettles() {
        val r = StillRefresh()
        r.onStill()
        val steps = r.watch(10 * sec, 20 * sec, bytes = 400)
        assertEquals(listOf(Kind.REFINE, Kind.KEYFRAME, Kind.SETTLE), steps.map { it.second.kind })
        assertEquals(3 * sec, steps[2].first - steps[1].first)
    }

    @Test
    fun aKeyframeOnASettledScreenStartsTheRefreshAgain() {
        val r = StillRefresh()
        r.onStill()
        r.watch(10 * sec, 15 * sec)
        assertTrue(r.interrupt(16 * sec))
        assertEquals(StillRefresh.Step(2_400_000, Kind.REFINE), r.poll(16 * sec + 250_000, 1_200_000, plan, calm))
    }
}
