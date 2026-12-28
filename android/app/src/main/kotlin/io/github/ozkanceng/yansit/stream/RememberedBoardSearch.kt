package io.github.ozkanceng.yansit.stream

import io.github.ozkanceng.yansit.data.BoardStore
import io.github.ozkanceng.yansit.protocol.client.ConnectFirstResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** What [RememberedBoardSearch] needs from the network. All calls block and end soon after `stop` is cancelled. */
internal interface BoardNetwork {
    /** TLS to all [hosts] at once; only the remembered certificate is accepted. */
    fun connect(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult

    /** The board as mDNS sees it now; `null` if it does not show up in time. */
    fun findByMdns(timeoutMs: Long, stop: AttemptCanceller): DiscoveredBoard?

    /** Every address of the phone hotspot this device is on. Empty on any network that is not surely a hotspot. */
    fun hotspotHosts(): List<String>

    /** Like [connect] for the many addresses of [hotspotHosts]: a few at a time and with a short patience. */
    fun scan(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult

    fun prioritize(hosts: List<String>): List<String>
}

/**
 * One round of finding a remembered board. Its stored address is often out of date: a phone hotspot hands out new
 * addresses (Android 11+: a new subnet too) each time it is turned on, and a school network may have given the old one
 * to another board. So mDNS runs next to the stored addresses, and on a hotspot that carries no multicast the few
 * addresses of that hotspot are tried one by one. Wherever it is found, the board has to show its own certificate.
 */
internal class RememberedBoardSearch(
    private val network: BoardNetwork,
    private val stop: AttemptCanceller,
    private val onStep: (ConnectStep) -> Unit = {},
    /** mDNS found the board here; worth remembering although the connection does not stand yet. */
    private val onAddress: (hosts: List<String>, port: Int) -> Unit = { _, _ -> },
    private val times: Times = Times(),
) {
    data class Times(
        /** A hotspot's multicast and a board's Wi-Fi in power saving can take several seconds to answer. */
        val lookupMs: Long = 8_000,
        /** Lookup after the address seen in the last 45 s failed: the board is usually quick to answer then. */
        val rediscoveryMs: Long = 3_500,
        /** On a hotspot mDNS gets this long before the addresses are tried one by one; it goes on meanwhile. */
        val scanAfterMs: Long = 4_500,
        /** Cold ARP or a board's Wi-Fi waking up. */
        val retryDelayMs: Long = 350,
    )

    data class Outcome(
        val result: ConnectFirstResult,
        val hosts: List<String>,
        val port: Int,
        /** The board was seen at its present address. If not, whatever answered may be another device. */
        val located: Boolean,
        val note: String = "",
    )

    /** [recentlySeen]: [savedHosts] start with an address mDNS saw a moment ago. */
    fun run(savedHosts: List<String>, savedPort: Int, recentlySeen: Boolean): Outcome {
        onStep(ConnectStep.SAVED_ADDRESS)
        val savedRace = stop.child()
        val scanRace = stop.child()
        val lookup = Lookup(if (recentlySeen) times.rediscoveryMs else times.lookupMs) { found ->
            if (ConnectCandidates.abandonsStale(found.hosts, savedHosts)) savedRace.cancel()
            scanRace.cancel()
        }
        try {
            if (!recentlySeen) lookup.start()
            val saved = network.connect(savedHosts, savedPort, savedRace)
            val final = saved is ConnectFirstResult.Connected || (saved as ConnectFirstResult.Failed).incompatible != null
            if (final || stop.cancelled.get()) return Outcome(saved, savedHosts, savedPort, located = final)

            onStep(ConnectStep.SEARCHING_NETWORK)
            if (recentlySeen) lookup.start()
            val scanHosts = network.hotspotHosts()
            var found = lookup.await(if (scanHosts.isEmpty()) Long.MAX_VALUE else times.scanAfterMs)
            if (found == null && scanHosts.isNotEmpty() && !stop.cancelled.get()) {
                val scanned = network.scan(scanHosts, savedPort, scanRace)
                if (scanned is ConnectFirstResult.Connected) {
                    val hosts = BoardStore.mergeHosts(null, listOf(scanned.host), savedHosts)
                    return Outcome(scanned, hosts, savedPort, located = true, note = "tarama:${scanned.host}")
                }
                found = lookup.await(Long.MAX_VALUE)
            }
            if (found == null || stop.cancelled.get()) {
                val note = if (scanHosts.isEmpty()) "mDNS:yok" else "mDNS:yok tarama:yok"
                return Outcome(saved, savedHosts, savedPort, located = false, note = note)
            }

            onStep(ConnectStep.NEW_ADDRESS)
            val fresh = network.prioritize(found.hosts)
            onAddress(fresh, found.port)
            val hosts = BoardStore.mergeHosts(null, fresh, savedHosts)
            var result = network.connect(fresh, found.port, stop)
            if (result is ConnectFirstResult.Failed && result.isSilent() && stop.sleep(times.retryDelayMs)) {
                result = network.connect(hosts, found.port, stop)
            }
            return Outcome(result, hosts, found.port, located = true, note = "mDNS:${fresh.first()}")
        } finally {
            lookup.cancel()
        }
    }

    /** One mDNS search on its own thread. [onFound] runs on that thread. */
    private inner class Lookup(private val timeoutMs: Long, private val onFound: (DiscoveredBoard) -> Unit) {
        private val lookupStop = stop.child()
        private val done = CountDownLatch(1)
        private val result = AtomicReference<DiscoveredBoard?>(null)
        private var startNs = 0L

        fun start() {
            startNs = System.nanoTime()
            Thread({
                try {
                    val found = network.findByMdns(timeoutMs, lookupStop)
                    if (found != null && found.hosts.isNotEmpty()) {
                        result.set(found)
                        onFound(found)
                    }
                } finally {
                    done.countDown()
                }
            }, "mdns-lookup").apply {
                isDaemon = true
                start()
            }
        }

        /** The board as found, waiting until [sinceStartMs] after the start or the end of the search. */
        fun await(sinceStartMs: Long): DiscoveredBoard? {
            val limitMs = minOf(sinceStartMs, timeoutMs + SLACK_MS)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
            try {
                done.await(maxOf(0L, limitMs - elapsedMs), TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            return result.get()
        }

        fun cancel() = lookupStop.cancel()
    }

    private companion object {
        const val SLACK_MS = 500L
    }
}

/** Nothing answered: neither a refusal nor a certificate. */
internal fun ConnectFirstResult.Failed.isSilent(): Boolean =
    incompatible == null && fingerprintMismatch == null && !refused
