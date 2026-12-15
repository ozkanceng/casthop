package io.github.ozkanceng.yansit.protocol

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * AIMD bit rate controller (PROTOCOL.md §7.6). Pure logic: time comes from the caller.
 *
 * Signs of congestion: frames waiting or dropped at the sender, frames dropped at the receiver, and a standing queue
 * on the way: even the fastest frame of a report took [Config.standingDelayUs] longer than the fastest of the last
 * [Config.baselineWindowMs], twice in a row.
 *
 * The average delay is not one of them. On a phone hotspot every frame crosses the air twice and waits for radios that
 * sleep or serve someone else, so the average jumps by tens of milliseconds while the link has plenty of room; taking
 * that for congestion kept the rate at the floor and the text on the board soft.
 */
public class BitrateController(private val config: Config) {
    public data class Config(
        val initialBps: Long,
        val minBps: Long,
        val maxBps: Long,
        val decreaseFactor: Double = 0.7,
        /** Gentler decrease for elevated absolute delay plateau or RTT spike before frames are dropped. */
        val mildDecreaseFactor: Double = 0.85,
        /** Her [tickMs]'de çarpan; 250 ms'de 1.02 ≈ saniyede %8. */
        val increaseFactor: Double = 1.02,
        /** Growth per tick while returning to the rate that worked before a congestion episode (≈ 31% per second). */
        val recoveryIncreaseFactor: Double = 1.07,
        /** Share of the pre-congestion rate that is regained quickly; the rest grows at [increaseFactor]. */
        val recoveryTargetRatio: Double = 0.85,
        val tickMs: Long = 250,
        val decreaseHoldMs: Long = 500,
        val stableMsBeforeIncrease: Long = 2000,
        val queueDelayThresholdUs: Long = 50_000,
        /** A report's least capture→receive delay this far above the baseline, twice in a row, is a standing queue. */
        val standingDelayUs: Long = 40_000,
        /** This far above, one report is enough: the link has (almost) stopped. */
        val severeDelayUs: Long = 120_000,
        /** The baseline is the least delay of this window, so it follows a change of route. */
        val baselineWindowMs: Long = 10_000,
        val dropRatioThreshold: Double = 0.05,
        /** Least capture→receive delay of a report above which bitrate stops growing (prevents bufferbloat plateau ramps). */
        val highDelayHoldUs: Long = 160_000,
        /** Least capture→receive delay of a report above which bitrate gently backs off even if it stays flat. */
        val highDelayDecreaseUs: Long = 240_000,
        /** RTT above this AND [rttSpikeFactor]× baseline signals link congestion (e.g. mobile hotspot contention). */
        val highRttThresholdUs: Long = 100_000,
        val rttSpikeFactor: Double = 2.0,
        /** The least RTT of this many samples counts: one slow PONG is a sleeping radio, not a queue. */
        val rttSamples: Int = 3,
        /**
         * A report with fewer frames says nothing about the link: a still screen is redrawn twice a second, and one
         * late frame would read as a standing queue or a 100% drop.
         */
        val minReportFrames: Long = IDLE_REPORT_FRAMES,
        /** Uygulanan değerden en az bu oranda farklıysa kodlayıcıya yeni değer verilir. */
        val applyThresholdRatio: Double = 0.05,
    ) {
        init {
            require(minBps in 1..maxBps && initialBps in minBps..maxBps)
            require(decreaseFactor in 0.1..0.99 && mildDecreaseFactor in decreaseFactor..0.99)
            require(increaseFactor in 1.0..1.5 && rttSamples >= 1)
            require(recoveryIncreaseFactor in increaseFactor..1.5 && recoveryTargetRatio in 0.1..1.0)
        }
    }

    private data class DelayPoint(val atMs: Long, val leastUs: Long)

