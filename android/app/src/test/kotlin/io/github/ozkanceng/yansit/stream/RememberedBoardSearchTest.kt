package io.github.ozkanceng.yansit.stream

import io.github.ozkanceng.yansit.protocol.Bytes
import io.github.ozkanceng.yansit.protocol.client.ConnectFirstResult
import io.github.ozkanceng.yansit.protocol.client.FingerprintMismatchException
import io.github.ozkanceng.yansit.protocol.client.PinnedSocket
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext

@Timeout(20)
class RememberedBoardSearchTest {
    private val fingerprint = Bytes.fromHex("07".repeat(32))
    private val times = RememberedBoardSearch.Times(lookupMs = 600, rediscoveryMs = 300, scanAfterMs = 150, retryDelayMs = 10)

    /** A network with the board at [boardAt] (null: asleep) and other boards at [otherBoards]; the rest is silent. */
    private inner class FakeNetwork(
        @Volatile var boardAt: String?,
        val otherBoards: Set<String> = emptySet(),
        val mdnsAfterMs: Long? = null,
        val hotspot: List<String> = emptyList(),
        val silentMs: Long = 400,
    ) : BoardNetwork {
        val tried: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())
        @Volatile var scans = 0

        override fun connect(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult {
            tried += hosts
            boardAt?.takeIf { it in hosts }?.let { return connected(it) }
            if (hosts.isNotEmpty() && hosts.all { it in otherBoards }) {
                return ConnectFirstResult.Failed(false, FingerprintMismatchException(fingerprint, fingerprint), null, null)
            }
            stop.sleep(silentMs)
            return ConnectFirstResult.Failed(false, null, null, null)
        }

        override fun findByMdns(timeoutMs: Long, stop: AttemptCanceller): DiscoveredBoard? {
            val wait = mdnsAfterMs?.takeIf { it < timeoutMs }
            if (!stop.sleep(wait ?: timeoutMs) || wait == null) return null
            return boardAt?.let { DiscoveredBoard("Tahta", listOf(it), PORT, fingerprint) }
        }

        override fun hotspotHosts() = hotspot

        override fun scan(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult {
            scans++
            return connect(hosts, port, stop)
        }

        override fun prioritize(hosts: List<String>) = hosts
    }

    private fun connected(host: String): ConnectFirstResult.Connected {
        val socket = SSLContext.getDefault().socketFactory.createSocket()
        val pinned = PinnedSocket::class.java.constructors.first { it.parameterCount == 2 }.newInstance(socket, fingerprint)
        return ConnectFirstResult.Connected(host, pinned as PinnedSocket)
    }

    private fun RememberedBoardSearch.Outcome.host() = (result as? ConnectFirstResult.Connected)?.host

    @Test
    fun savedAddressStillRight() {
        val steps = mutableListOf<ConnectStep>()
        val out = RememberedBoardSearch(FakeNetwork(SAVED), AttemptCanceller(), steps::add, times = times).run(listOf(SAVED), PORT, false)
        assertEquals(SAVED, out.host())
        assertEquals(listOf(ConnectStep.SAVED_ADDRESS), steps)
    }

    @Test
    fun hotspotWithANewSubnetIsFoundWithoutWaitingForTheOldAddress() {
        val network = FakeNetwork(NEW, mdnsAfterMs = 50, silentMs = 5_000)
        val steps = mutableListOf<ConnectStep>()
        var stored: List<String>? = null
        val start = System.nanoTime()
        val out = RememberedBoardSearch(network, AttemptCanceller(), steps::add, { hosts, _ -> stored = hosts }, times)
            .run(listOf(SAVED), PORT, false)
        assertEquals(NEW, out.host())
        assertEquals(listOf(NEW, SAVED), out.hosts)
        assertEquals(listOf(NEW), stored)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000, "the old address was waited for")
        assertEquals(listOf(ConnectStep.SAVED_ADDRESS, ConnectStep.SEARCHING_NETWORK, ConnectStep.NEW_ADDRESS), steps)
    }

