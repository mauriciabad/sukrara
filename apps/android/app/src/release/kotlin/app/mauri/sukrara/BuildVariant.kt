// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import app.mauri.sukrara.car.CarFacts
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.integrations.garmin.ConnectIqPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Release builds: readings only ever come from the real sensor, the relays are the public ones and updates come from the
 * GitHub releases signed with the release key (the debug variant of this file adds test sources, a relay and an
 * update-server choice).
 */
internal object BuildVariant {
    /** Nothing makes a release fail on purpose. */
    @Suppress("UNUSED_PARAMETER")
    fun plantedFault(context: Context) = Unit

    /** Sukrara Aura always reaches the watch through Garmin Connect. */
    @Suppress("UNUSED_PARAMETER")
    fun connectIq(
        context: Context,
        log: (String) -> Unit,
    ): ConnectIqPort? = null

    @Suppress("UNUSED_PARAMETER")
    fun relayChoice(context: Context): String? = null

    /** The updater always reads the GitHub releases and trusts only the release key (#188). */
    @Suppress("UNUSED_PARAMETER")
    fun updateServer(context: Context): Pair<String, String>? = null

    /** LibreLinkUp and the LibreView sign-in always reach Abbott's hosts (`api(-<region>).libreview.io`, https). */
    @Suppress("UNUSED_PARAMETER")
    fun libreLinkUpServer(context: Context): Pair<String, String>? = null

    /** EasyView is always Medtrum's (https, `easyview.medtrum.eu` / `.fr`). */
    @Suppress("UNUSED_PARAMETER")
    fun easyViewServer(context: Context): Pair<String, String>? = null

    /** CareLink is always Medtronic's (https, `*.minimed.eu` / `*.minimed.com` from discovery). */
    @Suppress("UNUSED_PARAMETER")
    fun careLinkServer(context: Context): Pair<String, String>? = null

    /** Tandem Source is always Tandem's (https, `*.tandemdiabetes.com`). */
    @Suppress("UNUSED_PARAMETER")
    fun tandemServer(context: Context): Pair<String, String>? = null

    /** Dexcom Share's sign-in and readings always go to Dexcom in a release build. */
    @Suppress("UNUSED_PARAMETER")
    fun dexcomShareServer(context: Context): String? = null

    /** CareLink's sign-in opens in the browser's Auth Tab wherever it can (the WebView only where it can't). */
    @Suppress("UNUSED_PARAMETER")
    fun careLinkWebView(context: Context): Boolean = false

    /** Import history's LibreView page is always LibreView's own site (https://www.libreview.com). */
    @Suppress("UNUSED_PARAMETER")
    fun libreViewWeb(context: Context): String? = null

    /** The MiniMed source reads MiniMed Mobile's packages only, signed by Medtronic. */
    @Suppress("UNUSED_PARAMETER")
    fun miniMedPackage(context: Context): String? = null

    /** The Omnipod 5 reader reads Omnipod 5's package only. */
    @Suppress("UNUSED_PARAMETER")
    fun omnipod5Fake(context: Context): String? = null

    /** Of Android Auto and the car only what is known ([CarFacts]' defaults): no glucose where it can't be taken back. */
    @Suppress("UNUSED_PARAMETER")
    fun carFacts(context: Context): Flow<CarFacts> = flowOf(CarFacts())

    /** No pump is made up: each shows only with its own person's glucose. */
    val madeUpPumps: Set<String> = emptySet()

    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun hasWearerSource(graph: AppGraph): Boolean = false

    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun wearerSource(graph: AppGraph): ReadingSource? = null
}
