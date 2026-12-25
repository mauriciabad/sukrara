// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.sensor.juggluco.lan.HomeNetwork
import app.mauri.sukrara.sensor.juggluco.lan.LanAddress
import app.mauri.sukrara.sensor.juggluco.lan.LanNetwork
import app.mauri.sukrara.share.transport.RelayAccess
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/** The test build's, whatever [args] say; the release build has another one (`src/release`). */
fun serversOf(args: Array<String>): Servers = TestServers(args).also { it.onlyThisPc() }

/**
 * The test build's servers: made-up ones on this PC, named by its arguments (`--relay ws://127.0.0.1:7447`, `--llu http://127.0.0.1:8080`,
 * `--easyview http://127.0.0.1:8768`, which is tools/easyview-fake, `--carelink http://127.0.0.1:8767`, which is tools/carelink-probe/fake.py: by
 * its rule only scheme, host and port of an address change, `--juggluco 192.168.1.23=http://127.0.0.1:8769,192.168.1.77=http://127.0.0.1:8770`:
 * the phones of its home network, tools/juggluco-fake, `--nightscout http://127.0.0.1:8773`: tools/nightscout-fake, where every site is asked,
 * whatever https address was typed, `--dexcom http://127.0.0.1:8772`: tools/dexcom-share-fake).
 * **It reaches nothing else**: an address of another machine is refused, a service without an address has none (never the real one), and
 * whatever asks for another host all the same is sent to a port of this PC where nothing answers. The release build has none of this.
 */
class TestServers(args: Array<String>) : Servers {
    private val given = args.toList().zipWithNext().filter { it.first in NAMES }.toMap()

    override val relays: RelayAccess = given["--relay"]?.let { RelayAccess.Local(listOf(here(it, "ws"))) } ?: RelayAccess.Off

    /** Scheme and host with its port. */
    override val libreLinkUp: Pair<String, String> = web("--llu")
    override val easyView: Pair<String, String> = web("--easyview")
    override val careLink: Pair<String, String> = web("--carelink")

    private fun web(name: String) = (given[name]?.let { here(it, "http") } ?: NOWHERE).let { it.substringBefore("://") to it.substringAfter("://") }

    /** Each phone has an address of a home network, as a real one: this PC's own is none here either. */
    override val home: HomeNetwork =
        MadeUpHome(
            given["--juggluco"].orEmpty().split(',').filter { it.isNotEmpty() }.associate { phone ->
                val at = requireNotNull(LanAddress.of(phone.substringBefore('='))) { "not an address of a home network" }
                at to InetSocketAddress("127.0.0.1", URI(here(phone.substringAfter('='), "http")).port)
            },
        )

    /** Where every Nightscout site is asked. */
    override val nightscout: String = given["--nightscout"]?.let { here(it, "http") } ?: NOWHERE

    /** Dexcom Share, of every region. */
    override val dexcom: String = given["--dexcom"]?.let { here(it, "http") } ?: NOWHERE

    fun onlyThisPc() = ProxySelector.setDefault(OnlyThisPc)

    private fun here(
        address: String,
        scheme: String,
    ): String {
        val u = runCatching { URI(address) }.getOrNull()
        require(u?.scheme == scheme && isHere(u.host) && u.port > 0 && u.rawUserInfo == null && u.path.isNullOrEmpty()) { "not a test server of this PC" }
        return address
    }

    internal object OnlyThisPc : ProxySelector() {
        private val nobody = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9))

        override fun select(uri: URI): List<Proxy> = listOf(if (isHere(uri.host)) Proxy.NO_PROXY else nobody)

        override fun connectFailed(uri: URI?, sa: SocketAddress?, e: IOException?) = Unit
    }

    /** A home network with nothing in it but [phones], each of them a server on this PC. */
    internal class MadeUpHome(private val phones: Map<LanAddress, InetSocketAddress>) : HomeNetwork {
        override fun networks() =
            phones.keys.groupBy { it.ip / NETWORK }.map { (network, there) ->
                val free = (NETWORK - 2 downTo 1).map { network * NETWORK + it }.first { own -> there.none { it.ip == own } }
                LanNetwork(free, 24)
            }

        override fun way(to: LanAddress) = phones[to]
    }

    companion object {
        val NAMES = setOf("--relay", "--llu", "--easyview", "--carelink", "--juggluco", "--nightscout", "--dexcom")

        /** The addresses of a /24. */
        private const val NETWORK = 256L

        /** Discard: nothing listens there. */
        private const val NOWHERE = "http://127.0.0.1:9"

        fun isHere(host: String?) = host in setOf("127.0.0.1", "localhost", "[::1]", "::1")
    }
}
