import Foundation

/// AIMD bitrate controller (PROTOCOL.md §7.6). Pure logic: time comes from the caller.
///
/// Signs of congestion: frames waiting or dropped at the sender, frames dropped at the receiver, and a standing queue on
/// the way: even the fastest frame of a report took `standingDelayUs` longer than the fastest of the last
/// `baselineWindowMs`, twice in a row.
///
/// The average delay is not one of them. On a phone hotspot every frame crosses the air twice and waits for radios that
/// sleep or serve someone else, so the average jumps by tens of milliseconds while the link has plenty of room; taking
/// that for congestion kept the rate at the floor and the text on the board soft.
public final class BitrateController {
    public struct Config {
        public var initialBps: Int64
        public var minBps: Int64
        public var maxBps: Int64
        public var decreaseFactor = 0.7
        /// Gentler decrease for elevated absolute delay plateau or RTT spike before frames are dropped.
        public var mildDecreaseFactor = 0.85
        /// Per tick; 1.02 every 250 ms is about 8% per second.
        public var increaseFactor = 1.02
        /// Growth per tick back towards the rate that worked before congestion (about 31% per second).
        public var recoveryIncreaseFactor = 1.07
        /// Share of the earlier rate that is regained quickly.
        public var recoveryTargetRatio = 0.85
        public var tickMs: Int64 = 250
        public var decreaseHoldMs: Int64 = 500
        public var stableMsBeforeIncrease: Int64 = 2000
        public var queueDelayThresholdUs: Int64 = 50_000
        /// A report's least capture→receive delay this far above the baseline, twice in a row, is a standing queue.
        public var standingDelayUs: Int64 = 40_000
        /// This far above, one report is enough: the link has (almost) stopped.
        public var severeDelayUs: Int64 = 120_000
        /// The baseline is the least delay of this window, so it follows a change of route.
        public var baselineWindowMs: Int64 = 10_000
        public var dropRatioThreshold = 0.05
        /// Least capture→receive delay of a report above which bitrate stops growing (prevents bufferbloat plateau ramps).
        public var highDelayHoldUs: Int64 = 160_000
        /// Least capture→receive delay of a report above which bitrate gently backs off even if it stays flat.
        public var highDelayDecreaseUs: Int64 = 240_000
        /// RTT above this AND `rttSpikeFactor`× baseline signals link congestion (e.g. mobile hotspot contention).
        public var highRttThresholdUs: Int64 = 100_000
        public var rttSpikeFactor = 2.0
        /// The least RTT of this many samples counts: one slow PONG is a sleeping radio, not a queue.
        public var rttSamples = 3
        /// A report with fewer frames says nothing about the link: a still screen is redrawn a few times a second,
        /// and one late frame would read as a standing queue or a 100% drop.
        public var minReportFrames = BitrateController.idleReportFrames
        /// A new value goes to the encoder only if it differs from the applied one by this ratio.
        public var applyThresholdRatio = 0.05

        public init(initialBps: Int64, minBps: Int64, maxBps: Int64) {
            precondition(minBps >= 1 && minBps <= maxBps && initialBps >= minBps && initialBps <= maxBps)
            self.initialBps = initialBps
            self.minBps = minBps
            self.maxBps = maxBps
        }
    }

    private struct DelayPoint {
        let atMs: Int64
        let leastUs: Int64
    }

    private static let longAgo = Int64.min / 2

    /// Frames per receiver report (500 ms) below which the stream counts as a still screen: under 10 fps.
    public static let idleReportFrames: UInt32 = 5

    private let config: Config
    private var target: Double
    public private(set) var appliedBps: Int64
    private var lastDecreaseMs = longAgo
    private var lastCongestionMs = longAgo
    private var lastTickMs: Int64?
    private var startMs: Int64?
    private var queueDelayUs: Int64 = 0
    private var pendingHardCongestion = false
    private var pendingMildCongestion = false
    /// Least delay of the last report that counted, and how far it was above the baseline; 0 after a still screen.
    private var lastLeastUs: Int64 = 0
    private var lastExcessUs: Int64 = 0
    private var lastReportAtMs = longAgo
    private var baselineRttUs: Int64?
    private var recentRttUs: [Int64] = []
    private var recoveryTarget = 0.0
    private var falling = false
    /// Rising least delays of the last `baselineWindowMs`; the first one is the baseline.
    private var baseline: [DelayPoint] = []

    public init(config: Config) {
        self.config = config
        target = Double(config.initialBps)
        appliedBps = config.initialBps
    }

    public var targetBps: Int64 { Int64(target.rounded()) }

    public func onSenderQueueDelay(_ delayUs: Int64) { queueDelayUs = delayUs }

    /// The sender dropped frames because of a backlog.
    public func onSenderDrop() { pendingHardCongestion = true }

    /// PING/PONG RTT: mild congestion once even the fastest of the last `rttSamples` is far above the baseline.
    public func onRttSample(nowMs: Int64, rttUs: Int64) {
        guard rttUs > 0 else { return }
        if let base = baselineRttUs {
            baselineRttUs = rttUs < base ? rttUs : Int64(Double(base) * 0.99 + Double(rttUs) * 0.01)
        } else {
            baselineRttUs = rttUs
        }
        recentRttUs.append(rttUs)
        if recentRttUs.count > config.rttSamples { recentRttUs.removeFirst() }
        guard recentRttUs.count == config.rttSamples, let least = recentRttUs.min() else { return }
        let ref = baselineRttUs ?? least
        if least >= config.highRttThresholdUs &&
            (Double(least) >= Double(ref) * config.rttSpikeFactor || Double(least) >= Double(config.highRttThresholdUs) * 2.5)
        {
            pendingMildCongestion = true
            lastCongestionMs = max(lastCongestionMs, nowMs - config.stableMsBeforeIncrease / 2)
        }
    }

