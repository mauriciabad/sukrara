// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkReports
import app.mauri.sukrara.core.data.carelink.ReportWindow
import app.mauri.sukrara.integrations.history.CareLinkCsv
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkSession
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * docs/52 X1, debug builds only: does CareLink's report API (`/patient/users/me`, `/patient/reports/…`) take the
 * CareLink Connect client's access token? It borrows the MiniMed source's session through [CareLinkAccount.session] (its
 * single-flight refresh; never a sign-in, never a refresh of its own, never [CareLinkAccount.call]: a refused report
 * call must not mark the phone's account signed out), then asks users/me, snapshotTimelinesRange, generateReport,
 * reportStatus (every 2 s, at most 90 s) and reportCsv once each. It logs only each call's HTTP status and content type,
 * the status word, and the CSV's size, line count and section kinds: never a token, an id, a date, a value or a name.
 */
class CareLinkReportProbe(
    private val account: CareLinkAccount,
    private val log: (String) -> Unit,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun run(
        from: LocalDate,
        to: LocalDate,
    ) {
        val a =
            when (val s = account.session()) {
                is CareLinkSession.Ready -> s.account
                else -> return log("session: $s (nothing asked)")
            }
        val api = account.api
        val origin = URI(a.region.careLink).let { "${it.scheme}://${it.host}" }
        log("region ${a.region.region}, host ${URI(origin).host}, period ${from.until(to).days + 1} days")

        val me = api.get("$origin/patient/users/me", a.access)
        log(line("users/me", me))
        val patientId = me?.takeIf { it.code == 200 }?.let { id(it.body) }
        log("users/me: patient id ${if (patientId == null) "not found" else "found"}")

        log(line("snapshotTimelinesRange", api.get("$origin/patient/reports/snapshotTimelinesRange", a.access)))
        if (patientId == null) return log("done: no patient id, no report asked")

        val body = CareLinkReports.body(patientId, ReportWindow(from, to), OffsetDateTime.now())
        val gen = api.postJson("$origin/patient/reports/generateReport", body, a.access)
        log(line("generateReport", gen))
        val uuid = gen?.takeIf { it.code in 200..299 }?.let { field(it.body, "uuid") } ?: return log("done: no report uuid")

        val q = URLEncoder.encode(uuid, Charsets.UTF_8)
        var ready = false
        for (i in 0 until POLLS) {
            if (i > 0) pause(POLL_MS)
            val st = api.get("$origin/patient/reports/reportStatus?uuid=$q", a.access)
            val word = st?.takeIf { it.code == 200 }?.let { field(it.body, "status") }
            log(line("reportStatus #${i + 1}", st) + " status=${word ?: "-"}")
            if (st == null || st.code != 200) return log("done: reportStatus refused")
            if (word.equals("READY", ignoreCase = true)) {
                ready = true
                break
            }
            if (word.equals("FAILED", ignoreCase = true) || word.equals("ERROR", ignoreCase = true)) break
        }
        if (!ready) return log("done: the report wasn't ready")

        val csv = api.get("$origin/patient/reports/reportCsv?uuid=$q&dMInFileName=false", a.access)
        log(line("reportCsv", csv))
        if (csv != null && csv.code == 200) log("reportCsv: ${shape(csv.body)}")
        log("done")
    }

    private fun line(
        name: String,
        a: CareLink.Answer?,
    ): String =
        if (a ==
            null
        ) {
            "$name: no answer"
        } else {
            "$name: HTTP ${a.code}, ${a.contentType ?: "no content type"}, ${a.body.length} chars"
        }

    companion object {
        const val POLLS = 45
        const val POLL_MS = 2_000L

        /** users/me's `id` (not `accountId`: docs/52). */
        fun id(body: String): String? = field(body, "id")

        private fun field(
            body: String,
            key: String,
        ): String? =
            runCatching { Json.parseToJsonElement(body) as? JsonObject }
                .getOrNull()
                ?.get(key)
                ?.let { it as? JsonPrimitive }
                ?.content
                ?.takeIf { it.isNotEmpty() && it != "null" }

        /**
         * What a CSV looks like, without a value: its line count, the separator, whether it starts with a BOM, and what
         * [CareLinkCsv] reads from it (the import's own tally: readings, entries, rows not kept, per device).
         */
        fun shape(text: String): String {
            val lines = text.removePrefix("\uFEFF").split('\n')
            val sep =
                if (lines.take(12).sumOf { it.count { c -> c == ';' } } >=
                    lines.take(12).sumOf { it.count { c -> c == ',' } }
                ) {
                    ';'
                } else {
                    ','
                }
            val bom = text.startsWith("\uFEFF")
            val crlf = "\r\n" in text
            val read =
                when (val r = CareLinkCsv.parse(text)) {
                    is CareLinkCsv.Result.Refused -> {
                        "not read (${r.why.javaClass.simpleName})"
                    }

                    is CareLinkCsv.Result.Ok -> {
                        r.parsed.devices.joinToString { "device: $it" } +
                            ", skipped ${r.parsed.skipped}, pump events ${r.parsed.pumpEvents}"
                    }
                }
            return "${text.length} chars, ${lines.size} lines, sep '$sep', bom=$bom, crlf=$crlf, $read"
        }
    }
}
