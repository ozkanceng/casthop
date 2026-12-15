package io.github.ozkanceng.yansit.sender

import io.github.ozkanceng.yansit.protocol.BitrateController
import io.github.ozkanceng.yansit.protocol.Codec
import io.github.ozkanceng.yansit.protocol.ControlMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.max
import kotlin.math.min

/**
 * The control loop ([BitrateController], [CaptureGate], [QualityGovernor], [StreamPlanner]) on a phone hotspot: the
 * tablet and the board are both clients, so every frame crosses the air twice and waits whenever the phone's radio is
 * busy. Time runs in 1 ms steps.
 *
 * The question each test asks: does the loop tell a link that only wobbles from one that is really too slow?
 */
class HotspotLinkSimTest {
    private val encoder = object : VideoEncoderCaps {
        override val name = "c2.sim.hevc.encoder"
        override val codec = Codec.H265
        override val hardware = true
        override val widthAlignment = 2
        override val heightAlignment = 2
        override val bitrateRange = 1L..160_000_000L
        override fun isSupported(width: Int, height: Int, fps: Int) = width <= 1920 && height <= 1088 && fps in 1..60
    }
    private val board = ReceiverDisplay(1920, 1080, 60)

    /**
     * One FIFO queue served at [capacityBps], which stands still for a while now and then.
     *
     * @param stallMs longest standstill; [stallEveryMs] is the mean time between two
     * @param radioWait adds the measured wait of a sleeping Wi-Fi radio ([RADIO_WAIT_MS]); it delays a frame without
     *   using any of the capacity
     * @param inFlightBytes what TCP takes before a write blocks (the send buffer of MirrorSession at about 3 Mbit/s)
     */
    private class Link(
        seed: Long,
        var capacityBps: Long,
        val stallMs: Int,
        val stallEveryMs: Int,
        val radioWait: Boolean = false,
        val inFlightBytes: Int = 64_000,
    ) {
        private class Packet(val captureMs: Long, val bytes: Int, var left: Double)

        private val random = Random(seed)
        private val queue = ArrayDeque<Packet>()
        private val offset = seed * 37
        private var stalledUntil = 0L
        val delaysMs = mutableListOf<Long>()
        var queuedBytes = 0.0
            private set

        /** How long the radio makes a packet wait at [now]; every seed starts elsewhere in the recording. */
        fun waitAt(now: Long): Long = if (radioWait) RADIO_WAIT_MS[((now / 100 + offset) % RADIO_WAIT_MS.size).toInt()] else 0

        fun stallLeft(now: Long): Long = max(0, stalledUntil - now)

        fun push(captureMs: Long, bytes: Int) {
            queue.addLast(Packet(captureMs, bytes, bytes.toDouble()))
            queuedBytes += bytes
        }

        fun step(now: Long) {
            if (now >= stalledUntil && stallMs > 0 && random.nextInt(stallEveryMs) == 0) {
                stalledUntil = now + 1 + random.nextInt(stallMs)
            }
            if (now < stalledUntil) return
            var budget = capacityBps / 8000.0
            while (budget > 0 && queue.isNotEmpty()) {
                val p = queue.first()
                val n = min(budget, p.left)
                p.left -= n
                budget -= n
                queuedBytes -= n
                if (p.left <= 0.0) {
                    queue.removeFirst()
                    delaysMs += now - p.captureMs + BASE_DELAY_MS + waitAt(now)
                }
            }
        }
    }

    private class Result(
        val meanBps: Double,
        val presets: Map<Preset, Double>,
        val end: Preset,
        val widths: Set<Int>,
        val p95DelayMs: Long,
        val meanDelayMs: Double,
        val bpsAt: (Long) -> Long,
    )

