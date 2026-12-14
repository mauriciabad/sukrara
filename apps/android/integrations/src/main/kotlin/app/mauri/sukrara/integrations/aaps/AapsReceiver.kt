// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.aaps

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * AAPS's broadcast on this phone (docs/54 I3; docs/53 §3.2). AAPS sends `info.nightscout.androidaps.status` to each app
 * that declares a receiver for it, by package, with no permission (its TizenPlugin.sendBroadcast), so this receiver is
 * exported and can't ask one. Its sender can't be told either (AAPS doesn't share its identity), so it takes the
 * broadcast only while AAPS itself is installed ([AapsSystem.PACKAGES]; AAPSClient's copy of another phone is refused),
 * reads only the typed extras it uses ([extras]), each range-checked, and never lets them do more than draw the pump:
 * nothing it says quiets an alert or reaches another device.
 */
class AapsReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != AapsExtras.ACTION) return
        if (!installed(context)) return
        take(intent)
    }

    companion object {
        /** AAPS (a build that drives a pump) is on this phone. */
        fun installed(context: Context): Boolean =
            AapsSystem.PACKAGES.any { pkg ->
                runCatching { context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)) }.isSuccess
            }

        /** [intent]'s extras into the feed (the debug build's AAPS command comes here directly: no AAPS on an emulator). */
        fun take(intent: Intent) {
            val x = runCatching { intent.extras?.let(::extras) }.getOrNull() ?: return
            AapsFeed.receive(x, System.currentTimeMillis() / 1000)
        }

        /** The extras Sukrara reads, by the types AAPS puts them with; another type or a missing key = null. */
        fun extras(b: Bundle): AapsExtras {
            fun long(k: String) = if (b.containsKey(k)) b.getLong(k, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE } else null

            fun int(k: String) = if (b.containsKey(k)) b.getInt(k, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } else null

            fun double(k: String) = if (b.containsKey(k)) b.getDouble(k, Double.NaN).takeIf { !it.isNaN() } else null
            return AapsExtras(
                pumpTimeStamp = long("pumpTimeStamp"),
                basalTimeStamp = long("basalTimeStamp"),
                iob = double("iob"),
                bolusIob = double("bolusIob"),
                basalIob = double("basalIob"),
                baseBasal = double("baseBasal"),
                tempBasalStart = long("tempBasalStart"),
                tempBasalDurationInMinutes = long("tempBasalDurationInMinutes"),
                tempBasalAbsolute = double("tempBasalAbsolute"),
                tempBasalPercent = int("tempBasalPercent"),
                pumpBattery = int("pumpBattery"),
                pumpReservoir = double("pumpReservoir"),
                phoneBattery = int("phoneBattery"),
                enactedTimeStamp = long("enactedTimeStamp"),
                progressPercent = int("progressPercent"),
            )
        }
    }
}

/**
 * The process-wide hand-off from [AapsReceiver] (started by the system) to the pump hub (the monitoring service attaches
 * [pumps]): the source appears with AAPS's first broadcast and leaves after [QUIET_S] without one, so AAPS's plugin turned
 * off takes its pump off the card (Nightscout's takes over long before, once the broadcast is old).
 */
object AapsFeed {
    /** Quiet this long, AAPS's source leaves the hub (and stops replaying at start). */
    const val QUIET_S = 6 * 3600L

    private val pump = AapsPump()
    private val heard = MutableStateFlow<Long?>(null)
    private val mutableUpdates = MutableSharedFlow<PumpUpdate>(replay = 1, extraBufferCapacity = 16)

    private val source =
        object : PumpSource {
            override val info = AapsPump.INFO
            override val updates: Flow<PumpUpdate> = mutableUpdates.asSharedFlow()
        }

    fun receive(
        x: AapsExtras,
        now: Long,
    ) {
        val u = synchronized(pump) { pump.read(x, now) } ?: return
        mutableUpdates.tryEmit(u)
        heard.value = now
    }

    /** AAPS's source while it broadcasts, null before its first broadcast and after [QUIET_S] of quiet. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val pumps: Flow<PumpSource?> =
        heard
            .transformLatest { t ->
                if (t == null) {
                    emit(false)
                } else {
                    emit(true)
                    delay(QUIET_S * 1000)
                    emit(false)
                }
            }.distinctUntilChanged()
            .map { if (it) source else null }
}
