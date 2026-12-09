package io.github.ozkanceng.yansit.stream

import io.github.ozkanceng.yansit.data.BoardStore

/**
 * Which addresses a remembered board is tried at. A phone hotspot hands out new addresses (Android 11+: a new
 * subnet too) each time it is turned on, so the stored ones are often stale on the first tap; whatever mDNS saw last
 * (the live cache, the store the passive scan updates) goes first.
 */
internal object ConnectCandidates {
    /** Candidate hosts and port: live mDNS answer first, then the stored record, then what was tried already. */
    fun refresh(
        liveHosts: List<String>?,
        livePort: Int?,
        storedHosts: List<String>?,
        storedPort: Int?,
        current: List<String>,
        currentPort: Int,
    ): Pair<List<String>, Int> {
        val merged = BoardStore.mergeHosts(null, liveHosts.orEmpty(), BoardStore.mergeHosts(null, storedHosts.orEmpty(), current))
        val port = livePort ?: storedPort ?: currentPort
        return merged to port
    }

    /**
     * mDNS found the board at none of the addresses being tried: waiting for those (a 4 s connect timeout each on a
     * stale lease) is pointless, the new ones are tried at once.
     */
    fun abandonsStale(found: List<String>, tried: List<String>): Boolean {
        val triedSet = tried.map { it.trim() }.toSet()
        val fresh = found.map { it.trim() }.filter { it.isNotEmpty() }
        return fresh.isNotEmpty() && fresh.none { it in triedSet }
    }
}