    /** Runs [seconds] of scrolling text with a new page every 4 s (one frame many times the usual size). */
    private fun run(seconds: Int, link: Link, from: Preset = Preset.WEAK_NETWORK, at: (Long) -> Unit = {}): Result {
        var preset = from
        fun planFor(p: Preset) = StreamPlanner.plan(1920, 1200, p, board, listOf(encoder))!!
        var plan = planFor(preset)
        var bitrate = BitrateController(BitrateController.Config(plan.startBps, plan.minBps, plan.maxBps))
        val governor = QualityGovernor()
        val random = Random(7)
        val gate = CaptureGate(onCongestion = { bitrate.onSenderDrop() })
        val timeIn = mutableMapOf<Preset, Int>()
        val widths = mutableSetOf(plan.width)
        val history = mutableListOf<Long>()
        val allDelays = mutableListOf<Long>()

        var waiting: Pair<Long, Int>? = null // the one frame the send queue holds
        var writing = false
        var nextFrame = 0.0
        var reported = 0
        var sumBps = 0.0
        val end = seconds * 1000L
        for (now in 0 until end) {
            at(now)
            link.step(now)
            // The writer: a write returns once the rest fits into the send buffer.
            if (writing && link.queuedBytes <= link.inFlightBytes) {
                writing = false
                bitrate.onSenderQueueDelay(waiting?.let { (now - it.first) * 1000 } ?: 0)
            }
            waiting?.takeIf { !writing }?.let {
                link.push(it.first, it.second)
                waiting = null
                writing = true
            }
            if (now >= nextFrame) {
                val w2 = waiting
                val age = if (w2 == null) 0 else (now - w2.first) * 1000
                val open = gate.ready(now * 1000, if (w2 == null) 0 else 1, age, sending = true)
                if (open && w2 == null) {
                    val newPage = now % 4_000 < 1000.0 / plan.fps
                    val mean = bitrate.appliedBps / 8.0 / plan.fps
                    waiting = now to (mean * (0.7 + 0.6 * random.nextDouble()) * (if (newPage) 10 else 1)).toInt()
                }
                nextFrame = max(nextFrame + 1000.0 / plan.fps, now.toDouble())
            }
            if (now % 500 == 499L) {
                val d = link.delaysMs.subList(reported, link.delaysMs.size)
                allDelays += d
                bitrate.onReceiverReport(now, report(d))
                reported = link.delaysMs.size
            }
            if (now % 1000 == 999L) {
                // A PING waits behind what is queued, and the radio sleeps on the way back too.
                val rtt = 2 * BASE_DELAY_MS + (link.queuedBytes * 8000 / link.capacityBps).toLong() + link.stallLeft(now) +
                    link.waitAt(now) + link.waitAt(now + 100)
                bitrate.onRttSample(now, rtt * 1000)
            }
            if (now % 250 == 249L) {
                bitrate.tick(now)
                history += bitrate.appliedBps
                sumBps += bitrate.appliedBps
                timeIn.merge(preset, 1, Int::plus)
                governor.tick(now, bitrate.appliedBps, plan.minBps, plan.maxBps, plan.lastResort)?.let { step ->
                    val next = if (step == QualityStep.DOWN) preset.lower else preset.higher?.takeIf { it >= Preset.BALANCED }
                    if (next == null) {
                        governor.onRejected()
                    } else {
                        preset = next
                        plan = planFor(next)
                        widths += plan.width
                        bitrate = BitrateController(
                            BitrateController.Config(bitrate.appliedBps.coerceIn(plan.minBps, plan.maxBps), plan.minBps, plan.maxBps),
                        )
                        governor.onSwitched(now, step)
                    }
                }
            }
        }
        val ticks = history.size.toDouble()
        val sorted = allDelays.sorted()
        return Result(
            meanBps = sumBps / ticks,
            presets = timeIn.mapValues { it.value / ticks },
            end = preset,
            widths = widths,
            p95DelayMs = sorted[sorted.size * 95 / 100],
            meanDelayMs = sorted.average(),
            bpsAt = { ms -> history[(ms / 250).toInt()] },
        )
    }

    private fun report(delaysMs: List<Long>): ControlMessage.ReceiverReport {
        val n = delaysMs.size.toLong()
        val avg = if (delaysMs.isEmpty()) 0L else (delaysMs.average() * 1000).toLong()
        return ControlMessage.ReceiverReport(
            intervalMs = 500, framesReceived = n, framesRendered = n, framesDropped = 0, bytesReceived = 100_000,
            c2rAvgUs = avg, c2rMinUs = (delaysMs.minOrNull() ?: 0L) * 1000, c2rMaxUs = (delaysMs.maxOrNull() ?: 0L) * 1000,
            c2dAvgUs = avg, decodeBacklog = 0, audioLate = 0,
        )
    }

    @Test
    fun `a fast hotspot that only wobbles keeps full quality`() {
        for (seed in 1L..10L) {
            // 15 Mbit/s is several times what the stream needs; only the waiting time changes.
            val r = run(180, Link(seed, capacityBps = 15_000_000, stallMs = 60, stallEveryMs = 300, radioWait = true))
            val low = r.presets[Preset.ULTRA_LOW] ?: 0.0
            assertEquals(0.0, low, "seed $seed: time in the lowest preset")
            assertTrue(r.meanBps > 3_000_000, "seed $seed: mean rate only ${r.meanBps.toLong() / 1000} kbit/s, ${r.presets}")
        }
    }

