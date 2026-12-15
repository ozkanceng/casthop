import Foundation

/// Sharp text once the screen stops (mirrors Android `StillRefresh`).
///
/// While the picture moves, the encoder gets the bit rate the network carries, and the last frame of a scroll is as soft
/// as that rate made it. A still screen delivers no frames, so it would stay like that. When it stops, the encoder gets
/// more bits and the same picture ten times a second (`VideoSource.refine`): each repeat only corrects what is still
/// wrong, and the text is sharp within about a second. Motion brings the network's rate back before its first frame.
///
/// A refresh that cannot start because the network is busy waits (`poll`); it is never given up while the screen stays
/// still. If the extra data turns out to be more than the link carries (`onOverload`), the rate goes back and the repeats
/// continue at the network's own rate. Delay that the refresh itself causes is not the network getting worse:
/// `ignoresCongestion` says when to leave congestion signals out.
public final class StillRefresh: @unchecked Sendable {
    public struct Config: Sendable {
        /// The refresh rate is this many times the network's current rate, within the plan's maximum.
        public var boostFactor = 2.0
        /// A boost smaller than this share above the current rate is not worth a change.
        public var minGain = 1.15
        /// Least time between two refreshes: a blinking caret must not change the encoder's rate all the time.
        public var minIntervalUs: UInt64 = 1_000_000
        /// After motion starts, the refresh data may still be on its way.
        public var graceUs: UInt64 = 500_000

        public init() {}
    }

    private let config: Config
    private let lock = NSLock()
    private var still = false
    private var running = false
    private var overload = false
    private var raised = false
    private var lastStartUs: UInt64?
    private var graceUntilUs: UInt64 = 0

    public init(config: Config = Config()) { self.config = config }

    /// A refresh is under way (the screen is still).
    public var active: Bool { lock.withLock { running } }
    /// This refresh was more than the link carries.
    public var overloaded: Bool { lock.withLock { overload } }

    /// The screen stopped changing; `poll` starts the refresh.
    public func onStill() { lock.withLock { still = true } }

    /// Call when the screen stops and then regularly. `healthy`: the link is up, nothing is waiting and the rate has not
    /// just been cut. Returns the encoder's rate for a refresh that starts now.
    public func poll(nowUs: UInt64, appliedBps: Int64, plan: StreamPlan, healthy: Bool) -> Int64? {
        lock.withLock {
            guard still, !running, healthy else { return nil }
            if let lastStartUs, nowUs < lastStartUs + config.minIntervalUs { return nil }
            // Never above the plan's maximum: it already holds the encoder's limit and the teacher's own maximum.
            let boost = min(max(Int64(Double(appliedBps) * config.boostFactor), plan.startBps), plan.maxBps)
            raised = Double(boost) >= Double(appliedBps) * config.minGain
            lastStartUs = nowUs
            running = true
            overload = false
            return raised ? boost : appliedBps
        }
    }

    /// The refresh fills the link. True if the encoder must go back to the network's rate.
    public func onOverload() -> Bool {
        lock.withLock {
            guard running, !overload else { return false }
            overload = true
            return raised
        }
    }

    /// The screen changes again. True if the encoder still runs at the refresh rate and must be set back.
    public func onMotion(nowUs: UInt64) -> Bool {
        lock.withLock {
            still = false
            return stop(nowUs)
        }
    }

    /// Paused, reconnecting or a new plan: the refresh ends, and starts again if the screen is still the same later.
    public func interrupt(nowUs: UInt64) -> Bool { lock.withLock { stop(nowUs) } }

    private func stop(_ nowUs: UInt64) -> Bool {
        guard running else { return false }
        running = false
        graceUntilUs = nowUs + config.graceUs
        defer { overload = false }
        return raised && !overload
    }

    /// Congestion signals now come from the refresh, not from the network.
    public func ignoresCongestion(nowUs: UInt64) -> Bool { lock.withLock { running || nowUs < graceUntilUs } }
}
