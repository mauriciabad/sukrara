// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import app.mauri.sukrara.core.data.userUnlocked
import app.mauri.sukrara.integrations.healthconnect.HcPage
import app.mauri.sukrara.integrations.healthconnect.HcPermissions
import app.mauri.sukrara.integrations.healthconnect.HcRecord
import app.mauri.sukrara.integrations.healthconnect.HealthConnectHistory
import app.mauri.sukrara.integrations.healthconnect.HealthReader
import app.mauri.sukrara.integrations.healthconnect.PlatformHealth
import java.time.Duration
import java.time.Instant
import kotlin.math.sin

/**
 * The `HEALTHCONNECT_FAKE` command (debug builds only): Import history reads made-up records of five apps instead of
 * Health Connect's (docs/57). A Dexcom app's (120 days, 5 minutes apart, 3 hours late), Sukrara's own from the phone before
 * (20 days, one a minute, two months ago), a Stelo app's first six (too few to tell), Lingo's (20 days) and a meter's
 * fingersticks. With [year], Sukrara's own are a whole year, one a minute (525,600). Nothing is written to Health Connect.
 */
internal class FakeHealthConnect(
    context: Context,
    private val access: String,
    private val year: Boolean = false,
) : HealthReader {
    private val phone = PlatformHealth(context)
    private val now: Instant = Instant.now()

    override fun permissions(): HcPermissions =
        when (access) {
            "all" -> HcPermissions(available = true, read = true, history = true)
            "recent" -> HcPermissions(available = true, read = true)
            "own" -> HcPermissions(available = true, write = true)
            "ask" -> HcPermissions(available = true)
            "unavailable" -> HcPermissions(available = false)
            else -> phone.permissions()
        }

    override fun inFront(): Boolean = phone.inFront()

    private val records: List<HcRecord> by lazy {
        val day = 24 * 60
        (
            series("com.dexcom.g7", 3 * 60, 120 * day, 5) +
                series(HealthConnectHistory.OWN, 40 * day, (if (year) 40 + 365 else 60) * day, 1, specimen = 1, method = 2) +
                series("com.dexcom.stelo", 3 * 60, 3 * 60 + 30, 5) +
                series("com.abbott.lingo.wellness", 3 * 60, 20 * day, 5) +
                series("com.example.meter", 60, 90 * day, 4 * 60, specimen = 2)
        ).sortedByDescending { it.t }
    }

    /** One record each [every] minutes, from [newest] minutes ago back to [oldest]. */
    private fun series(
        app: String,
        newest: Int,
        oldest: Int,
        every: Int,
        specimen: Int = 0,
        method: Int = 0,
    ): List<HcRecord> =
        (newest until oldest step every).map { min ->
            val t = now - Duration.ofMinutes(min.toLong())
            HcRecord(t, app, 7.5 + 3 * sin(t.epochSecond / 7_000.0), specimen, method)
        }

    override suspend fun page(
        app: String?,
        from: Instant?,
        until: Instant?,
        after: Long?,
    ): HcPage {
        val mine = matching(Asked(app, from, until, permissions()))
        val start = after?.toInt() ?: 0
        val end = minOf(start + PAGE, mine.size)
        return HcPage(mine.subList(start, end).toList(), end.toLong().takeIf { end < mine.size })
    }

    private data class Asked(
        val app: String?,
        val from: Instant?,
        val until: Instant?,
        val allowed: HcPermissions,
    )

    /** The last question's records: going through a year's for each of its pages would take longer than the import. */
    @Volatile
    private var last: Pair<Asked, List<HcRecord>>? = null

    private fun matching(asked: Asked): List<HcRecord> {
        last?.let { (question, answer) -> if (question == asked) return answer }
        val (app, from, until, allowed) = asked
        val month = now - Duration.ofDays(30)
        return records
            .filter { r ->
                val own = r.app == HealthConnectHistory.OWN
                (app == null || r.app == app) && (from == null || r.t >= from) && (until == null || r.t < until) &&
                    (own || (allowed.read && (allowed.history || r.t >= month)))
            }.also { last = asked to it }
    }

    companion object {
        private const val PAGE = 5_000
        private const val PREFS = "debug_health_connect"
        private val ACCESS = setOf("all", "recent", "own", "ask", "unavailable", "phone")

        /** What the command saved, or null: the phone's Health Connect. */
        fun saved(context: Context): FakeHealthConnect? {
            // its preferences are credential-encrypted: none before the first unlock
            if (!context.userUnlocked) return null
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val access = prefs.getString("access", null) ?: return null
            return FakeHealthConnect(context, access, prefs.getBoolean("year", false))
        }

        /**
         * `HEALTHCONNECT_FAKE --es access all|recent|own|ask|unavailable|phone|off [--ez year true]`: what Health Connect
         * allows (`phone` = this phone's real permissions, with the made-up records) and a year of one-minute readings.
         * Saved, then the app process ends: open the app.
         */
        fun set(
            context: Context,
            intent: Intent,
        ) {
            val access = intent.getStringExtra("access")?.trim().orEmpty()
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            when (access) {
                "off" -> {
                    prefs.edit(commit = true) { clear() }
                }

                in ACCESS -> {
                    prefs.edit(commit = true) {
                        putString("access", access)
                        putBoolean("year", intent.getBooleanExtra("year", false))
                    }
                }

                else -> {
                    Log.w("SukraraDebug", "HEALTHCONNECT_FAKE: '$access' isn't one of $ACCESS or off; nothing changed")
                    return
                }
            }
            Log.i("SukraraDebug", "HEALTHCONNECT_FAKE: $access from the next start; ending the app process now")
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}
