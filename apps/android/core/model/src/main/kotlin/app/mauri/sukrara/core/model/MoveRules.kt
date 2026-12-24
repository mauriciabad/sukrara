// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.platform.Duration
import app.mauri.sukrara.core.platform.Instant
import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.durationOfSeconds
import app.mauri.sukrara.core.platform.epochSecond
import app.mauri.sukrara.core.platform.minus

/**
 * One LibreView maintenance window of the LibreLinkUp account's region (contracts/sources/librelinkup/status.json,
 * docs/45): [start] to [end]; [live] = Abbott marks it in progress.
 */
data class MaintenanceWindow(
    val start: Instant,
    val end: Instant,
    val live: Boolean = false,
)

/**
 * docs/44 "The move": when Sukrara may offer to read the sensor itself instead of an online source. THE never-rules
 * every offer shares (LibreView maintenance's quiet *Read the sensor in Sukrara*, home's move tip, the LibreLinkUp
 * sensor's end), so they never disagree: your own glucose, a sensor family Sukrara has tested directly, uploaded by the
 * app whose sensors Sukrara has taken over (the FreeStyle Libre 3 app), and no loop or pump app holding the CGM (a
 * takeover would cut it off from the pump). Never on the Mac (no phone app is the point), never a notification.
 */
object MoveRules {
    /**
     * Loop and pump apps that may hold the CGM (docs/44: AAPS, CamAPS FX, Omnipod 5, Tandem, CareLink's MiniMed
     * Mobile), their Play Store ids: one installed = no offer.
     */
    val LOOP_APPS: List<String> =
        listOf(
            "info.nightscout.androidaps",
            "com.camdiab.fx_alert.mgdl",
            "com.camdiab.fx_alert.mmoll",
            "com.camdiab.fx_alert.mmoll.ca",
            "com.insulet.myblue.pdm",
            "com.tandemdiabetes.tconnect",
            "com.tandemdiabetes.mobi",
            "com.medtronic.diabetes.minimedmobile.eu",
            "com.medtronic.diabetes.minimedmobile.us",
        )

    /**
     * LibreLinkUp's sensor product type `pt` of a family Sukrara has tested directly (docs/44: today Libre 3 / 3 Plus,
     * `pt` 4; 3 is a Libre 2 / 2 Plus); unknown = no offer.
     */
    fun testedFamily(pt: Int?): Boolean = pt == 4

    /** LibreLinkUp's device type (`dtid`) of the FreeStyle Libre 3 app (contracts/treatments: 40066 / 40067 = LibreLink). */
    const val LIBRE3_APP: Int = 40068

    /**
     * The glucose is uploaded by the FreeStyle Libre 3 app ([LIBRE3_APP]): `pt` 4 also matches the new *Libre* app,
     * whose sensors Sukrara has never taken over (#268); unknown (0, not said yet) = no offer.
     */
    fun libre3App(deviceType: Int?): Boolean = deviceType == LIBRE3_APP

    /**
     * Whether reading the sensor in Sukrara may be offered: your glucose, a tested family uploaded by the Libre 3 app,
     * no loop or pump app.
     */
    fun mayOffer(
        yours: Boolean,
        testedFamily: Boolean,
        loopApp: Boolean,
        libre3App: Boolean,
    ): Boolean = yours && testedFamily && libre3App && !loopApp

    /**
     * *LibreLinkUp* picked for your own glucose (setup, Settings › Source): recommend reading the sensor directly first,
     * and explain it on the direct option. The same never-rules as [mayOffer], with what is known at the pick: the
     * LibreLinkUp account's sensor once it has been read ([testedFamily] by `pt`, [libre3App] by `dtid`; null = not
     * known yet), else the FreeStyle Libre 3 app on this phone ([libre3AppHere]: the sensor is likely right here). Any
     * known fact against it (a Libre 2, the new *Libre* app) = no recommendation; a loop or pump app = never.
     */
    fun recommendDirect(
        loopApp: Boolean,
        testedFamily: Boolean?,
        libre3App: Boolean?,
        libre3AppHere: Boolean,
    ): Boolean {
        if (loopApp || testedFamily == false || libre3App == false) return false
        return (testedFamily == true && libre3App == true) || libre3AppHere
    }

    /** How long LibreLinkUp must have delivered before home's tip (two days and nights are the evidence; docs/44). */
    val TIP_EVIDENCE: Duration = durationOfSeconds(3 * 86_400)

    /** The share of [TIP_EVIDENCE]'s minutes with a LibreLinkUp reading: it works, so reading the sensor here will too. */
    const val TIP_COVERAGE: Double = 0.95

    /** The tip shows from 08:00 to 21:00 local time: never at night (the person isn't choosing apps then). */
    const val TIP_FROM_HOUR: Int = 8
    const val TIP_UNTIL_HOUR: Int = 21

    /**
     * LibreLinkUp delivered steadily over the last [TIP_EVIDENCE]: [readings] (the times of its stored readings, any
     * order) cover at least [TIP_COVERAGE] of the minutes from [now] back. No readings before then = not yet.
     */
    fun covered(
        readings: List<Instant>,
        now: Instant,
    ): Boolean {
        val from = now.minus(TIP_EVIDENCE)
        val minutes = readings.filter { !it.isBefore(from) && !it.isAfter(now) }.mapTo(HashSet()) { it.epochSecond / 60 }
        return minutes.size >= TIP_EVIDENCE.toMinutes() * TIP_COVERAGE
    }

    /**
     * Home's tip *Read your sensor in Sukrara* (#268) is due now: the move may be offered ([mayOffer]), LibreLinkUp
     * [covered] the evidence, it is daytime in [zone], no alert is [alerting] and LibreView isn't in [maintenance] (the
     * tip never competes with glucose or with a wait that has its own way out).
     */
    fun tipDue(
        offered: Boolean,
        covered: Boolean,
        now: Instant,
        zone: ZoneId,
        alerting: Boolean,
        maintenance: Boolean,
    ): Boolean {
        val hour = now.atZone(zone).toLocalTime().getHour()
        return offered && covered && hour >= TIP_FROM_HOUR && hour < TIP_UNTIL_HOUR && !alerting && !maintenance
    }
}
