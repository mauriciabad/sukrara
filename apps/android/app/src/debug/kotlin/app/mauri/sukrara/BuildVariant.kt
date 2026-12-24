// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.debug.DebugFakes
import app.mauri.sukrara.debug.DebugFault
import app.mauri.sukrara.debug.DebugRelays
import app.mauri.sukrara.debug.FakeGarminConnect
import app.mauri.sukrara.debug.FakeHealthConnect
import app.mauri.sukrara.debug.SimulatorConnectIq
import app.mauri.sukrara.debug.SyntheticPump
import app.mauri.sukrara.debug.SyntheticSource
import app.mauri.sukrara.integrations.garmin.ConnectIqPort
import app.mauri.sukrara.integrations.healthconnect.HealthReader
import kotlinx.coroutines.withContext

/**
 * Debug builds: the DebugFakes `SYNTHETIC` source replaces the sensor while it's switched on, the relays are the
 * `RELAYS` command's choice, the updater's server the `UPDATES` command's and LibreLinkUp's the `LIBRELINKUP` command's
 * (release: never; the real sensor, the public relays, the GitHub releases and the release key, Abbott's hosts).
 */
internal object BuildVariant {
    /** The `FAULT` command's fault in the app's start (#312: the page that opens when Sukrara can't). */
    fun plantedFault(context: Context) = DebugFault.run(context)

    /** What the `RELAYS` command saved (null = nothing: `LaunchPlan` connects to no relay). */
    fun relayChoice(context: Context): String? = DebugRelays.choice(context)

    /**
     * The `UPDATES` command's local test server and the certificate it trusts (#188), or null: the GitHub releases and
     * the release key, as in a release build.
     */
    fun updateServer(context: Context): Pair<String, String>? = DebugFakes.updateServer(context)

    /**
     * The `LIBRELINKUP` command's local fake LibreLinkUp (scheme to host:port) for every region, or null: Abbott's hosts,
     * as in a release build.
     */
    fun libreLinkUpServer(context: Context): Pair<String, String>? = DebugFakes.libreLinkUpServer(context)

    /** The `MEDTRUM` command's local fake EasyView (scheme to host:port), or null: Medtrum's hosts. */
    fun easyViewServer(context: Context): Pair<String, String>? = DebugFakes.easyViewServer(context)

    /** The `CARELINK` command's local fake CareLink (scheme to host:port, tools/carelink-probe/fake.py), or null: Medtronic's. */
    fun careLinkServer(context: Context): Pair<String, String>? = DebugFakes.careLinkServer(context)

    /** The `TANDEM` command's local fake Tandem Source (scheme to host:port), or null: Tandem's hosts. */
    fun tandemServer(context: Context): Pair<String, String>? = DebugFakes.tandemServer(context)

    /** The `HEALTHCONNECT_FAKE` command's made-up records for Import history, or null: this phone's Health Connect. */
    fun healthConnect(context: Context): HealthReader? = FakeHealthConnect.saved(context)

    /** The `DEXCOMSHARE` command's fake server (a URL each region is a path of), null = Dexcom's own. */
    fun dexcomShareServer(context: Context): String? = DebugFakes.dexcomShareServer(context)

    /** The `CARELINK` command's `webview` choice: the sign-in's WebView even where an Auth Tab could open. */
    fun careLinkWebView(context: Context): Boolean = DebugFakes.careLinkWebView(context)

    /** The `LIBREVIEW_WEB` command's local fake page instead of LibreView's site (tools/librelinkup-probe/fake.py `/web/`), or null. */
    fun libreViewWeb(context: Context): String? = DebugFakes.libreViewWeb(context)

    /** The `MINIMED` command's stand-in for MiniMed Mobile (tools/minimed-fake), or null: MiniMed's packages only. */
    fun miniMedPackage(context: Context): String? = DebugFakes.miniMedPackage(context)

    /** The `OMNIPOD` command's stand-in for Omnipod 5: this build's own posts on its fake channel. */
    fun omnipod5Fake(context: Context): String? = context.packageName

    /** The `PUMP` command's made-up pump shows with anyone's glucose. */
    val madeUpPumps: Set<String> = setOf(SyntheticPump.ID)

    /** The `GARMIN_SIM` command's Connect IQ simulator instead of Garmin Connect, or null (release: always null). */
    fun connectIq(
        context: Context,
        log: (String) -> Unit,
    ): ConnectIqPort? =
        FakeGarminConnect.apps(context)?.let(::FakeGarminConnect)
            ?: if (SimulatorConnectIq.isOn(context)) SimulatorConnectIq(log) else null

    /** Whether [wearerSource] gives a source, without building it (the starter's cheap check). */
    suspend fun hasWearerSource(graph: AppGraph): Boolean = withContext(graph.dispatchers.io) { SyntheticSource.isOn(graph.app) }

    suspend fun wearerSource(graph: AppGraph): ReadingSource? =
        withContext(graph.dispatchers.io) {
            if (SyntheticSource.isOn(graph.app)) {
                SyntheticSource(
                    graph.clock,
                    SyntheticSource.shift(graph.app),
                    frozen = { SyntheticSource.isFrozen(graph.app) },
                    endsAt = SyntheticSource.endsAt(graph.app) ?: (graph.clock.now() + java.time.Duration.ofDays(10)),
                    readyAt = SyntheticSource.readyAt(graph.app),
                    lateMinutes = SyntheticSource.late(graph.app),
                    everyMinutes = SyntheticSource.every(graph.app),
                    backfillHours = SyntheticSource.hours(graph.app),
                    level = SyntheticSource.level(graph.app),
                )
            } else {
                null
            }
        }
}
