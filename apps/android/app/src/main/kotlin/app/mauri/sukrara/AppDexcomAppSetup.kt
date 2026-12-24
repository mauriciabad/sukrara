// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import android.content.Intent
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.feature.sharing.setup.DexcomAppScreen
import app.mauri.sukrara.feature.sharing.setup.DexcomAppSetup
import app.mauri.sukrara.feature.sharing.setup.DexcomAppSetupPort
import app.mauri.sukrara.feature.sharing.setup.DexcomSetupApp
import app.mauri.sukrara.integrations.dexcomapp.AndroidDexcomPhone
import app.mauri.sukrara.integrations.dexcomapp.DexcomApp
import app.mauri.sukrara.integrations.dexcomapp.DexcomAppSource
import app.mauri.sukrara.integrations.dexcomapp.DexcomOnPhone
import app.mauri.sukrara.integrations.notifications.SelfCheckReport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Setup's *Read the Dexcom app* on the Dexcom app source (`:integrations`): its page as the step shows it and the screens it
 * opens (Sukrara's access page, App info, the Dexcom app and its notifications, the report, Sukrara's update). Settings ›
 * Source's page opens the same ones.
 */
class AppDexcomAppSetup(
    private val context: Context,
    private val source: DexcomAppSource,
    private val phone: AndroidDexcomPhone,
    private val appVersion: String,
) : DexcomAppSetupPort {
    override val state: Flow<DexcomAppSetup> =
        source.page
            .map { p ->
                DexcomAppSetup(
                    access = p.access,
                    restriction = p.restriction,
                    apps = p.apps.map(::app),
                    app = p.app?.let(::app),
                    check = if (p.checking != null) AppCheck.Checking else p.check,
                    checking = p.checking?.let { it.done to it.total },
                    total = p.result?.total ?: 0,
                    health = p.health,
                    newest = p.lastReading,
                    shows = p.shows,
                    repeats = p.repeats,
                    setting = p.settingName,
                )
            }.distinctUntilChanged()

    /** The G6 takes one phone: read by Bluetooth it would leave its app; a G7 and a ONE+ take both. */
    private fun app(a: DexcomOnPhone) =
        DexcomSetupApp(a.pkg, a.name, a.version, bluetooth = DexcomApp.layout(a.pkg) == DexcomApps.QuickGlance)

    override fun hold(): AutoCloseable = source.hold()

    override fun refresh() {
        source.refresh()
        if (phone.accessGranted()) source.ensureChecked()
    }

    override fun checkAgain() = source.checkAgain()

    override fun choose(pkg: String) {
        source.choose(pkg)
        source.ensureChecked()
    }

    override fun open(screen: DexcomAppScreen) {
        val pkg =
            source.page.value.app
                ?.pkg
        val intent: Intent? =
            when (screen) {
                DexcomAppScreen.Access -> phone.access.page()
                DexcomAppScreen.AppInfo -> phone.access.appInfo()
                DexcomAppScreen.Dexcom -> pkg?.let { DexcomApp.open(context, it) }
                DexcomAppScreen.Notifications -> pkg?.let(DexcomApp::notifications)
                DexcomAppScreen.Report -> report()
                DexcomAppScreen.Update -> Intent(NavTargets.ACTION_UPDATE_SUKRARA).setClass(context, MainActivity::class.java)
            }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent ?: return
        // the access page may be missing on some phones: every app's list instead
        if (screen == DexcomAppScreen.Access) context.openPage(intent, phone.access.list()) else context.openPage(intent)
    }

    private fun report(): Intent {
        val p = source.page.value
        return SelfCheckReport.intent(context, DexcomApp, p.app?.pkg, p.app?.version, p.result, p.health.id, appVersion)
    }
}