    private var target: Double = config.initialBps.toDouble()
    private var applied: Long = config.initialBps
    private var lastDecreaseMs: Long = Long.MIN_VALUE / 2
    private var lastCongestionMs: Long = Long.MIN_VALUE / 2
    private var lastTickMs: Long? = null
    private var startMs: Long? = null
    private var queueDelayUs: Long = 0
    private var pendingHardCongestion = false
    private var pendingMildCongestion = false
    /** Least delay of the last report that counted, and how far it was above the baseline; 0 after a still screen. */
    private var lastLeastUs: Long = 0
    private var lastExcessUs: Long = 0
    private var lastReportAtMs: Long = Long.MIN_VALUE / 2
    private var baselineRttUs: Long? = null
    private val recentRttUs = ArrayDeque<Long>()
    private var recoveryTarget: Double = 0.0
    private var falling = false
    /** Rising least delays of the last [Config.baselineWindowMs]; the first one is the baseline. */
    private val baseline = ArrayDeque<DelayPoint>()

    /** Kodlayıcıya son uygulanan (ya da uygulanacak) bit hızı. */
    public val appliedBps: Long get() = applied

    /** The rate went down within the last [windowMs] (the network was congested lately). */
    public fun decreasedWithin(nowMs: Long, windowMs: Long): Boolean = nowMs - lastDecreaseMs < windowMs

    /** Denetleyicinin iç hedefi (uygulanan değerden küçük farklarla ayrışabilir). */
    public val targetBps: Long get() = kotlin.math.round(target).toLong()

    public fun onSenderQueueDelay(delayUs: Long) {
        queueDelayUs = delayUs
    }

    /** Gönderici birikme yüzünden kare attı. */
    public fun onSenderDrop() {
        pendingHardCongestion = true
    }

    /** PING/PONG RTT: mild congestion once even the fastest of the last [Config.rttSamples] is far above the baseline. */
    public fun onRttSample(nowMs: Long, rttUs: Long) {
        if (rttUs <= 0) return
        val base = baselineRttUs
        if (base == null || rttUs < base) {
            baselineRttUs = rttUs
        } else {
            // Very slow upward drift so a permanent route change does not lock an obsolete baseline forever.
            baselineRttUs = (base * 0.99 + rttUs * 0.01).toLong()
        }
        recentRttUs.addLast(rttUs)
        if (recentRttUs.size > config.rttSamples) recentRttUs.removeFirst()
        if (recentRttUs.size < config.rttSamples) return
        val least = recentRttUs.min()
        val ref = baselineRttUs ?: least
        if (least >= config.highRttThresholdUs && (least >= ref * config.rttSpikeFactor || least >= config.highRttThresholdUs * 2.5)) {
            pendingMildCongestion = true
            lastCongestionMs = max(lastCongestionMs, nowMs - config.stableMsBeforeIncrease / 2)
        }
    }

    public fun onReceiverReport(nowMs: Long, report: ControlMessage.ReceiverReport) {
        if (report.framesReceived < config.minReportFrames) {
            // Two reports in a row must both come from a moving picture.
            lastLeastUs = 0
            lastExcessUs = 0
            return
        }
        if (report.framesDropped.toDouble() / report.framesReceived > config.dropRatioThreshold) {
            pendingHardCongestion = true
        }

        val leastUs = report.c2rMinUs
        while (baseline.isNotEmpty() && nowMs - baseline.first().atMs > config.baselineWindowMs) baseline.removeFirst()
        while (baseline.isNotEmpty() && baseline.last().leastUs >= leastUs) baseline.removeLast()
        baseline.addLast(DelayPoint(nowMs, leastUs))

        val excessUs = leastUs - baseline.first().leastUs
        val standing = excessUs > config.standingDelayUs && lastExcessUs > config.standingDelayUs
        if (standing || excessUs > config.severeDelayUs) {
            // A queue that already shrinks needs no further cut, only time: the last one was enough.
            if (leastUs >= lastLeastUs) pendingHardCongestion = true else lastCongestionMs = max(lastCongestionMs, nowMs)
        }
        if (leastUs >= config.highDelayDecreaseUs) pendingMildCongestion = true

        lastLeastUs = leastUs
        lastExcessUs = excessUs
        lastReportAtMs = nowMs
    }

