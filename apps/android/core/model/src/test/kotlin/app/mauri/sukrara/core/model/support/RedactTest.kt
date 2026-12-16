// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.support

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** *Never included* (#312): what a line may still say, and what it can't. */
class RedactTest {
    @After
    fun forget() {
        Redact.known = emptySet()
    }

    private fun scrubbed(vararg lines: Pair<String, String>) = lines.forEach { (said, kept) -> assertEquals(kept, Redact.scrub(said)) }

    @Test
    fun `a number that could be glucose or insulin goes`() =
        scrubbed(
            "glucose 182" to "glucose #",
            "low: 54 mg/dL" to "low: # mg/dL",
            "5.4 mmol/L" to "# mmol/L",
            "182 in range" to "# in range",
            "bolus 4.5 u, 30 g" to "bolus # u, # g",
            "bolus 4.5u 30g" to "bolus #u #g",
            "bolo de 4,5 U" to "bolo de # U",
            "iob=2.35" to "iob=#",
            "SG ٦٥" to "SG #",
            "sgv:182" to "sgv:#",
            "basal 0.85 U/h" to "basal # U/h",
            "last 182, 190/201" to "last #, #",
        )

    @Test
    fun `names, addresses, serials and secrets go`() {
        Redact.known = setOf("Núria", "Ana Puig", "8ABCDE")
        scrubbed(
            "readings of Núria" to "readings of <name>",
            "ana puig's phone" to "<name>'s phone",
            "Unable to resolve host \"nuria-cgm.fly.dev\"" to "Unable to resolve host \"<address>\"",
            "ns.casa.cat refused" to "<address> refused",
            "GET https://nuria.example.org/api/v1?token=ns-a1b2" to "GET <address>",
            "failed to connect to /192.168.1.20 (port 1337)" to "failed to connect to /<address> (port 1337)",
            "link to C4:3F:AA:01:02:03" to "link to <address>",
            "account nuria@example.org" to "account <email>",
            "pump NG4123456H" to "pump <serial>",
            "transmitter 80ABX1" to "transmitter <serial>",
            "pen AWCYX2" to "pen <serial>",
            "watch 3412345678" to "watch #",
            "api-secret=abcdef" to "api-secret=…",
            "password: hunter2" to "password: …",
            "entry 1b4e28ba-2fa1-41d2-883f-0016d3cca427" to "entry <id>",
        )
    }

    @Test
    fun `what helps to find a fault stays`() {
        for (line in listOf(
            "relay connected after 3 tries",
            "import file (carelink, 2 files): 31204 readings, 812 entries",
            "sensor disconnected (status 133)",
            "patch info: state=4 product=4 warmup=60min wear=20160min",
            "nightscout: entries: HTTP 429",
            "minimed check com.medtronic.diabetes.minimedmobile.eu version 3040000: ok, 12 of 12 checks",
            "watchdog: no reading for 15 min, restarting the link",
            "update check: 0.24.0",
            "juggluco: bringing back everything before 2026-12-15",
            "reading of 2026-12-15T21:00:00Z, at 21:03",
            "SQLiteDiskIOException: disk I/O error (code 4874)",
            "Failed to allocate a 1048592 byte allocation with 524288 free bytes and 512KB until OOM",
            "source: Libre 3, MiniMed 780G, Omnipod 5, Dexcom G7",
        )) {
            assertEquals(line, Redact.scrub(line))
            assertEquals("again", Redact.scrub(line), Redact.scrub(Redact.scrub(line)))
        }
    }
}
