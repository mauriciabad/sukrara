// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco.lan

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.sensor.juggluco.JugglucoEntry
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import app.mauri.sukrara.sensor.juggluco.JugglucoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.AsyncTimeout
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** What answers at an address. */
enum class LanAnswer {
    Juggluco,

    /** It wants its API secret, or another one: before that it can't say what it is. */
    Refused,

    /** Something, and not Juggluco. */
    Other,

    Nobody,
}

/** The [secret] is the one to send on to it: null when it answers without. */
class LanAsked(
    val answer: LanAnswer,
    val secret: String? = null,
)

/** Readings of a phone that aren't from later than now, and all those whose sensor it names. */
class LanPage(
    val readings: List<Reading>,
    val named: List<JugglucoEntry>,
) {
    val sensors: Set<String> = named.mapTo(LinkedHashSet()) { it.serial }
    val newest: Instant? = readings.maxOfOrNull { it.t }

    /** The sensor of the newest reading that has one. */
    val last: String? get() = named.filter { e -> newest != null && e.reading.t <= newest }.maxByOrNull { it.reading.t }?.serial
}

/**
 * Plain http to the phones of the home network ([HomeNetwork]). Every connection is made by [sockets]: to a [LanAddress] or not at
 * all. No redirect is followed, no name is looked up and no proxy of the system is asked: each could take the request, and the
 * secret, out of the home.
 */
