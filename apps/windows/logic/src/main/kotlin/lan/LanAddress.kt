// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco.lan

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException

/**
 * The web server of a phone with Juggluco: an IPv4 address of a home network ([isHome]) and its port. There is no other one, so
 * whatever takes a [LanAddress] can't be sent anywhere else. A name is never one: it could lead anywhere.
 */
data class LanAddress(
    val ip: Long,
    val port: Int = PORT,
) {
    init {
        require(isHome(ip) && port in PORTS) { "not an address of a home network" }
    }

    private val host get() = Array(4) { ip shr (24 - 8 * it) and 255 }.joinToString(".")

    /** As a person sees and types it: with its port only when it isn't Juggluco's own. */
    override fun toString() = if (port == PORT) host else "$host:$port"

    val url get() = "http://$host:$port"

    companion object {
        /** Juggluco's own. */
        const val PORT = 17580
        private val PORTS = 1..65_535

        /** The ranges of home networks (RFC 1918): 10/8, 172.16/12, 192.168/16. */
        fun isHome(ip: Long) = ip shr 24 == 10L || ip shr 20 == 0xAC1L || ip shr 16 == 0xC0A8L

        fun of(
            ip: Long,
            port: Int = PORT,
        ): LanAddress? = if (isHome(ip) && port in PORTS) LanAddress(ip, port) else null

        /** `192.168.1.23`, with `:port` or not; null for anything else, a public address and another way to write a number too. */
        fun of(typed: String): LanAddress? {
            val parts = typed.trim().split(':')
            if (parts.size > 2) return null
            val port = if (parts.size == 1) PORT else number(parts[1], 5)
            val ip = ipOf(parts[0])
            return if (ip == null || port == null) null else of(ip, port)
        }

        /** Four plain numbers. */
        fun ipOf(text: String): Long? {
            val numbers = text.split('.').map { n -> number(n, 3)?.takeIf { it <= 255 } ?: return null }
            return if (numbers.size == 4) numbers.fold(0L) { ip, n -> ip shl 8 or n.toLong() } else null
        }

        fun ipOf(address: Inet4Address): Long = address.address.fold(0L) { ip, b -> ip shl 8 or (b.toLong() and 255) }

        fun inet(ip: Long): InetAddress = InetAddress.getByAddress(ByteArray(4) { (ip shr (24 - 8 * it)).toByte() })

        /** Written in no other way: with a zero before it some programs read 8 for 010. */
        private fun number(
            text: String,
            most: Int,
        ): Int? = text.takeIf { t -> t.length in 1..most && t.all { it in '0'..'9' } && (t.length == 1 || t[0] != '0') }?.toInt()
    }
}

/** A network this computer is in: its [own] address there, and how many bits of it are the network's. */
data class LanNetwork(
    val own: Long,
    val prefix: Int,
) {
    private val size get() = 1L shl (32 - prefix)
    private val first get() = own / size * size

    operator fun contains(a: LanAddress) = a.ip >= first && a.ip < first + size

    /** Every other address of it; none when it is no home network or a larger one than a /22. */
    fun others(port: Int = LanAddress.PORT): List<LanAddress> =
        if (prefix !in 22..30) emptyList() else (first + 1 until first + size - 1).filter { it != own }.mapNotNull { LanAddress.of(it, port) }
}

/** The home network that plain http goes to, and nothing else. */
interface HomeNetwork {
    /** The networks this computer is in now. Whether the system calls them public doesn't count: it does so by itself, at home too. */
    fun networks(): List<LanNetwork>

    /** Where a connection to [to] goes; null = nowhere. */
    fun way(to: LanAddress): InetSocketAddress?

    object Real : HomeNetwork {
        override fun networks(): List<LanNetwork> =
            try {
                NetworkInterface
                    .getNetworkInterfaces()
                    ?.toList()
                    .orEmpty()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.interfaceAddresses.filterNotNull() }
                    .mapNotNull { a -> (a.address as? Inet4Address)?.let { LanNetwork(LanAddress.ipOf(it), a.networkPrefixLength.toInt()) } }
                    .filter { LanAddress.isHome(it.own) }
                    .distinct()
            } catch (_: SocketException) {
                emptyList()
            }

        override fun way(to: LanAddress) = InetSocketAddress(LanAddress.inet(to.ip), to.port)
    }
}
