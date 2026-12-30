// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import java.io.StringReader
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException
import java.util.TreeMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the readers of a history (CareLink's file, Tidepool, Tandem Source) ask of the JDK. The answers are the JDK's own. */
class ImportJdkTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun wallClocks() {
        val at = LocalDateTime.of(LocalDate.of(2026, 5, 14), LocalTime.of(0, 1, 7))
        assertEquals(1_778_716_867, at.toEpochSecond(ZoneOffset.UTC))
        assertEquals(at, LocalDateTime.parse("2026-05-14T00:01:07"))
        assertEquals(at, LocalDateTime.ofEpochSecond(1_778_716_867, 0, ZoneOffset.UTC))
        assertEquals(1_778_709_667, at.atZone(madrid).toInstant().epochSecond)
        assertEquals(7200, madrid.rules.getOffset(at).totalSeconds)
        assertEquals(1_778_709_600, LocalDate.of(2026, 5, 14).atStartOfDay(madrid).toEpochSecond())
        assertTrue(at.isBefore(at.plusDays(1)) && at.plusDays(1).isAfter(at) && !at.isBefore(at))
        assertEquals(1440, Duration.between(at, at.plusDays(1)).toMinutes())
        assertEquals("2026-05-14T09:08", LocalDate.of(2026, 5, 14).atTime(9, 8, 0).toString())
    }

    @Test
    fun whatIsNoTime() {
        for (day in listOf(Triple(2026, 2, 29), Triple(2026, 4, 31), Triple(2026, 13, 1), Triple(2026, 0, 1), Triple(2026, 1, 0))) {
            assertFailsWith<DateTimeException>("$day") { LocalDate.of(day.first, day.second, day.third) }
        }
        assertFailsWith<DateTimeException> { LocalTime.of(24, 0, 0) }
        for (text in listOf("2026-05-14", "2026-05-14 00:01:07", "2026-05-32T00:01:07", "2026-05-14T25:01:07")) {
            assertFailsWith<DateTimeParseException>(text) { LocalDateTime.parse(text) }
            assertFailsWith<DateTimeParseException>(text) { Instant.parse(text) }
        }
        assertEquals(1_778_716_867_250, Instant.parse("2026-05-14T00:01:07.25Z").toEpochMilli())
    }

    /** 25 October 2026: at 3:00 Madrid's clocks go back to 2:00. */
    @Test
    fun theHourThatComesTwice() {
        val half = ZonedDateTime.ofLocal(LocalDateTime.parse("2026-10-25T02:30:00"), madrid, null)
        assertEquals("2026-10-25T00:30:00Z", half.withEarlierOffsetAtOverlap().toInstant().toString())
        assertEquals("2026-10-25T01:30:00Z", half.withLaterOffsetAtOverlap().toInstant().toString())
        assertEquals("2026-10-25T00:30:00Z", half.withLaterOffsetAtOverlap().withEarlierOffsetAtOverlap().toInstant().toString())
        val noon = ZonedDateTime.ofLocal(LocalDateTime.parse("2026-10-25T12:00:00"), madrid, null)
        assertEquals(noon.toInstant(), noon.withLaterOffsetAtOverlap().toInstant())
        assertEquals(noon.toInstant(), noon.withEarlierOffsetAtOverlap().toInstant())
    }

    @Test
    fun texts() {
        val reader = StringReader("glucose")
        val part = CharArray(4)
        assertEquals(4, reader.read(part))
        assertEquals("gluc", part.concatToString())
        assertEquals(3, reader.read(part, 1, 3))
        assertEquals("gose", part.concatToString())
        assertEquals(-1, reader.read(part))
        val weeks = TreeMap<Long, String>()
        weeks[2] = "b"
        weeks[1] = "a"
        assertEquals("a", weeks.firstEntry()?.value)
        assertEquals("a", weeks.pollFirstEntry()?.value)
        assertEquals("b", weeks.firstEntry()?.value)
        weeks.clear()
        assertNull(weeks.pollFirstEntry())
    }

    @Test
    fun webAddresses() {
        val url = "https://Example.com/a/b".toHttpUrl().newBuilder().addQueryParameter("q", "a b&c=+").addQueryParameter("r", "é").build()
        assertEquals("https://example.com/a/b?q=a%20b%26c%3D%2B&r=%C3%A9", url.toString())
        assertEquals(listOf("a b&c=+", "é", null), listOf("q", "r", "s").map(url::queryParameter))
        assertEquals(listOf("/a/b", 443, true), listOf(url.encodedPath, url.port, url.isHttps))
        assertEquals("http://127.0.0.1:8080/a/b", "https://example.com/a/b".toHttpUrl().newBuilder().scheme("http").host("127.0.0.1").port(8080).build().toString())
        assertNull("not an address".toHttpUrlOrNull())
        assertEquals("a b", "https://example.com/?q=a+b".toHttpUrl().queryParameter("q"))
        FormBody.Builder().add("redirect_uri", "https://example.com/x").add("code", "a b").build()
    }

    /** CareLink's report is ordered with the time as the JDK writes it (contracts/history/carelink-reports.json `body`). */
    @Test
    fun aTimeWithItsOffsetIsWrittenAsTheJdkDoes() {
        val rome = java.time.ZoneId.of("Europe/Rome")

        fun said(iso: String) = java.time.Instant.parse(iso).atZone(rome).toOffsetDateTime().withNano(0).toString()
        assertEquals("2026-12-13T13:00+01:00", said("2026-12-13T12:00:00Z"))
        assertEquals("2026-07-01T00:30:05+02:00", said("2026-06-30T22:30:05.250Z"))
        val end = java.time.Instant.parse("2026-12-13T23:59:59Z").atOffset(java.time.ZoneOffset.UTC)
        assertEquals("2026-12-13T23:59:59Z", end.toString())
        assertEquals("2026-12-13", end.toLocalDate().toString())
    }

    @Test
    fun whatIsPutBetweenIsHeardAndSeesTheAnswer() {
        val asked = ArrayList<Map<String, String>>()
        val way = object : okhttp3.Way {
            override fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (okhttp3.Got) -> Unit) {
                asked += headers
                answer(okhttp3.Got(200, "{}", mapOf("content-type" to "application/csv; charset=utf-8"), null))
            }
        }
        val client = okhttp3.OkHttpClient(way).newBuilder().addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "new").build()) }.build()
        val got = client.newCall(okhttp3.Request.Builder().url("https://example.org/a").header("User-Agent", "old").header("Accept", "x").get().build()).execute()
        assertEquals(listOf(mapOf("User-Agent" to "new", "Accept" to "x")), asked.map { it.toMap() })
        assertEquals("application/csv", got.body?.contentType()?.let { "${it.type}/${it.subtype}" })
    }
}
