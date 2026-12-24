// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/** A Dexcom app on this phone, as setup lists it. [bluetooth]: Sukrara can read its sensor itself, beside the app (G7, ONE+). */
data class DexcomSetupApp(
    val pkg: String,
    val name: String,
    val version: String,
    val bluetooth: Boolean,
)

/**
 * The Dexcom app's notification as setup's *Read the Dexcom app* sees it (docs/56): Sukrara's notification [access] (and
 * Android's restricted settings on it, [restriction]), the Dexcom apps here ([apps]) and the one read ([app]; null = none
 * here, or several and none chosen), its version's [check] (running: [checking] done of total; [total] once done), how it is
 * going ([health]), the newest reading, a number of unknown age it shows now ([shows]), what a number that repeats is
 * ([repeats]), and the app's own name for the notification ([setting]).
 */
data class DexcomAppSetup(
    val access: Boolean = false,
    val restriction: AccessRestriction = AccessRestriction.None,
    val apps: List<DexcomSetupApp> = emptyList(),
    val app: DexcomSetupApp? = null,
    val check: AppCheck? = null,
    val checking: Pair<Int, Int>? = null,
    val total: Int = 0,
    val health: DexcomHealth = DexcomHealth.Waiting,
    val newest: Instant? = null,
    val shows: UndatedNumber? = null,
    val repeats: DexcomRepeats = DexcomRepeats(),
    val setting: String? = null,
) {
    /** The person has to say which one: several here and none chosen, or the one chosen is gone and another one was beside it. */
    val choose: Boolean get() = app == null && apps.isNotEmpty()

    /** The version can be read: its check passed. */
    val trusted: Boolean get() = check == AppCheck.Passed

    /** Everything a reading needs is done: the source may start. */
    val ready: Boolean get() = app != null && access && trusted
}

/** A screen *Read the Dexcom app* opens. */
enum class DexcomAppScreen {
    /** Sukrara's notification access (*Allow*). */
    Access,

    /** Sukrara's App info (*⋮ › Allow restricted settings*, there once Android refused the access). */
    AppInfo,

    /** The Dexcom app itself. */
    Dexcom,

    /** The Dexcom app's notification settings. */
    Notifications,

    /** *Send report*: the versions and the failed checks, never a reading. */
    Report,

    /** *Check for updates*: Sukrara's own. */
    Update,
}

/** Setup's way to the Dexcom app source (`:integrations`' DexcomAppSource, joined in `:app`). */
interface DexcomAppSetupPort {
    val state: Flow<DexcomAppSetup>

    /** Keeps the listener bound while the step is shown (the Dexcom app isn't the source yet). */
    fun hold(): AutoCloseable

    /** Look again (the step resumed: the access or the apps may have changed); checks the version when it hasn't been. */
    fun refresh()

    fun checkAgain()

    /** One of several Dexcom apps: the one with the sensor. */
    fun choose(pkg: String)

    fun open(screen: DexcomAppScreen)

    companion object {
        /** No Dexcom app source in this build or test. */
        val None =
            object : DexcomAppSetupPort {
                override val state: Flow<DexcomAppSetup> = flowOf(DexcomAppSetup())

                override fun hold() = AutoCloseable {}

                override fun refresh() = Unit

                override fun checkAgain() = Unit

                override fun choose(pkg: String) = Unit

                override fun open(screen: DexcomAppScreen) = Unit
            }
    }
}
