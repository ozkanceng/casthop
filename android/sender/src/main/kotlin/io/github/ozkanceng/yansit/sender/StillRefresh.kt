package io.github.ozkanceng.yansit.sender

/**
 * Sharp text once the screen stops, as screen sharing does it (WebRTC's quality convergence on a still screen,
 * Chrome Remote Desktop's "top-off").
 *
 * While the picture moves, the encoder gets the bit rate the network carries, and the last frame of a scroll is as
 * soft as that rate made it. So when the screen stops, the encoder gets more bits and the same picture ten times a
 * second ([VideoSource.refine]): each repeat only corrects what is still wrong, and the text becomes sharp within one
 * to two seconds without a visible jump. Motion brings the network's rate back before its first frame is encoded.
 *
 * A sharp still picture leaves the encoder in its finest quantizer, and it only gets coarser by a step per frame: the
 * next scroll would start with frames of 200-400 KB, seconds of data on a weak link. So the refresh ends by settling:
 * a few repeats at next to no bit rate ([Config.settledBps]). They change nothing in the picture, but the encoder
 * becomes thrifty, and the next scroll starts with frames of ordinary size. It stays there until something changes.
 *
 * Not every encoder corrects a repeated picture; some skip it. The size of the repeats tells ([onEncoded]), and such
 * an encoder is asked for one keyframe at the higher rate instead.
 *
 * A refresh that cannot start because the network is busy waits ([poll]); it is never given up while the screen stays
 * still. If the extra data turns out to be more than the link carries ([onOverload]), the rate goes back and the
 * repeats continue at the network's own rate.
 *
 * Delay that the refresh itself causes is not the network getting worse: [ignoresCongestion] says when to leave
 * congestion signals out.
 *
 * Thread-safe.
 */
class StillRefresh(private val config: Config = Config()) {
    data class Config(
        /** The refresh rate is this many times the network's current rate, within the plan's maximum. */
        val boostFactor: Double = 2.0,
        /** A boost smaller than this share above the current rate is not worth a change. */
        val minGain: Double = 1.15,
        /** Least time between two refreshes: a blinking caret must not change the encoder's rate all the time. */
        val minIntervalUs: Long = 1_000_000,
        /** Least time between two keyframes asked for here. */
        val minKeyframeIntervalUs: Long = 3_000_000,
        /** The repeats of this long show whether the encoder corrects the picture... */
        val checkAfterUs: Long = 800_000,
        /** ...namely if they add up to this much; an encoder that skips them sends 100-500 bytes each. */
        val refiningBytes: Long = 5_000,
        /** The text is sharp after this long; then the encoder settles. */
        val refineUs: Long = 3_000_000,
        /** The encoder's rate from then on; the encoder raises it to its own minimum. */
        val settledBps: Long = 10_000,
        /** After motion starts, the refresh data may still be on its way. */
        val graceUs: Long = 500_000,
    )

    /** What the source should do now. */
    data class Step(val bps: Long, val kind: Kind)

    enum class Kind {
        /** Set the rate and repeat the picture often. */
        REFINE,
        /** The same, with a keyframe. */
        KEYFRAME,
        /** The text is sharp: set the (tiny) rate and repeat a few more times. */
        SETTLE,
    }

    private var still = false
    private var startedUs = 0L
    private var lastStartUs = LONG_AGO
    private var lastKeyframeUs = LONG_AGO
    private var graceUntilUs = LONG_AGO
    private var raisedBps: Long? = null
    private var checked = false
    private var bytes = 0L
    /** The encoder was seen correcting a still picture: it never needs a keyframe. */
    private var refines = false
    private var skippedInARow = 0
    private var settleAtUs = 0L

    /** A refresh is under way (the screen is still). */
    @Volatile var active: Boolean = false
        private set

    /** This refresh was more than the link carries; until the screen moves nothing is tried again. */
    @Volatile var overloaded: Boolean = false
        private set

