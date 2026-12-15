package io.github.ozkanceng.yansit.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BitrateControllerTest {
    private val config = BitrateController.Config(initialBps = 16_000_000, minBps = 4_000_000, maxBps = 24_000_000)

    private fun report(
        c2rAvgUs: Long,
        received: Long = 30,
        dropped: Long = 0,
        c2rMinUs: Long = c2rAvgUs,
    ) = ControlMessage.ReceiverReport(
        intervalMs = 500, framesReceived = received, framesRendered = received - dropped, framesDropped = dropped,
        bytesReceived = 1_000_000, c2rAvgUs = c2rAvgUs, c2rMinUs = c2rMinUs, c2rMaxUs = c2rAvgUs,
        c2dAvgUs = c2rAvgUs, decodeBacklog = 0, audioLate = 0,
    )

    @Test
    fun `stable network increases slowly after two seconds up to the ceiling`() {
        val c = BitrateController(config)
        var t = 0L
        repeat(7) { assertNull(c.tick(t)); t += 250 }   // ilk 2 sn artış yok
        var applied = 0
        while (t <= 60_000) {
            c.onReceiverReport(t, report(20_000))
            if (c.tick(t) != null) applied++
            t += 250
        }
        assertEquals(24_000_000, c.appliedBps)
        assertTrue(applied in 3..20, "küçük artışlar birleştirilmeli: $applied")
    }

    @Test
    fun `queue delay triggers multiplicative decrease with hold time`() {
        val c = BitrateController(config)
        c.onSenderQueueDelay(80_000)
        assertEquals(11_200_000, c.tick(0))
        assertNull(c.tick(250))                         // 500 ms bekleme
        assertEquals(7_840_000, c.tick(500))
        assertEquals(5_488_000, c.tick(1_000))
        assertEquals(4_000_000, c.tick(1_500))          // taban
        assertNull(c.tick(2_000))
        assertEquals(4_000_000, c.appliedBps)
    }

    @Test
    fun `a standing queue is congestion even without queue delay at the sender`() {
        val c = BitrateController(config)
        c.tick(0)
        c.onReceiverReport(0, report(20_000))
        c.onReceiverReport(500, report(70_000))         // +50 ms once: may be the radio
        assertNull(c.tick(500))
        c.onReceiverReport(1_000, report(90_000))       // and it stays
        assertEquals(11_200_000, c.tick(1_000))
    }

    @Test
    fun `one report is enough when the link almost stops`() {
        val c = BitrateController(config)
        c.tick(0)
        c.onReceiverReport(0, report(20_000))
        c.onReceiverReport(500, report(160_000))
        assertEquals(11_200_000, c.tick(500))
    }

    @Test
    fun `late frames are not congestion while others come through on time`() {
        // A phone hotspot: the average jumps by 60 ms from report to report, the fastest frame stays fast.
        val c = BitrateController(config)
        var t = 0L
        while (t <= 20_000) {
            c.onReceiverReport(t, report(if (t % 1_000 == 0L) 25_000 else 85_000, c2rMinUs = 22_000))
            c.tick(t)
            assertTrue(c.appliedBps >= 16_000_000, "fell to ${c.appliedBps} at $t ms")
            t += 500
        }
    }

    @Test
    fun `a queue that shrinks after a cut is not cut again`() {
        val c = BitrateController(config)
        c.tick(0)
        c.onReceiverReport(0, report(20_000))
        c.onReceiverReport(500, report(200_000))
        assertEquals(11_200_000, c.tick(500))
        c.onReceiverReport(1_000, report(150_000))      // still far above the baseline, but draining
        assertNull(c.tick(1_000))
        c.onReceiverReport(1_500, report(90_000))
        assertNull(c.tick(1_500))
    }

    @Test
    fun `a longer route becomes the new baseline`() {
        val c = BitrateController(config)
        var t = 0L
        while (t <= 5_000) { c.onReceiverReport(t, report(20_000)); c.tick(t); t += 500 }
        while (t <= 60_000) { c.onReceiverReport(t, report(90_000)); c.tick(t); t += 500 }
        assertTrue(c.appliedBps > 16_000_000, "stuck at ${c.appliedBps}")
    }

    @Test
    fun `steady high but flat delay is not congestion`() {
        val c = BitrateController(config)
        var t = 0L
        while (t <= 10_000) {
            c.onReceiverReport(t, report(70_000))
            c.tick(t)
            t += 250
        }
        assertTrue(c.appliedBps > 16_000_000)
    }

    @Test
    fun `receiver drops and sender drops are congestion`() {
        val c = BitrateController(config)
        c.onReceiverReport(0, report(20_000, received = 30, dropped = 3))
        assertEquals(11_200_000, c.tick(0))
        c.onSenderDrop()
        assertEquals(7_840_000, c.tick(600))
    }

    @Test
    fun `a still screen's few redraws are not congestion`() {
        val c = BitrateController(config)
        c.tick(0)
        // Two redraws a second: one arrives late and one is dropped.
        c.onReceiverReport(0, report(20_000, received = 1))
        c.onReceiverReport(500, report(120_000, received = 1, dropped = 1))
        assertNull(c.tick(500))
        c.onReceiverReport(1_000, report(30_000, received = 1))
        assertNull(c.tick(1_000))
    }

    @Test
    fun `delays before and after a still screen are not taken together`() {
        val c = BitrateController(config)
        c.tick(0)
        c.onReceiverReport(0, report(20_000))
        c.onReceiverReport(500, report(70_000))
        c.onReceiverReport(1_000, report(20_000, received = 1))
        // Moving again: this is the first late report, not the second in a row.
        c.onReceiverReport(1_500, report(70_000))
        assertNull(c.tick(1_500))
        c.onReceiverReport(2_000, report(80_000))
        assertEquals(11_200_000, c.tick(2_000))
    }

    @Test
    fun `no increase within two seconds after congestion`() {
        val c = BitrateController(config)
        c.onSenderDrop()
        c.tick(0)
        val after = c.appliedBps
        var t = 250L
        while (t < 2_000) { assertNull(c.tick(t)); t += 250 }
        assertEquals(after, c.appliedBps)
    }

    /** Drives congestion until the floor, then returns the time of the last tick. */
    private fun fallToFloor(c: BitrateController): Long {
        var t = 0L
        while (c.appliedBps > config.minBps) {
            c.onSenderDrop()
            c.tick(t)
            t += 500
        }
        return t
    }

    @Test
    fun `short congestion regains most of the earlier rate within seconds`() {
        val c = BitrateController(config)
        var t = fallToFloor(c)
        val end = t + 7_000 // 2 s of stability, then 5 s of recovery
        while (t <= end) { c.tick(t); t += 250 }
        assertTrue(c.appliedBps >= 13_000_000, "recovered only to ${c.appliedBps}")
    }

    @Test
    fun `growth is slow again above the recovery target`() {
        val c = BitrateController(config)
        var t = fallToFloor(c)
        val recovered = t + 7_000
        while (t <= recovered) { c.tick(t); t += 250 }
        val before = c.targetBps
        assertTrue(before >= 13_600_000, "target $before")
        val end = t + 4_000
        while (t < end) { c.tick(t); t += 250 }
        assertTrue(c.targetBps <= before * 1.4, "${c.targetBps} grew too fast from $before")
    }

    @Test
    fun `congestion during recovery lowers the recovery target`() {
        val c = BitrateController(config)
        var t = fallToFloor(c)
        val end = t + 3_500
        while (t <= end) { c.tick(t); t += 250 }
        val atSecondCongestion = c.targetBps
        assertTrue(atSecondCongestion < 13_600_000)
        c.onSenderDrop()
        c.tick(t)
        val stop = t + 3_500 // would pass the earlier rate if the old recovery target still applied
        while (t <= stop) { t += 250; c.tick(t) }
        assertTrue(c.targetBps <= atSecondCongestion, "target ${c.targetBps} above $atSecondCongestion")
    }

    @Test
    fun `reset forgets the recovery target`() {
        val c = BitrateController(config)
        var t = fallToFloor(c)
        c.reset(4_000_000)
        val end = t + 7_000
        while (t <= end) { c.tick(t); t += 250 }
        assertTrue(c.appliedBps < 8_000_000, "applied ${c.appliedBps}")
    }

    @Test
    fun `reset restores the initial state`() {
        val c = BitrateController(config)
        c.onSenderDrop(); c.tick(0)
        c.reset(8_000_000)
        assertEquals(8_000_000, c.appliedBps)
        assertNull(c.tick(10_000))
    }

    @Test
    fun `flat high delay plateau holds bitrate without bufferbloat ramp`() {
        val c = BitrateController(config)
        var t = 0L
        while (t <= 10_000) {
            c.onReceiverReport(t, report(185_000)) // above 160 ms hold threshold, below 240 ms backoff
            c.tick(t)
            t += 250
        }
        assertEquals(16_000_000, c.appliedBps)
    }

    @Test
    fun `very high flat delay backs off gently by mild factor`() {
        val c = BitrateController(config)
        c.onReceiverReport(0, report(260_000)) // above 240 ms backoff threshold
        assertEquals(13_600_000, c.tick(0))    // 16M * 0.85
    }

    @Test
    fun `a lasting rtt rise triggers mild backoff and recovers when latency normalizes`() {
        val c = BitrateController(config)
        c.tick(0)
        c.onRttSample(0, 15_000)               // 15 ms clean baseline
        c.onRttSample(250, 140_000)            // one slow PONG is a sleeping radio
        c.onRttSample(500, 20_000)
        c.tick(500)
        assertEquals(16_000_000, c.appliedBps)
        for (t in 750L..1_250L step 250) c.onRttSample(t, 140_000) // 140 ms three times (> 100 ms & > 2x baseline)
        val afterSpike = c.tick(1_250)
        assertEquals(13_600_000, afterSpike)
        var t = 1_500L
        while (t <= 8_000) {
            if (t % 1_000L == 0L) c.onRttSample(t, 16_000)
            c.tick(t)
            t += 250
        }
        assertTrue(c.appliedBps > 13_600_000, "should recover after RTT normalizes, got ${c.appliedBps}")
    }
}
