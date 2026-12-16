package io.github.ozkanceng.yansit.stream

/**
 * How long the app keeps trying to reach a board by itself. A board's Wi-Fi asleep between lessons, a hotspot that was
 * just turned on or a CastHop that is still starting often answers only after several seconds; one failed round must not
 * end in an error the teacher has to tap away.
 *
 * Only for attempts that ended before the board saw the code or QR token: these work once.
 */
internal object ConnectRetry {
    /** No answer at all: the board may still be waking up. */
    const val SILENT_WINDOW_MS = 60_000L

    /** A clear answer (port closed, another network): the teacher has something to do and should hear it soon. */
    const val CLEAR_WINDOW_MS = 15_000L

    private const val PAUSE_MS = 1_000L

    /** Pause before the next attempt, or null when [error] should be shown now. */
    fun pauseMs(error: MirrorError, elapsedMs: Long): Long? {
        val window = when (error) {
            MirrorError.UNREACHABLE, MirrorError.CLIENT_ISOLATION -> SILENT_WINDOW_MS
            MirrorError.REFUSED, MirrorError.DIFFERENT_NETWORK -> CLEAR_WINDOW_MS
            else -> return null
        }
        return PAUSE_MS.takeIf { elapsedMs + it < window }
    }
}