    public func onReceiverReport(nowMs: Int64, report: ReceiverReport) {
        guard report.framesReceived >= config.minReportFrames else {
            // Two reports in a row must both come from a moving picture.
            lastLeastUs = 0
            lastExcessUs = 0
            return
        }
        if Double(report.framesDropped) / Double(report.framesReceived) > config.dropRatioThreshold {
            pendingHardCongestion = true
        }

        let leastUs = Int64(report.c2rMinUs)
        baseline.removeAll { nowMs - $0.atMs > config.baselineWindowMs }
        while let last = baseline.last, last.leastUs >= leastUs { baseline.removeLast() }
        baseline.append(DelayPoint(atMs: nowMs, leastUs: leastUs))

        let excessUs = leastUs - baseline[0].leastUs
        let standing = excessUs > config.standingDelayUs && lastExcessUs > config.standingDelayUs
        if standing || excessUs > config.severeDelayUs {
            // A queue that already shrinks needs no further cut, only time: the last one was enough.
            if leastUs >= lastLeastUs { pendingHardCongestion = true } else { lastCongestionMs = max(lastCongestionMs, nowMs) }
        }
        if leastUs >= config.highDelayDecreaseUs { pendingMildCongestion = true }

        lastLeastUs = leastUs
        lastExcessUs = excessUs
        lastReportAtMs = nowMs
    }

    /// How far even the report's fastest frame was above the usual delay; 0 without a baseline. Changes nothing here.
    public func delayAboveBaselineUs(_ report: ReceiverReport) -> Int64 {
        let leastUs = Int64(report.c2rMinUs)
        return max(0, leastUs - (baseline.first?.leastUs ?? leastUs))
    }

    /// The rate went down within the last `windowMs`: the network was congested lately.
    public func decreased(nowMs: Int64, withinMs windowMs: Int64) -> Bool { nowMs - lastDecreaseMs < windowMs }

    /// No growth for `stableMsBeforeIncrease` from now: the link is known to carry no more.
    public func holdIncrease(nowMs: Int64) { lastCongestionMs = max(lastCongestionMs, nowMs) }

    /// Runs every `tickMs`. Returns a bitrate to give to the encoder, or nil if nothing changes.
    public func tick(nowMs: Int64) -> Int64? {
        if startMs == nil { startMs = nowMs }
        let start = startMs ?? nowMs
        let elapsedTicks = lastTickMs.map { min(max(Double(nowMs - $0) / Double(config.tickMs), 0), 8) } ?? 1
        lastTickMs = nowMs

        let hardCongested = pendingHardCongestion || queueDelayUs > config.queueDelayThresholdUs
        let mildCongested = pendingMildCongestion
        let reportFresh = nowMs - lastReportAtMs <= 1_500
        let holdIncrease = reportFresh && lastLeastUs >= config.highDelayHoldUs
        pendingHardCongestion = false
        pendingMildCongestion = false

        if hardCongested || mildCongested {
            lastCongestionMs = nowMs
            if nowMs - lastDecreaseMs >= config.decreaseHoldMs {
                // A short stall can reach the floor. Remember what worked; congestion during recovery lowers this.
                if !falling { recoveryTarget = target * config.recoveryTargetRatio }
                falling = true
                let factor = hardCongested ? config.decreaseFactor : config.mildDecreaseFactor
                target = max(Double(config.minBps), target * factor)
                lastDecreaseMs = nowMs
            }
        } else if !holdIncrease && nowMs - max(lastCongestionMs, start) >= config.stableMsBeforeIncrease {
            falling = false
            if target < recoveryTarget {
                target = min(recoveryTarget, target * pow(config.recoveryIncreaseFactor, elapsedTicks))
            } else {
                target = min(Double(config.maxBps), target * pow(config.increaseFactor, elapsedTicks))
            }
        }

        let next = Int64(target.rounded())
        let change = abs(Double(next - appliedBps)) / Double(appliedBps)
        let atBound = (next == config.minBps || next == config.maxBps) && next != appliedBps
        guard change >= config.applyThresholdRatio || atBound else { return nil }
        appliedBps = next
        return next
    }

    public func reset(initialBps: Int64? = nil) {
        let value = initialBps ?? config.initialBps
        precondition(value >= config.minBps && value <= config.maxBps)
        target = Double(value)
        appliedBps = value
        lastDecreaseMs = Self.longAgo
        lastCongestionMs = Self.longAgo
        lastTickMs = nil
        startMs = nil
        queueDelayUs = 0
        pendingHardCongestion = false
        pendingMildCongestion = false
        lastLeastUs = 0
        lastExcessUs = 0
        lastReportAtMs = Self.longAgo
        baselineRttUs = nil
        recentRttUs.removeAll()
        recoveryTarget = 0
        falling = false
        baseline.removeAll()
    }
}
