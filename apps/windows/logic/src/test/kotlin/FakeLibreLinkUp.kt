// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A LibreLinkUp of this machine: one person is shared, or [two], with a reading a minute of [mgdl]. The shapes are contracts/sources/librelinkup's. */
class FakeLibreLinkUp : AutoCloseable {
    @Volatile var mgdl = 120

    /** Bea is shared too, at [BEAS]. */
    @Volatile var two = false

    /** How long it takes to answer (ms). */
    @Volatile var slow = 0L

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/") { x ->
            x.requestBody.readBytes()
            Thread.sleep(slow)
            val path = x.requestURI.path
            val data =
                when {
                    path == "/llu/auth/login" -> """{"user":{"id":"$ACCOUNT","firstName":"Alex","lastName":"Example","country":"DE"},"authTicket":$TICKET,"invitations":null}"""
                    path == "/llu/connections" -> listOfNotNull(connection(PATIENT), connection(BEA).takeIf { two }).toString()
                    path.endsWith("/graph") -> """{"connection":${connection(if (BEA in path) BEA else PATIENT)},"activeSensors":[],"graphData":[]}"""
                    else -> null
                }
            val body = (data?.let { """{"status":0,"data":$it,"ticket":$TICKET}""" } ?: "{}").encodeToByteArray()
            x.responseHeaders.add("Content-Type", "application/json")
            x.sendResponseHeaders(if (data == null) 404 else 200, body.size.toLong())
            x.responseBody.use { it.write(body) }
        }
        server.start()
    }

    private fun connection(patient: String): String {
        val now = System.currentTimeMillis() / 1000
        val at = now - now % 60
        val v = if (patient == BEA) BEAS else mgdl
        val sensor = """{"deviceId":"","sn":"0D00SYN0A1","a":${now - 3 * 86_400},"w":60,"pt":4,"s":false,"lj":false}"""
        val glucose =
            """{"FactoryTimestamp":"${stamp(at)}","Timestamp":"${stamp(at)}","type":1,"ValueInMgPerDl":$v,"MeasurementColor":1,""" +
                """"GlucoseUnits":1,"Value":$v,"isHigh":false,"isLow":false,"TrendArrow":3,"TrendMessage":null}"""
        return """{"id":"c-1","patientId":"$patient","country":"DE","status":2,"firstName":"${if (patient == BEA) "Bea" else "Ana"}","lastName":"Example","targetLow":70,""" +
            """"targetHigh":180,"uom":1,"sensor":$sensor,"glucoseMeasurement":$glucose,"glucoseItem":$glucose,"created":1700000000}"""
    }

    private fun stamp(t: Long) = STAMP.format(Instant.ofEpochSecond(t).atOffset(ZoneOffset.UTC))

    override fun close() = server.stop(0)

    companion object {
        private const val ACCOUNT = "11111111-1111-4111-8111-111111111111"
        const val PATIENT = "22222222-2222-4222-8222-222222222222"
        const val BEA = "33333333-3333-4333-8333-333333333333"
        const val BEAS = 211
        private val TICKET = """{"token":"synthetic.token","expires":${System.currentTimeMillis() / 1000 + 15_552_000},"duration":15552000000}"""
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d/yyyy h:mm:ss a", Locale.US)
    }
}