    @Test
    fun anotherBoardAtTheOldAddressDoesNotEndTheSearch() {
        val out = RememberedBoardSearch(FakeNetwork(NEW, setOf(SAVED), mdnsAfterMs = 300), AttemptCanceller(), times = times)
            .run(listOf(SAVED), PORT, false)
        assertEquals(NEW, out.host())
    }

    @Test
    fun anotherBoardAtTheOldAddressLeavesTheBoardNotLocated() {
        val out = RememberedBoardSearch(FakeNetwork(null, setOf(SAVED)), AttemptCanceller(), times = times)
            .run(listOf(SAVED), PORT, false)
        assertFalse(out.located)
        val error = connectError(out.result as ConnectFirstResult.Failed, !out.located, true)
        assertEquals(1_000L, ConnectRetry.pauseMs(error, 45_000, !out.located))
    }

    @Test
    fun boardThatWakesUpLateIsReachedInALaterRound() {
        val network = FakeNetwork(null, mdnsAfterMs = 100)
        var rounds = 0
        var out: RememberedBoardSearch.Outcome
        do {
            if (++rounds == 3) network.boardAt = NEW
            out = RememberedBoardSearch(network, AttemptCanceller(), times = times).run(listOf(SAVED), PORT, false)
            val failed = out.result as? ConnectFirstResult.Failed ?: break
            // 13 s a round: the second one already ended after the 15 s that "another network" used to get.
            val error = connectError(failed, !out.located, sharesSubnet = false)
            assertEquals(MirrorError.DIFFERENT_NETWORK, error)
            val pause = ConnectRetry.pauseMs(error, rounds * 13_000L, !out.located)
        } while (pause != null && rounds < 5)
        assertEquals(3, rounds)
        assertEquals(NEW, out.host())
    }

    @Test
    fun hotspotWithoutMdnsIsScanned() {
        val network = FakeNetwork(NEW, hotspot = listOf("10.9.8.1", NEW))
        val out = RememberedBoardSearch(network, AttemptCanceller(), times = times).run(listOf(SAVED), PORT, false)
        assertEquals(NEW, out.host())
        assertEquals(listOf(NEW, SAVED), out.hosts)
        assertTrue(out.located)
    }

    @Test
    fun otherNetworksAreNeverScanned() {
        val network = FakeNetwork(NEW)
        val out = RememberedBoardSearch(network, AttemptCanceller(), times = times).run(listOf(SAVED), PORT, false)
        assertNull(out.host())
        assertEquals(0, network.scans)
        assertEquals(listOf(listOf(SAVED)), network.tried)
    }

    @Test
    fun mdnsAnswerDuringTheScanEndsIt() {
        // The board is on the hotspot, but not among the scanned addresses.
        val network = FakeNetwork(NEW, mdnsAfterMs = 550, hotspot = listOf("10.9.8.1"), silentMs = 450)
        val out = RememberedBoardSearch(network, AttemptCanceller(), times = times).run(listOf(SAVED), PORT, false)
        assertEquals(NEW, out.host())
        assertEquals(1, network.scans)
    }

    @Test
    fun cancellingEndsTheRoundAtOnce() {
        val stop = AttemptCanceller()
        val ended = AtomicBoolean(false)
        val slow = RememberedBoardSearch.Times(lookupMs = 30_000)
        val worker = Thread {
            RememberedBoardSearch(FakeNetwork(null, silentMs = 100), stop, times = slow).run(listOf(SAVED), PORT, false)
            ended.set(true)
        }.apply { start() }
        Thread.sleep(300)
        stop.cancel()
        worker.join(2_000)
        assertTrue(ended.get())
    }

    private companion object {
        const val SAVED = "192.168.43.20"
        const val NEW = "10.9.8.7"
        const val PORT = 47800
    }
}
