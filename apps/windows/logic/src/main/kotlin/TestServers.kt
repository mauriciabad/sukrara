// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.share.transport.RelayAccess
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * The test build's servers: made-up ones on this PC, named by its arguments (`--relay ws://127.0.0.1:7447`, `--llu http://127.0.0.1:8080`,
 * `--easyview http://127.0.0.1:8768`, which is tools/easyview-fake, `--carelink http://127.0.0.1:8767`, which is tools/carelink-probe/fake.py:
 * by its rule only scheme, host and port of an address change).
 * **It reaches nothing else**: an address of another machine is refused, a service without an address has none (never the real one), and
 * whatever asks for another host all the same is sent to a port of this PC where nothing answers. The release build has none of this.
 */
class TestServers(args: Array<String>) {
    private val given = args.toList().zipWithNext().filter { it.first in NAMES }.toMap()

    val relays: RelayAccess = given["--relay"]?.let { RelayAccess.Local(listOf(here(it, "ws"))) } ?: RelayAccess.Off

    /** Scheme and host with its port. */
    val libreLinkUp: Pair<String, String> = web("--llu")
    val easyView: Pair<String, String> = web("--easyview")
    val careLink: Pair<String, String> = web("--carelink")

    private fun web(name: String) = (given[name]?.let { here(it, "http") } ?: NOWHERE).let { it.substringBefore("://") to it.substringAfter("://") }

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

    companion object {
        val NAMES = setOf("--relay", "--llu", "--easyview", "--carelink")

        /** Discard: nothing listens there. */
        private const val NOWHERE = "http://127.0.0.1:9"

        fun isHere(host: String?) = host in setOf("127.0.0.1", "localhost", "[::1]", "::1")
    }
}
