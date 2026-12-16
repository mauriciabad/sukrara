// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** One report API answer, as the online import acts on it (docs/52 "Online", contracts/history/carelink-reports.json). */
sealed interface ReportAnswer {
    data class Ok(
        val body: String,
    ) : ReportAnswer {
        override fun toString() = "Ok(${body.length} chars)"
    }

    /** 401: the access token expired early; one refresh through the source's session, then the same call again. */
    data object Expired : ReportAnswer

    /** 403, 404, another 4xx, an answer that isn't the report API's: CareLink doesn't let Sukrara download it. */
    data object Refused : ReportAnswer

    /** 429 / 503: wait as CareLink asks ([retryAfterS], else the import's own wait), then the same call again. */
    data class Busy(
        val retryAfterS: Long?,
    ) : ReportAnswer

    /** Another 5xx, or a web page (maintenance) where JSON or the CSV was asked. */
    data object Down : ReportAnswer

    /** No answer (the network). */
    data object NoAnswer : ReportAnswer
}

/** reportStatus's word. */
enum class ReportStatus { Ready, Failed, Waiting }

/** One window of the period (pump-local dates, both included). */
data class ReportWindow(
    val first: LocalDate,
    val last: LocalDate,
)

/**
 * CareLink's report API (docs/52 H2; the website's `/patient/…` routes on the account's CareLink host), asked with the
 * MiniMed source's access token: `users/me` (the patient id), `snapshotTimelinesRange` (how far back the data goes),
 * `generateReport` (a CSV of some days) → `reportStatus` (polled) → `reportCsv`. Every call goes through [CareLink]
 * (https on Medtronic's hosts only, no redirects, no cookies); blocking (call it off the main thread). Never logs.
 */
