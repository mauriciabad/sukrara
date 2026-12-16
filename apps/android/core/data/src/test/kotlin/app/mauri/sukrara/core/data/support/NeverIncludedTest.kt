// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.support

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.data.diag.DiagLog
import app.mauri.sukrara.core.model.support.Redact
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * Never in the diagnostic log or the crash record: glucose values, insulin amounts, names, serial numbers or passwords
 * (#330), whatever went through them. The lines here are the worst a
 * caller could write by mistake; the real ones are checked in every module's tests (`SentLog`).
 */
@RunWith(RobolectricTestRunner::class)
class NeverIncludedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock(Instant.parse("2026-12-16T02:12:00Z"))
    private val dir = File(context.filesDir, DiagLog.DIR)

    @After
    fun forget() {
        Redact.known = emptySet()
    }

    private val lines =
        listOf(
            // glucose and insulin, in every way the sources write them
            "reading 187 mg/dL",
            "latest=187 trend=2",
            "sg: 10.4 mmol/L",
            "minimed post: title \"SG 187\", text \"187 mg/dL 2,35 U\"",
            "SG ١٨٧ mg/dL",
            "carelink pump: activeInsulin 2.35 reservoir 143.5u",
            "bolus 4.75 U, 45 g",
            "nightscout: {\"sgv\":187,\"insulin\":4.75,\"carbs\":45}",
            "tidepool: value 10.379 units mmol/L",
            "temp basal 0.85 U/h for 30 min",
            // people
            "followed Núria Puig, follower Marta",
            "carelink: patient NÚRIA PUIG",
            // devices
            "sensor 0JKA1B2C3D ended",
            "transmitter 8GHJ1K, pump NG4123456H, pen AWCYX2ABC",
            "omnipod lot 1234567 tid 7654321",
            "link to C4:3F:AA:01:02:03",
            // addresses and secrets
            "java.net.UnknownHostException: Unable to resolve host \"nuria-cgm.fly.dev\": No address associated with hostname",
            "GET https://nuria:pw@ns.example.org/api/v1/entries.json?token=ns-0123456789abcdef",
            "failed to connect to /192.168.1.34 (port 1337) from /10.0.0.7",
            "account nuria.puig@example.org refused",
            "Authorization: Bearer eyJhbGciOiJIUzI1.eyJzdWIiOiJudXJp.c2lnbmF0dXJlMTIz",
            "api-secret=0a1b2c3d4e5f60718293a4b5c6d7e8f901234567 password: hunter2",
        )

    private val never =
        listOf(
            "187",
            "١٨٧",
            "10.4",
            "10.379",
            "2.35",
            "2,35",
            "143.5",
            "4.75",
            "45",
            "0.85",
            "Núria",
            "NÚRIA",
            "Puig",
            "PUIG",
            "Marta",
            "nuria",
            "0JKA1B2C3D",
            "8GHJ1K",
            "NG4123456H",
            "AWCYX2ABC",
            "1234567",
            "7654321",
            "C4:3F",
            "fly.dev",
            "example.org",
            "192.168",
            "10.0.0.7",
            "eyJ",
            "0a1b2c3d",
            "hunter2",
            "ns-0123",
            "pw@",
        )

    private fun check(text: String) = never.forEach { assertFalse("$it is in the report:\n$text", it in text) }

    private fun logged(): String =
        runBlocking {
            Redact.known = setOf("Núria Puig", "Núria", "Marta")
            val log = DiagLog(dir, clock, Dispatchers.IO, CoroutineScope(SupervisorJob() + Dispatchers.IO))
            lines.forEach { log.log("test", it) }
            log.snapshot()
        }

    @Test
    fun `nothing private is in the log`() {
        val text = logged()
        assertEquals(lines.size, text.lines().count { it.isNotBlank() })
        check(text)
    }

    /** The log up to 0.25.0 was written for this phone only. */
    @Test
    fun `an earlier version's log is deleted`() {
        dir.mkdirs()
        val old = listOf(File(dir, "diag.log"), File(dir, "diag.log.1"))
        old.forEach { it.writeText("2026-12-16T02:00:00Z pens pen ABCDEF123: dose 4.5 u\n") }
        check(logged())
        old.forEach { assertFalse(it.exists()) }
    }

    @Test
    fun `an error's words never go, whatever they quote`() {
        Redact.known = setOf("Núria Puig", "Núria", "Marta")
        val record = CrashRecord.dir(context)
        val worst = lines.joinToString(" ")
        CrashRecord.write(record, IllegalStateException(worst, IOException(worst)), clock.now(), "app: x")
        CrashRecord.write(record, SQLiteFullException("database or disk is full (code 13 SQLITE_FULL) $worst"), clock.now(), "app: x")
        val text = CrashRecord.read(context)
        // where in the code it was has line numbers, whatever they are
        check(text.lines().filterNot { it.startsWith("  at ") }.joinToString("\n"))
        assertTrue("what helps is there", "SQLiteFullException" in text && "NeverIncludedTest" in text)
    }
}