class LanHttp(
    private val home: HomeNetwork,
    private val now: () -> Instant = Instant::now,
    /** The longest a question may take, whatever it is given meanwhile (ms). The live stream has no end: a silent one is given up by its reader. */
    private val longest: Long = 90_000,
) {
    private val sockets =
        object : SocketFactory() {
            override fun createSocket(): Socket =
                object : Socket(Proxy.NO_PROXY) {
                    override fun connect(
                        endpoint: SocketAddress?,
                        timeout: Int,
                    ) = super.connect(wayTo(endpoint), timeout)
                }

            override fun createSocket(host: String?, port: Int): Socket = nowhere()

            override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = nowhere()

            override fun createSocket(host: InetAddress?, port: Int): Socket = nowhere()

            override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = nowhere()
        }

    private fun wayTo(endpoint: SocketAddress?): InetSocketAddress {
        val there = endpoint as? InetSocketAddress ?: nowhere()
        val address = there.address as? Inet4Address ?: nowhere()
        val to = LanAddress.of(LanAddress.ipOf(address), there.port) ?: nowhere()
        return home.way(to) ?: nowhere()
    }

    private fun nowhere(): Nothing = throw ConnectException("not in the home network")

    /** The same rule before anything is sent, and an end to an answer that has none: it would fill this process' memory, or hold it up for good. */
    private val guard =
        Interceptor { chain ->
            val url = chain.request().url
            if (url.isHttps || LanAddress.of("${url.host}:${url.port}") == null) nowhere()
            if (url.encodedPath == LIVE) {
                val response = chain.proceed(chain.request())
                val body = response.body ?: return@Interceptor response
                // days of it; its reader connects again then
                return@Interceptor response.newBuilder().body(upTo(LONG, body.source()).asResponseBody(body.contentType())).build()
            }
            val most = if (url.encodedPath == STATUS) SHORT else LONG
            val clock =
                object : AsyncTimeout() {
                    override fun timedOut() = chain.call().cancel()
                }
            clock.timeout(longest, TimeUnit.MILLISECONDS)
            clock.enter()
            try {
                val response = chain.proceed(chain.request())
                try {
                    if (response.body?.source()?.request(most + 1) == true) throw ProtocolException(MORE)
                } catch (e: IOException) {
                    response.close()
                    throw e
                }
                response
            } finally {
                clock.exit()
            }
        }

    /** [from], and an error after [most] bytes of it. */
    private fun upTo(
        most: Long,
        from: BufferedSource,
    ): BufferedSource =
        object : ForwardingSource(from) {
            private var had = 0L

            override fun read(
                sink: Buffer,
                byteCount: Long,
            ): Long {
                if (had > most) throw ProtocolException(MORE)
                return super.read(sink, byteCount).also { had += it }
            }
        }.buffer()

    private val noNames =
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(LanAddress.inet(LanAddress.ipOf(hostname) ?: throw UnknownHostException("no name is looked up")))
        }

    val client: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
            .proxy(Proxy.NO_PROXY)
            .socketFactory(sockets)
            .dns(noNames)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(guard)
            .build()

    /** Connections from before a sleep or in another network look open and never answer. */
    fun forgetConnections() = client.connectionPool.evictAll()

    /** What [path] of [to] says within [ms]: the status, 0 for what isn't http, and its text; null = nobody answered. */
    private suspend fun get(
        to: LanAddress,
        path: String,
        secret: String?,
        ms: Long,
    ): Pair<Int, String>? =
        coroutineScope {
            val request =
                Request
                    .Builder()
                    .url(to.url + path)
                    .apply { secret?.let { header(JugglucoSecret.HEADER, JugglucoSecret.header(it)) } }
                    .build()
            val call =
                client
                    .newBuilder()
                    .callTimeout(ms, TimeUnit.MILLISECONDS)
                    .build()
                    .newCall(request)
            val said =
                async(threads) {
                    try {
                        call.execute().use { it.code to it.body?.string().orEmpty() }
                    } catch (_: ProtocolException) {
                        0 to ""
                    } catch (_: IOException) {
                        null
                    } catch (_: RuntimeException) {
                        0 to "" // whatever it sent: nothing of it may end this process
                    }
                }
            try {
                said.await()
            } finally {
                call.cancel()
            }
        }

    private suspend fun status(
        to: LanAddress,
        secret: String?,
        ms: Long,
    ): LanAnswer {
        val (code, text) = get(to, STATUS, secret, ms) ?: return LanAnswer.Nobody
        return when {
            code == 401 || code == 403 -> LanAnswer.Refused
            code == 200 && isJuggluco(text) -> LanAnswer.Juggluco
            else -> LanAnswer.Other
        }
    }

    /** What answers at [to]. The [secret] goes only to one that refused without it: whatever has the phone's address now may answer. */
    suspend fun ask(
        to: LanAddress,
        secret: String?,
    ): LanAsked {
        val first = status(to, null, ASK_MS)
        if (first != LanAnswer.Refused || secret == null) return LanAsked(first)
        return LanAsked(status(to, secret, ASK_MS), secret)
    }

    /** Asks each of [hosts] once, without a secret, whether it is Juggluco; [found]: it is, or wants its secret. */
    suspend fun sweep(
        hosts: List<LanAddress>,
        found: (LanAddress, LanAnswer) -> Unit,
    ) = coroutineScope {
        val turns = Semaphore(WIDTH)
        for (host in hosts) {
            launch {
                val answer = turns.withPermit { status(host, null, SWEEP_MS) }
                if (answer == LanAnswer.Juggluco || answer == LanAnswer.Refused) found(host, answer)
            }
        }
    }

    /** Its newest readings, enough to know whose it is; null = it doesn't say. */
    suspend fun newest(
        to: LanAddress,
        secret: String?,
    ): LanPage? = page(to, secret, "/api/v1/entries.json?count=$FEW&interval=0")

    /** What it has from before [beforeS], of all its sensors: some weeks. */
    suspend fun before(
        to: LanAddress,
        secret: String?,
        beforeS: Long,
    ): LanPage? = page(to, secret, JugglucoSource.historyPagePath(beforeS * 1000))

    private suspend fun page(
        to: LanAddress,
        secret: String?,
        path: String,
    ): LanPage? {
        val (code, text) = get(to, path, secret, PAGE_MS) ?: return null
        if (code != 200) return null
        // one from later than now would say for hours that it is new
        val latest = now() + AHEAD
        return read { JugglucoSource.parseHistory(text).let { (readings, named) -> LanPage(readings.filter { it.t <= latest }, named) } }
    }

    companion object {
        private const val STATUS = "/api/v1/status.json"
        private const val LIVE = "/x/live"

        /** A reading stamped a little ahead (this computer's clock behind) still counts, as for the hub. */
        val AHEAD: Duration = Duration.ofMinutes(5)

        /** The most an answer may have (bytes): the status, and a page of readings or what comes live. */
        private const val SHORT = 64 * 1024L
        private const val LONG = 4 * 1024 * 1024L
        private const val MORE = "more than Juggluco says"

        /** How long each question may take. */
        private const val ASK_MS = 5_000L
        private const val SWEEP_MS = 1_500L
        private const val PAGE_MS = 30_000L

        /** Asked at once in a sweep. Threads of their own: whatever else waits for a disk or a server never waits for these. */
        const val WIDTH = 64
        private val threads = Dispatchers.IO.limitedParallelism(WIDTH)

        /** Readings enough to know the sensor that read last. */
        private const val FEW = 10

        private fun isJuggluco(text: String): Boolean =
            read { ((Json.parseToJsonElement(text) as JsonObject)["name"] as JsonPrimitive).content }.equals("juggluco", ignoreCase = true)

        /** What an answer says to [what]; null = it is something else's. Lists in lists without an end would end this process. */
        private fun <T> read(what: () -> T): T? =
            try {
                what()
            } catch (_: RuntimeException) {
                null
            } catch (_: StackOverflowError) {
                null
            }
    }
}
