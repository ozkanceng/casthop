package io.github.ozkanceng.yansit.stream

/** Which addresses a remembered board is tried at. */
internal object ConnectCandidates {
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