    @Test
    fun `a pause of the hotspot every few seconds does not sink the rate`() {
        for (seed in 1L..10L) {
            val r = run(180, Link(seed, capacityBps = 15_000_000, stallMs = 300, stallEveryMs = 4_000, radioWait = true))
            val low = r.presets[Preset.ULTRA_LOW] ?: 0.0
            assertTrue(low < 0.05, "seed $seed: ${(low * 100).toInt()}% of the time in the lowest preset")
            assertTrue(r.meanBps > 2_000_000, "seed $seed: mean rate only ${r.meanBps.toLong() / 1000} kbit/s, ${r.presets}")
        }
    }

    @Test
    fun `a link that is really too slow is found and its delay stays bounded`() {
        for (seed in 1L..10L) {
            // WEAK_NETWORK starts at 1.95 Mbit/s; the link carries 1.2.
            val r = run(90, Link(seed, capacityBps = 1_200_000, stallMs = 40, stallEveryMs = 400))
            assertTrue(r.bpsAt(5_000) < 1_400_000, "seed $seed: still ${r.bpsAt(5_000)} bit/s after 5 s")
            assertTrue(r.meanBps < 1_250_000, "seed $seed: mean ${r.meanBps.toLong()} bit/s")
            assertTrue(r.meanDelayMs < 300, "seed $seed: mean delay ${r.meanDelayMs.toLong()} ms")
        }
    }

    @Test
    fun `a collapse is answered within two seconds and forgotten once it ends`() {
        for (seed in 1L..10L) {
            val link = Link(seed, capacityBps = 12_000_000, stallMs = 40, stallEveryMs = 400)
            val r = run(90, link) { now ->
                if (now == 30_000L) link.capacityBps = 800_000
                if (now == 40_000L) link.capacityBps = 12_000_000
            }
            assertTrue(r.bpsAt(32_500) < r.bpsAt(29_500) * 0.75, "seed $seed: ${r.bpsAt(29_500)} → ${r.bpsAt(32_500)}")
            assertTrue(r.bpsAt(70_000) > 2_000_000, "seed $seed: only ${r.bpsAt(70_000)} bit/s 30 s after the link came back")
        }
    }

    @Test
    fun `the network never shrinks the picture`() {
        val r = run(60, Link(3, capacityBps = 400_000, stallMs = 60, stallEveryMs = 300))
        assertEquals(setOf(1728), r.widths)
        assertEquals(Preset.ULTRA_LOW, r.end)
    }

    private companion object {
        /** Encoding and two quiet trips through the air. */
        const val BASE_DELAY_MS = 20L

        /**
         * Extra waiting time of 1300-byte packets to a phone on a good 5 GHz network (-46 dBm), one every 100 ms,
         * measured on 2026-12-15 (Galaxy S25 Ultra). The phone's radio sleeps between beacons, so the wait climbs to
         * about 60 ms and falls back, over and over, with nothing wrong with the link.
         */
        val RADIO_WAIT_MS: LongArray = (
            "1 16 18 1 1 0 0 4 1 1 1 3 1 4 3 0 1 3 1 1 4 1 1 25 100 2 18 24 0 21 " +
            "19 1 15 19 30 35 33 41 42 69 1 8 26 30 43 47 46 47 45 60 2 0 14 20 43 50 55 1 6 17 " +
            "23 34 46 58 1 12 22 21 19 30 36 36 36 45 40 36 44 37 35 53 1 13 50 5 5 19 25 28 36 29 " +
            "30 11 41 43 25 44 1 39 25 30 40 1 23 34 42 54 0 1 22 24 35 49 1 10 30 29 35 63 1 11 " +
            "26 41 65 2 7 21 25 27 43 48 3 10 20 34 45 50 52 49 3 13 25 44 60 0 6 14 31 44 48 55 " +
            "1 8 29 32 49 1 1 7 29 34 40 65 2 22 1 20 20 30 40 44 47 61 1 4 8 17 32 38 42 45 " +
            "35 32 32 28 43 23 24 24 24 37 22 0 0 8 20 40 23 39 38 43 43 42 48 1 5 29 31 34 37 38 " +
            "69 2 6 3 12 13 39 42 44 45 55 2 1 1 3 5 5 11 14 19 18 22 1 1 13 19 34 49 59 4 " +
            "7 2 1 17 23 45 56 2 8 17 15 18 24 28 40 39 45 50 3 6 8 21 25 23 44 42 57 1 23 24 " +
            "46 51 3 0 4 3 19 19 34 31 32 43 35 35 32 46 1 7 22 36 32 36 37 22 37 26 1 29 26 19"
            ).split(" ").map { it.toLong() }.toLongArray()
    }
}
