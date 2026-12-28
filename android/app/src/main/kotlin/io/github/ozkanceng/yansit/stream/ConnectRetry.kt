package io.github.ozkanceng.yansit.stream

import io.github.ozkanceng.yansit.protocol.client.ConnectFirstResult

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

    /**
     * Pause before the next attempt, or null when [error] should be shown now. [notLocated]: a remembered board that has
     * shown up nowhere yet. Then "another network" only tells where it used to be, and it may still be waking up.
     */
    fun pauseMs(error: MirrorError, elapsedMs: Long, notLocated: Boolean = false): Long? {
        val window = when (error) {
            MirrorError.UNREACHABLE, MirrorError.CLIENT_ISOLATION -> SILENT_WINDOW_MS
            MirrorError.DIFFERENT_NETWORK -> if (notLocated) SILENT_WINDOW_MS else CLEAR_WINDOW_MS
            MirrorError.REFUSED -> CLEAR_WINDOW_MS
            else -> return null
        }
        return PAUSE_MS.takeIf { elapsedMs + it < window }
    }
}

/** Why no address answered as the board. [notLocated] as in [ConnectRetry.pauseMs]; [sharesSubnet] `null`: unknown. */
internal fun connectError(failed: ConnectFirstResult.Failed, notLocated: Boolean, sharesSubnet: Boolean?): MirrorError = when {
    // Another board got the old address (DHCP); the one that was asked for has not been found.
    failed.fingerprintMismatch != null && notLocated -> MirrorError.UNREACHABLE
    failed.fingerprintMismatch != null -> MirrorError.WRONG_BOARD
    failed.incompatible != null -> MirrorError.INCOMPATIBLE
    failed.refused -> MirrorError.REFUSED
    sharesSubnet == false -> MirrorError.DIFFERENT_NETWORK
    sharesSubnet == true -> MirrorError.CLIENT_ISOLATION
    else -> MirrorError.UNREACHABLE
}
