package io.github.ozkanceng.yansit.stream

import android.content.Context
import android.util.Log
import io.github.ozkanceng.yansit.protocol.Bytes
import io.github.ozkanceng.yansit.protocol.client.ConnectFirstResult
import io.github.ozkanceng.yansit.protocol.client.PinnedTls

private const val TAG = "YansitMirror"

internal class AndroidBoardNetwork(
    private val context: Context,
    private val fingerprint: Bytes,
    private val race: (hosts: List<String>, port: Int, stop: AttemptCanceller) -> ConnectFirstResult,
) : BoardNetwork {
    override fun connect(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult =
        race(hosts, port, stop)

    override fun findByMdns(timeoutMs: Long, stop: AttemptCanceller): DiscoveredBoard? = try {
        BoardDiscovery(context).findByFingerprint(
            fingerprint = fingerprint,
            timeoutMs = timeoutMs,
            cancelSignal = stop.cancelled,
            onRegisterCancel = stop::registerCancel,
        )
    } catch (e: RuntimeException) {
        Log.w(TAG, "mDNS araması", e)
        null
    }

    override fun hotspotHosts(): List<String> = NetworkDiagnostics.hotspotHosts(context)

    override fun scan(hosts: List<String>, port: Int, stop: AttemptCanceller): ConnectFirstResult {
        Log.i(TAG, "hotspot'ta tahta aranıyor: ${hosts.size} adres, port $port")
        val factory = NetworkDiagnostics.socketFactoryFor(context, hosts.first())
        return PinnedTls.connectFirst(
            hosts = hosts,
            port = port,
            expectedFingerprint = fingerprint,
            connectTimeoutMs = SCAN_CONNECT_TIMEOUT_MS,
            handshakeTimeoutMs = SCAN_HANDSHAKE_TIMEOUT_MS,
            socketFactoryProvider = { factory },
            cancelSignal = stop.cancelled,
            maxParallel = SCAN_PARALLEL,
            onRegisterSocket = stop::registerSocket,
        )
    }

    override fun prioritize(hosts: List<String>): List<String> = NetworkDiagnostics.prioritizeHosts(context, hosts)

    private companion object {
        /** Long enough for one repeated SYN (after 1 s) to a board whose Wi-Fi sleeps. */
        const val SCAN_CONNECT_TIMEOUT_MS = 1_200
        const val SCAN_HANDSHAKE_TIMEOUT_MS = 3_000

        /** 254 addresses in about 5 s. */
        const val SCAN_PARALLEL = 64
    }
}
