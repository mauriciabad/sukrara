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
 * `--nightscout http://127.0.0.1:8773`: tools/nightscout-fake, where every site is asked, whatever https address was typed;
 * `--dexcom http://127.0.0.1:8772`: tools/dexcom-share-fake).
 * **It reaches nothing else**: an address of another machine is refused, a service without an address has none (never the real one), and
 * whatever asks for another host all the same is sent to a port of this PC where nothing answers. The release build has none of this.
 */
class TestServers(args: Array<String>) {
    private val given = args.toList().zipWithNext().filter { it.first in NAMES }.toMap()

    val relays: RelayAccess = given["--relay"]?.let { RelayAccess.Local(listOf(here(it, "ws"))) } ?: RelayAccess.Off

    /** Scheme and host with its port. */
    val libreLinkUp: Pair<String, String> = (given["--llu"]?.let { here(it, "http") } ?: NOWHERE).let { it.substringBefore("://") to it.substringAfter("://") }

    /** Where every Nightscout site is asked. */
    val nightscout: String = given["--nightscout"]?.let { here(it, "http") } ?: NOWHERE

    /** Dexcom Share, of every region. */
    val dexcom: String = given["--dexcom"]?.let { here(it, "http") } ?: NOWHERE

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
        val NAMES = setOf("--relay", "--llu", "--nightscout", "--dexcom")

        /** Discard: nothing listens there. */
        private const val NOWHERE = "http://127.0.0.1:9"

        fun isHere(host: String?) = host in setOf("127.0.0.1", "localhost", "[::1]", "::1")
    }
}
