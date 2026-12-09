package io.github.ozkanceng.yansit.sender

/**
 * Sharp text once the screen stops, as screen sharing does it (WebRTC's quality convergence on a still screen,
 * Chrome Remote Desktop's "top-off").
 *
 * While the picture moves, the encoder gets the bit rate the network carries, and the last frame of a scroll is as
 * soft as that rate made it. Without help it would stay on the board like that: a still screen only sends tiny
 * repeats ([VideoSource] redraws), which the encoder skips. So when the screen stops, the picture goes out again as
 * one keyframe with more bits, and the encoder keeps that rate while nothing changes. Only the rare repeats and the
 * periodic keyframe use it, so the network barely notices. Motion brings the network's rate back before its first
 * frame is encoded.
 *
 * Network congestion signals that the refresh frame itself causes (a moment of queueing behind a large keyframe) are
 * not the network getting worse: [ignoresCongestion] says when to leave them out.
 */
class StillRefresh(private val config: Config = Config()) {
    data class Config(
        /** The refresh rate is this many times the network's current rate, within the plan's maximum. */
        val boostFactor: Double = 2.0,
        /** A boost smaller than this share above the current rate is not worth a keyframe. */
        val minGain: Double = 1.15,
        /** At most one refresh this often: a blinking caret must not turn into a keyframe storm. */
        val minIntervalUs: Long = 3_000_000,
        /** After motion starts, the refresh frame may still be on its way. */
        val graceUs: Long = 500_000,
    )

    private var lastRefreshUs = Long.MIN_VALUE / 2
    private var graceUntilUs = Long.MIN_VALUE / 2

    /** The encoder runs at the refresh rate (the screen is still). */
    @Volatile var active: Boolean = false
        private set

    /**
     * The screen stopped changing.
     *
     * @param healthy the link is up and has not been congested lately; a struggling network gets no extra data
     * @return the bit rate for the refresh keyframe, or `null` for no refresh now
     */
    @Synchronized
    fun onStill(nowUs: Long, appliedBps: Long, plan: StreamPlan, healthy: Boolean): Long? {
        if (active || !healthy) return null
        if (nowUs - lastRefreshUs < config.minIntervalUs) return null
        // Never above the plan's maximum: it already holds the encoder's limit and the teacher's own maximum.
        val boost = minOf(maxOf((appliedBps * config.boostFactor).toLong(), plan.startBps), plan.maxBps)
        if (boost < appliedBps * config.minGain) return null
        lastRefreshUs = nowUs
        active = true
        return boost
    }

    /** The screen changes again. @return `true` if the encoder still runs at the refresh rate and must be set back. */
    @Synchronized
    fun onMotion(nowUs: Long): Boolean {
        if (!active) return false
        active = false
        graceUntilUs = nowUs + config.graceUs
        return true
    }

    /** Congestion signals now come from the refresh frame, not from the network. */
    fun ignoresCongestion(nowUs: Long): Boolean = active || nowUs < graceUntilUs
}