    /** How far even [report]'s fastest frame was above the usual delay; 0 without a baseline. Changes nothing here. */
    public fun delayAboveBaselineUs(report: ControlMessage.ReceiverReport): Long =
        max(0, report.c2rMinUs - (baseline.firstOrNull()?.leastUs ?: report.c2rMinUs))

    /** No growth for [Config.stableMsBeforeIncrease] from now: the link is known to carry no more. */
    public fun holdIncrease(nowMs: Long) {
        lastCongestionMs = max(lastCongestionMs, nowMs)
    }

    /**
     * Periyodik çağrılır ([Config.tickMs] aralığında). Kodlayıcıya uygulanması gereken yeni bit hızını,
     * değişiklik yoksa `null` döndürür.
     */
    public fun tick(nowMs: Long): Long? {
        val start = startMs ?: nowMs.also { startMs = it }
        val elapsedTicks = lastTickMs?.let { ((nowMs - it).toDouble() / config.tickMs).coerceIn(0.0, 8.0) } ?: 1.0
        lastTickMs = nowMs

        val hardCongested = pendingHardCongestion || queueDelayUs > config.queueDelayThresholdUs
        val mildCongested = pendingMildCongestion
        val reportFresh = nowMs - lastReportAtMs <= 1_500
        val holdIncrease = reportFresh && lastLeastUs >= config.highDelayHoldUs
        pendingHardCongestion = false
        pendingMildCongestion = false

        if (hardCongested || mildCongested) {
            lastCongestionMs = nowMs
            if (nowMs - lastDecreaseMs >= config.decreaseHoldMs) {
                // A short Wi-Fi stall can take the rate to the floor. Remember what worked so the picture does not
                // stay soft for many seconds; congestion during recovery lowers this, so a slower link still settles.
                if (!falling) recoveryTarget = target * config.recoveryTargetRatio
                falling = true
                val factor = if (hardCongested) config.decreaseFactor else config.mildDecreaseFactor
                target = max(config.minBps.toDouble(), target * factor)
                lastDecreaseMs = nowMs
            }
        } else if (!holdIncrease && nowMs - max(lastCongestionMs, start) >= config.stableMsBeforeIncrease) {
            falling = false
            target = if (target < recoveryTarget) {
                min(recoveryTarget, target * config.recoveryIncreaseFactor.pow(elapsedTicks))
            } else {
                min(config.maxBps.toDouble(), target * config.increaseFactor.pow(elapsedTicks))
            }
        }

        val next = kotlin.math.round(target).toLong()
        val change = kotlin.math.abs(next - applied).toDouble() / applied
        val atBound = (next == config.minBps || next == config.maxBps) && next != applied
        return if (change >= config.applyThresholdRatio || atBound) {
            applied = next
            next
        } else {
            null
        }
    }

    /** Kullanıcı ön ayar değiştirdiğinde veya akış yeniden başladığında. */
    public fun reset(initialBps: Long = config.initialBps) {
        require(initialBps in config.minBps..config.maxBps)
        target = initialBps.toDouble()
        applied = initialBps
        lastDecreaseMs = Long.MIN_VALUE / 2
        lastCongestionMs = Long.MIN_VALUE / 2
        lastTickMs = null
        startMs = null
        queueDelayUs = 0
        pendingHardCongestion = false
        pendingMildCongestion = false
        lastLeastUs = 0
        lastExcessUs = 0
        lastReportAtMs = Long.MIN_VALUE / 2
        baselineRttUs = null
        recentRttUs.clear()
        recoveryTarget = 0.0
        falling = false
        baseline.clear()
    }

    public companion object {
        /** Frames per receiver report (500 ms) below which the stream counts as a still screen: under 10 fps. */
        public const val IDLE_REPORT_FRAMES: Long = 5
    }
}