class CareLinkReports(
    private val api: CareLink,
) {
    fun me(
        origin: String,
        access: String,
    ) = json(api.get("$origin/patient/users/me", access))

    fun range(
        origin: String,
        access: String,
    ) = json(api.get("$origin/patient/reports/snapshotTimelinesRange", access))

    fun generate(
        origin: String,
        body: String,
        access: String,
    ) = json(api.postJson("$origin/patient/reports/generateReport", body, access))

    fun status(
        origin: String,
        uuid: String,
        access: String,
    ) = json(api.get("$origin/patient/reports/reportStatus?uuid=${enc(uuid)}", access))

    fun csv(
        origin: String,
        uuid: String,
        access: String,
    ) = classify(api.get("$origin/patient/reports/reportCsv?uuid=${enc(uuid)}&dMInFileName=false", access, MAX_CSV_CHARS), false)

    private fun json(a: CareLink.Answer?) = classify(a, true)

    companion object {
        /** Days per report (the site's own 14-day preset, ~450 KB of CSV): windows share their edge day. */
        const val WINDOW_DAYS = 14

        /** A report bigger than this isn't 14 days of one person's CSV. */
        const val MAX_CSV_CHARS = 25L * 1024 * 1024

        /** reportStatus: the first wait, the growth and the longest wait between asks, and how long CareLink gets. */
        const val POLL_FIRST_MS = 2_000L
        const val POLL_MAX_MS = 8_000L
        const val POLL_LIMIT_MS = 90_000L

        private val parser = Json { ignoreUnknownKeys = true }

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

        /** The report API's origin: the scheme and host of the account's `baseUrlCareLink`, when it is Medtronic's. */
        fun origin(careLink: String): String? {
            if (!CareLinkParse.hostOk(careLink)) return null
            val u = runCatching { URI(careLink) }.getOrNull() ?: return null
            return "${u.scheme}://${u.host}"
        }

        /** What an answer means (`json` = JSON was asked: a page or anything else is no answer of the API). */
        fun classify(
            a: CareLink.Answer?,
            json: Boolean,
        ): ReportAnswer {
            if (a == null) return ReportAnswer.NoAnswer
            val html = a.contentType?.contains("html") == true || a.body.trimStart().startsWith("<")
            return when (a.code) {
                in 200..299 -> {
                    when {
                        html -> ReportAnswer.Down
                        json && runCatching { parser.parseToJsonElement(a.body) }.isFailure -> ReportAnswer.Refused
                        else -> ReportAnswer.Ok(a.body)
                    }
                }

                401 -> {
                    ReportAnswer.Expired
                }

                429, 503 -> {
                    ReportAnswer.Busy(a.retryAfterS)
                }

                in 500..599 -> {
                    ReportAnswer.Down
                }

                else -> {
                    ReportAnswer.Refused
                }
            }
        }

        /**
         * generateReport's body (docs/52): the CSV only, every PDF section off. [totals]: automatic insulin as one total
         * per day, as the website asks for its CSV; else dose by dose, as older exports have it (`aggregatedCsvEnabled`).
         */
        fun body(
            patientId: String,
            window: ReportWindow,
            clientTime: OffsetDateTime,
            totals: Boolean = true,
        ): String =
            buildJsonObject {
                put("clientTime", clientTime.withNano(0).toString())
                put("dailyDetailReportDays", JsonArray(emptyList()))
                put("patientId", patientId)
                put("reportFileFormat", "CSV")
                put("aggregatedCsvEnabled", totals)
                for (f in FLAGS) put("reportShow$f", false)
                put("startDate", window.first.toString())
                put("endDate", window.last.toString())
            }.toString()

        val FLAGS =
            listOf(
                "Adherence",
                "AssessmentAndProgress",
                "BolusWizardFoodBolus",
                "DashBoard",
                "DataTable",
                "DeviceSettings",
                "EpisodeSummary",
                "Logbook",
                "Overview",
                "WeeklyReview",
                "SettingsHistory",
                "InsulinAssessment",
            )

        private fun obj(body: String): JsonObject? = runCatching { parser.parseToJsonElement(body) as? JsonObject }.getOrNull()

        private fun text(
            o: JsonObject?,
            key: String,
        ): String? =
            (o?.get(key) as? JsonPrimitive)
                ?.content
                ?.takeIf { it.isNotEmpty() && it != "null" }

        /** users/me's `id` (not `accountId`: a wrong pick answers 403, docs/52). */
        fun patientId(body: String): String? = text(obj(body), "id")

        /** generateReport's `uuid`. */
        fun uuid(body: String): String? = text(obj(body), "uuid")

        /** reportStatus's `status`: READY, FAILED / ERROR, anything else (NOT_READY, …) is still being made. */
        fun status(body: String): ReportStatus =
            when (text(obj(body), "status")?.uppercase()) {
                "READY" -> ReportStatus.Ready
                "FAILED", "ERROR" -> ReportStatus.Failed
                else -> ReportStatus.Waiting
            }

        /**
         * snapshotTimelinesRange's `{start, end}`: the first and last days CareLink has (an ISO date or date-time: its
         * date as written; epoch milliseconds: the UTC date); null where it says nothing readable.
         */
        fun range(body: String): Pair<LocalDate?, LocalDate?> {
            val o = obj(body)
            return day(o?.get("start")) to day(o?.get("end"))
        }

        private fun day(e: Any?): LocalDate? {
            val p = e as? JsonPrimitive ?: return null
            p.longOrNull?.let { ms -> return Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDate() }
            val s = p.content
            if (s.length < 10) return null
            return runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
        }

        /**
         * The period [first]..[last] as windows of [WINDOW_DAYS] days, **newest first**, each sharing its first day with
         * the next one's last (so each older window's pump clock is anchored by the readings the newer one stored).
         */
        fun windows(
            first: LocalDate,
            last: LocalDate,
        ): List<ReportWindow> {
            if (first > last) return emptyList()
            val out = ArrayList<ReportWindow>()
            var end = last
            while (true) {
                val start = maxOf(first, end.minusDays(WINDOW_DAYS - 1L))
                out += ReportWindow(start, end)
                if (start == first) break
                end = start
            }
            return out
        }

        /** The waits between reportStatus asks: 2 s, growing by half up to 8 s, until CareLink has had 90 s. */
        fun pollWaits(): List<Long> {
            val out = ArrayList<Long>()
            var w = POLL_FIRST_MS
            var total = 0L
            while (total + w <= POLL_LIMIT_MS) {
                out += w
                total += w
                w = minOf(POLL_MAX_MS, w * 3 / 2)
            }
            return out
        }
    }
}
