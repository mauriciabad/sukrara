// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.res.Resources
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.feature.sharing.setup.DexcomConnectOutcome
import app.mauri.sukrara.feature.sharing.setup.DexcomConnection
import app.mauri.sukrara.feature.sharing.setup.DexcomCountry
import app.mauri.sukrara.feature.sharing.setup.DexcomLocked
import app.mauri.sukrara.feature.sharing.setup.DexcomSourcePort
import app.mauri.sukrara.integrations.dexcomshare.DexcomConnectResult
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Setup's Connect step for Dexcom Share (docs/56) over the source. [deviceCountry]: the device's own country (ISO), not
 * the app's language, preselects the account's.
 */
class AppDexcomSource(
    private val source: DexcomShareSource,
    private val deviceCountry: () -> String = {
        Resources
            .getSystem()
            .configuration.locales[0]
            .country
    },
) : DexcomSourcePort {
    override val connection: Flow<DexcomConnection> =
        source.view
            .map { v ->
                DexcomConnection(
                    country = country(v.region ?: DexcomRegion.of(deviceCountry())),
                    name = v.name,
                    signedIn = v.signedIn && !v.signInAgain,
                    health = v.health,
                    newest = v.newest,
                    readyAt = v.sensor?.warmupEnd,
                    refusals = v.refusals,
                    locked =
                        v.locked?.let { (lock, until) ->
                            DexcomLocked(country(DexcomRegion.byId(lock.region) ?: DexcomRegion.Elsewhere), lock.name, until)
                        },
                )
            }.distinctUntilChanged()

    override suspend fun connect(
        country: DexcomCountry,
        name: String,
        password: String,
    ) = outcome(source.connect(region(country), name, password))

    override suspend fun recheck() = outcome(source.recheck())

    override suspend fun useAnyway() = outcome(source.useAnyway())

    override suspend fun accept(samePerson: Boolean) = outcome(source.accept(samePerson))

    override fun discard() = source.discard()

    private fun country(r: DexcomRegion) =
        when (r) {
            DexcomRegion.UnitedStates -> DexcomCountry.UnitedStates
            DexcomRegion.Japan -> DexcomCountry.Japan
            DexcomRegion.Elsewhere -> DexcomCountry.Another
        }

    private fun region(c: DexcomCountry) =
        when (c) {
            DexcomCountry.UnitedStates -> DexcomRegion.UnitedStates
            DexcomCountry.Japan -> DexcomRegion.Japan
            DexcomCountry.Another -> DexcomRegion.Elsewhere
        }

    private fun outcome(r: DexcomConnectResult): DexcomConnectOutcome =
        when (r) {
            DexcomConnectResult.Connected -> DexcomConnectOutcome.Connected
            DexcomConnectResult.NoGlucose -> DexcomConnectOutcome.NoGlucose
            DexcomConnectResult.Whose -> DexcomConnectOutcome.Whose
            DexcomConnectResult.Refused -> DexcomConnectOutcome.Refused
            DexcomConnectResult.Locked -> DexcomConnectOutcome.Locked
            DexcomConnectResult.RateLimited -> DexcomConnectOutcome.RateLimited
            DexcomConnectResult.Unreachable -> DexcomConnectOutcome.Unreachable
            DexcomConnectResult.Offline -> DexcomConnectOutcome.Offline
            DexcomConnectResult.Stopped -> DexcomConnectOutcome.Stopped
        }
}
