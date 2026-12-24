// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import android.content.Intent
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.feature.sharing.setup.MiniMedScreen
import app.mauri.sukrara.feature.sharing.setup.MiniMedSetup
import app.mauri.sukrara.feature.sharing.setup.MiniMedSetupPort
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.integrations.minimed.AndroidMiniMedPhone
import app.mauri.sukrara.integrations.minimed.CareLinkChannel
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedSource
import app.mauri.sukrara.integrations.minimed.connected
import app.mauri.sukrara.integrations.notifications.SelfCheckReport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Setup's *Read MiniMed Mobile* on the MiniMed source (`:integrations`): its page as the step shows it, the screens it
 * opens (Sukrara's access page, App info, Developer options, MiniMed Mobile and its notifications, the report, Sukrara's
 * update) and the unit question (Sukrara's unit setting; asked once).
 */
class AppMiniMedSetup(
    private val context: Context,
    private val source: MiniMedSource,
    private val careLink: CareLinkChannel,
    private val phone: AndroidMiniMedPhone,
    private val settings: SettingsRepository,
    private val appVersion: String,
    /** The MiniMed row picked (schema `source.careLinkOnly`) and its store. */
    private val careLinkOnly: Flow<Boolean> = flowOf(false),
    private val storeCareLinkOnly: suspend (Boolean) -> Unit = {},
) : MiniMedSetupPort {
    override val state: Flow<MiniMedSetup> =
        combine(
            source.page,
            settings.flow(GraphSettings.GlucoseUnitSetting),
            source.unitAsked,
            careLink.view.map { it.connected to (it.connected && it.role == CareLinkRole.Patient) }.distinctUntilChanged(),
            careLinkOnly,
        ) { p, unit, asked, (careLinkConnected, own), only ->
            MiniMedSetup(
                access = p.access,
                restriction = p.restriction,
                installed = p.pkg != null,
                version = p.versionName,
                check = p.check?.takeIf { p.checking == null } ?: if (p.checking != null) AppCheck.Checking else null,
                checking = p.checking?.let { it.done to it.total },
                passed = p.result?.passed ?: 0,
                total = p.result?.total ?: 0,
                devOptions = p.devOptions,
                channel = p.channel,
                newest = p.lastReading,
                lastPost = p.lastPost,
                since = p.since,
                message = p.message,
                messageKind = p.messageKind,
                messageLang = p.messageLang,
                unit = p.unit,
                sukraraUnit = GlucoseUnit.of(unit),
                unitAsked = asked,
                careLinkConnected = careLinkConnected,
                careLinkHistory = own,
                careLinkOnly = only,
            )
        }.distinctUntilChanged()

    override fun hold(): AutoCloseable = source.hold()

    override fun refresh() {
        source.refresh()
        if (phone.accessGranted()) source.ensureChecked()
    }

    override fun checkAgain() = source.checkAgain()

    override fun open(screen: MiniMedScreen) {
        val pkg = phone.installed()
        val intent: Intent? =
            when (screen) {
                MiniMedScreen.Access -> phone.access.page()
                MiniMedScreen.AppInfo -> phone.access.appInfo()
                MiniMedScreen.DevOptions -> phone.devWatch.page()
                MiniMedScreen.MiniMed -> pkg?.let { MiniMedApp.open(context, it) }
                MiniMedScreen.Notifications -> pkg?.let(MiniMedApp::notifications)
                MiniMedScreen.Report -> report()
                MiniMedScreen.Update -> Intent(NavTargets.ACTION_UPDATE_SUKRARA).setClass(context, MainActivity::class.java)
            }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent ?: return
        // the access page may be missing on some phones: every app's list instead
        if (screen == MiniMedScreen.Access) context.openPage(intent, phone.access.list()) else context.openPage(intent)
    }

    private fun report(): Intent {
        val p = source.page.value
        return SelfCheckReport.intent(context, MiniMedApp, p.pkg, p.versionName, p.result, p.channel.id, appVersion)
    }

    override suspend fun setCareLinkOnly(on: Boolean) = storeCareLinkOnly(on)

    override suspend fun answerUnit(switch: Boolean) {
        val unit = source.page.value.unit
        if (switch && unit != null) settings.set(GraphSettings.GlucoseUnitSetting, unit.key)
        source.unitAnswered()
    }
}

/** Opens a screen of MiniMed's channel from a page (the system's, MiniMed Mobile's): never crashes when it's missing. */
internal object MiniMedScreens {
    fun open(
        context: Context,
        intent: Intent,
    ) {
        context.openPage(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
