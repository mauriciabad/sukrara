// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.feature.sharing.HistoryLoss
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/** Where a Dexcom account was made, in the order the field offers them: each has its own server. */
enum class DexcomCountry { UnitedStates, Japan, Another }

/** The Dexcom Share source as setup's Connect step sees it (docs/56). */
data class DexcomConnection(
    /** The saved account's country, else the device's. */
    val country: DexcomCountry = DexcomCountry.Another,
    /** The saved account's name, "" = none. */
    val name: String = "",
    /** An account is saved with a password Dexcom took. */
    val signedIn: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    val newest: Instant? = null,
    /** The sensor's warm-up end, when the person set its start and it hasn't passed. */
    val readyAt: Instant? = null,
    /** Refusals since the last sign-in Dexcom took: from the second, what more tries do is said. */
    val refusals: Int = 0,
    /** The account Dexcom said is locked, null = none. */
    val locked: DexcomLocked? = null,
)

/** An account Dexcom locked for a while: a new try before [until] makes it longer. Any other account may be tried. */
data class DexcomLocked(
    val country: DexcomCountry,
    val name: String,
    val until: Instant,
) {
    /** Until when *Sign in* waits for the account of [typed] in [country] at [now], null = it may be tried. */
    fun waits(
        country: DexcomCountry,
        typed: String,
        now: Instant,
    ): Instant? = until.takeIf { it.isAfter(now) && country == this.country && DexcomShare.sameAccount(name, typed) }

    override fun toString() = "DexcomLocked(***)"
}

/** The answer of *Sign in*, *Try again* and *Use it anyway*. */
enum class DexcomConnectOutcome {
    /** Signed in, and read from now on. */
    Connected,

    /** Dexcom took the account, and Share has no glucose: it waits, nothing changed yet. */
    NoGlucose,

    /** Another account than the one whose readings this phone holds: it waits, nothing changed yet. */
    Whose,

    /** The country, the name or the password: Dexcom doesn't say which. */
    Refused,

    /** Too many refusals: Dexcom locked the account for a while. */
    Locked,

    RateLimited,

    Unreachable,

    Offline,

    /** Dexcom changed or closed the service. */
    Stopped,
}

/** Setup's way to the Dexcom Share source (`:integrations`' account and source, joined in `:app`). */
interface DexcomSourcePort {
    val connection: Flow<DexcomConnection>

    /** One try with what the person typed; the account read until now stays until this one is read. */
    suspend fun connect(
        country: DexcomCountry,
        name: String,
        password: String,
    ): DexcomConnectOutcome

    /** *Try again* on the account that waits without glucose: no new sign-in. */
    suspend fun recheck(): DexcomConnectOutcome

    /** *Use it anyway*: the account that waits without glucose is read. */
    suspend fun useAnyway(): DexcomConnectOutcome

    /** The account that waits is read; [samePerson] = the person said it is the same one's. */
    suspend fun accept(samePerson: Boolean): DexcomConnectOutcome

    /** *Cancel*, *Change account*: the account that waited is dropped, the one read stays. */
    fun discard()

    companion object {
        /** No Dexcom Share source in this build or test. */
        val None =
            object : DexcomSourcePort {
                override val connection: Flow<DexcomConnection> = flowOf(DexcomConnection())

                override suspend fun connect(
                    country: DexcomCountry,
                    name: String,
                    password: String,
                ) = DexcomConnectOutcome.Unreachable

                override suspend fun recheck() = DexcomConnectOutcome.Unreachable

                override suspend fun useAnyway() = DexcomConnectOutcome.Unreachable

                override suspend fun accept(samePerson: Boolean) = DexcomConnectOutcome.Unreachable

                override fun discard() = Unit
            }
    }
}

/** The Connect step's own state: the last attempt, whether one is running, and what it waits for. */
data class DexcomUi(
    val connection: DexcomConnection = DexcomConnection(),
    val connecting: Boolean = false,
    /** Signed in to an account without glucose: *Try again*, *Use it anyway* or *Change account*. */
    val waiting: Boolean = false,
    /** The last attempt's answer (null = none in this visit). */
    val result: DexcomConnectOutcome? = null,
    /** Another account answered while one is read: whose it is, before anything changes; null = nothing asked. */
    val whose: DexcomWhose? = null,
)

/** *Is it the same person?* for an account Share doesn't name: [person] = whose glucose the one read until now is. */
data class DexcomWhose(
    val person: Person,
    /** What goes when it is someone else's. */
    val loss: HistoryLoss,
    /** *Someone else* was picked: what goes is said before it goes. */
    val deleting: Boolean = false,
)
