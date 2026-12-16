// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkReports
import app.mauri.sukrara.core.data.carelink.ReportAnswer
import app.mauri.sukrara.core.data.carelink.ReportStatus
import app.mauri.sukrara.core.data.carelink.ReportWindow
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * CareLink's report API rules (docs/52 H2) over contracts/history/carelink-reports.json: generateReport's body, the
 * period as 14-day windows newest first, snapshotTimelinesRange's days, reportStatus's word, the polling waits and what
 * each answer means; and the capped CSV download over MockWebServer (loopback, synthetic).
 */
class CareLinkReportsTest {
    private val contract = Json.parseToJsonElement(File(Contracts.root, "history/carelink-reports.json").readText()).jsonObject

    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content

    private fun window(a: kotlinx.serialization.json.JsonElement) =
        a.jsonArray.let { ReportWindow(LocalDate.parse(it[0].jsonPrimitive.content), LocalDate.parse(it[1].jsonPrimitive.content)) }

    @Test
    fun `generateReport's body is the contract's`() {
        val b = contract["body"]!!.jsonObject
        val w = window(b["window"]!!)
        val every = CareLinkReports.body(b.str("patientId"), w, OffsetDateTime.parse(b.str("clientTime")), totals = false)
        assertEquals(b["expectEveryDose"], Json.parseToJsonElement(every))
        val got = CareLinkReports.body(b.str("patientId"), w, OffsetDateTime.parse(b.str("clientTime")))
        assertEquals(b["expect"]!!.jsonObject, Json.parseToJsonElement(got).jsonObject)
    }

    @Test
    fun `a period is windows of 14 days, newest first, sharing an edge day`() {
        for (c in contract["windows"]!!.jsonArray.map { it.jsonObject }) {
            val got = CareLinkReports.windows(LocalDate.parse(c.str("first")), LocalDate.parse(c.str("last")))
            assertEquals(c.toString(), c["expect"]!!.jsonArray.map { window(it) }, got)
        }
    }

    @Test
    fun `snapshotTimelinesRange's start and end as days`() {
        for (c in contract["range"]!!.jsonArray.map { it.jsonObject }) {
            val e = c["expect"]!!.jsonArray.map { if (it is JsonNull) null else LocalDate.parse(it.jsonPrimitive.content) }
            assertEquals(c.str("body"), e[0] to e[1], CareLinkReports.range(c.str("body")))
        }
    }

    @Test
    fun `reportStatus's word, and the waits between asks`() {
        for (c in contract["status"]!!.jsonArray.map { it.jsonObject }) {
            val want =
                when (c.str("expect")) {
                    "ready" -> ReportStatus.Ready
                    "failed" -> ReportStatus.Failed
                    else -> ReportStatus.Waiting
                }
            assertEquals(c.str("body"), want, CareLinkReports.status(c.str("body")))
        }
        assertEquals(contract["pollWaitsMs"]!!.jsonArray.map { it.jsonPrimitive.long }, CareLinkReports.pollWaits())
        assert(CareLinkReports.pollWaits().sum() <= CareLinkReports.POLL_LIMIT_MS)
    }

    @Test
    fun `each answer means what the contract says`() {
        for (c in contract["answers"]!!.jsonArray.map { it.jsonObject }) {
            val a =
                CareLink.Answer(
                    c["code"]!!.jsonPrimitive.int,
                    c.str("body"),
                    c["retryAfter"]?.jsonPrimitive?.longOrNull,
                    c.str("contentType"),
                )
            val got = CareLinkReports.classify(a, c["json"]!!.jsonPrimitive.boolean)
            val name =
                when (got) {
                    is ReportAnswer.Ok -> "ok"
                    ReportAnswer.Expired -> "expired"
                    ReportAnswer.Refused -> "refused"
                    is ReportAnswer.Busy -> "busy"
                    ReportAnswer.Down -> "down"
                    ReportAnswer.NoAnswer -> "none"
                }
            assertEquals(c.toString(), c.str("expect"), name)
        }
        assertEquals(ReportAnswer.NoAnswer, CareLinkReports.classify(null, true))
    }

    @Test
    fun `the users-me id, the report uuid, and the origin only on Medtronic's hosts`() {
        val calls = contract["calls"]!!.jsonObject
        val me = calls["users/me"]!!.jsonObject["example"]!!.jsonObject
        assertEquals("SYNTHETIC-patient-1", CareLinkReports.patientId(me.str("body")))
        val gen = calls["generateReport"]!!.jsonObject["example"]!!.jsonObject
        assertEquals("SYNTHETIC-report-1", CareLinkReports.uuid(gen.str("body")))
        assertNull(CareLinkReports.patientId("""{"accountId":99}"""))
        assertEquals("https://carelink.minimed.eu", CareLinkReports.origin("https://carelink.minimed.eu/api/carepartner/v2"))
        assertNull(CareLinkReports.origin("https://carelink.minimed.eu.example.com/api"))
        assertNull(CareLinkReports.origin("http://carelink.minimed.eu/api"))
    }

    @Test
    fun `a CSV bigger than the cap isn't kept`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("x".repeat(2048)).setHeader("Content-Type", "application/csv"))
        server.enqueue(MockResponse().setBody("Index;Date").setHeader("Content-Type", "application/csv"))
        server.start()
        try {
            val api = CareLink(OkHttpClient(), "http" to "127.0.0.1:${server.port}")
            val big = api.get("https://carelink.minimed.eu/patient/reports/reportCsv?uuid=u", "tok", 1024)
            assertEquals(413, big!!.code)
            val small = api.get("https://carelink.minimed.eu/patient/reports/reportCsv?uuid=u", "tok", 1024)
            assertEquals(200, small!!.code)
            assertEquals("application/csv", small.contentType)
            assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }
}