    /** The text is sharp and the encoder has almost no bit rate: before any keyframe, [interrupt] first. */
    @Volatile var settled: Boolean = false
        private set

    /** The screen stopped changing; [poll] starts the refresh. */
    @Synchronized
    fun onStill() {
        still = true
    }

    /**
     * Call when the screen stops and then regularly.
     *
     * @param healthy the link is up, nothing is waiting and the rate has not just been cut
     * @return a step to take now, `null` for nothing to do
     */
    @Synchronized
    fun poll(nowUs: Long, appliedBps: Long, plan: StreamPlan, healthy: Boolean): Step? {
        if (!still) return null
        return if (active) check(nowUs) else begin(nowUs, appliedBps, plan, healthy)
    }

    private fun begin(nowUs: Long, appliedBps: Long, plan: StreamPlan, healthy: Boolean): Step? {
        if (!healthy || nowUs - lastStartUs < config.minIntervalUs) return null
        // Never above the plan's maximum: it already holds the encoder's limit and the teacher's own maximum.
        val boost = minOf(maxOf((appliedBps * config.boostFactor).toLong(), plan.startBps), plan.maxBps)
        raisedBps = boost.takeIf { it >= appliedBps * config.minGain }
        startedUs = nowUs
        lastStartUs = nowUs
        settleAtUs = nowUs + config.refineUs
        bytes = 0
        active = true
        overloaded = false
        // Skipped twice in a row: do not wait for a third time.
        val keyframe = !refines && skippedInARow >= 2 && raisedBps != null && keyframeAllowed(nowUs)
        checked = keyframe
        if (keyframe) lastKeyframeUs = nowUs
        return Step(raisedBps ?: appliedBps, if (keyframe) Kind.KEYFRAME else Kind.REFINE)
    }

    private fun check(nowUs: Long): Step? {
        if (settled) return null
        if (checked) {
            if (nowUs < settleAtUs) return null
            settled = true
            return Step(config.settledBps, Kind.SETTLE)
        }
        if (nowUs - startedUs < config.checkAfterUs) return null
        if (bytes >= config.refiningBytes) {
            refines = true
            skippedInARow = 0
        }
        // Without more bits a keyframe would not be sharper than what the board already shows.
        val bps = raisedBps
        if (refines || overloaded || bps == null) {
            checked = true
            return null
        }
        if (!keyframeAllowed(nowUs)) return null // asks again
        checked = true
        skippedInARow++
        lastKeyframeUs = nowUs
        settleAtUs = nowUs + config.refineUs
        return Step(bps, Kind.KEYFRAME)
    }

    private fun keyframeAllowed(nowUs: Long) = nowUs - lastKeyframeUs >= config.minKeyframeIntervalUs

    /** The encoder put out a frame of [size] bytes. */
    @Synchronized
    fun onEncoded(size: Int) {
        if (active) bytes += size
    }

    /** The refresh fills the link. @return `true` if the encoder must go back to the network's rate. */
    @Synchronized
    fun onOverload(): Boolean {
        if (!active || overloaded || settled) return false
        overloaded = true
        return raisedBps != null
    }

    /** The screen changes again. @return `true` if the encoder runs at another rate than the network's and must be set back. */
    @Synchronized
    fun onMotion(nowUs: Long): Boolean {
        still = false
        return interrupt(nowUs)
    }

    /** Paused, reconnecting or a new plan: the refresh ends, and starts again if the screen is still the same later. */
    @Synchronized
    fun interrupt(nowUs: Long): Boolean {
        if (!active) return false
        active = false
        graceUntilUs = nowUs + config.graceUs
        val changed = settled || (raisedBps != null && !overloaded)
        overloaded = false
        settled = false
        return changed
    }

    /** Congestion signals now come from the refresh, not from the network. */
    @Synchronized
    fun ignoresCongestion(nowUs: Long): Boolean = active || nowUs < graceUntilUs

    private companion object {
        const val LONG_AGO = Long.MIN_VALUE / 2
    }
}
