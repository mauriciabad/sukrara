// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.avatar.AvatarImage
import app.mauri.sukrara.designsystem.banner.Banner
import app.mauri.sukrara.designsystem.banner.BannerChoice
import app.mauri.sukrara.designsystem.banner.BannerSlot
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.Category
import app.mauri.sukrara.designsystem.rows.CategoryIcon
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.titleRes
import app.mauri.sukrara.designsystem.source.sourceSummary
import app.mauri.sukrara.feature.settings.follower.SettingsFromState
import app.mauri.sukrara.feature.settings.follower.settingsFromLabel
import app.mauri.sukrara.feature.settings.pens.pensGreyed
import app.mauri.sukrara.feature.settings.pump.InsulinPumpUi
import app.mauri.sukrara.feature.settings.pump.pumpRowSummary
import app.mauri.sukrara.feature.settings.pump.setRowSummary
import app.mauri.sukrara.feature.settings.search.OtherPage
import app.mauri.sukrara.feature.settings.search.RecentSearch
import app.mauri.sukrara.feature.settings.search.SearchEntry
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.feature.settings.search.SettingsIndex
import app.mauri.sukrara.feature.settings.search.SettingsSearchBar
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.feature.settings.source.sourceNames
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/** Where the start page's rows lead. */
class OverviewActions(
    val open: (SettingsRoute) -> Unit = {},
    /** Settings › Source: whose glucose and where it comes from (the app's page). */
    val openSource: () -> Unit = {},
    /** Source's *Choose pump*: the way out of a row that needs one. */
    val openChoosePump: () -> Unit = {},
    /** The service's own page under Source: a search result's row is there. */
    val openSourceService: () -> Unit = {},
    val openSensor: () -> Unit = {},
    val openSharing: () -> Unit = {},
    val openApps: () -> Unit = {},
    val unmuteAll: () -> Unit = {},
    /** *Share your data with your clinic*: Set up (the clinic upload's page) and Dismiss. */
    val openClinicUpload: () -> Unit = {},
    val openClinicTidepool: () -> Unit = {},
    val dismissClinicBanner: () -> Unit = {},
    /** Undo on the "Tip closed" snackbar. */
    val restoreClinicBanner: () -> Unit = {},
    /** The updates suggestion (the GitHub version): *Turn on*, *Not now* and its Undo. */
    val turnOnUpdates: () -> Unit = {},
    val dismissUpdatesBanner: () -> Unit = {},
    val restoreUpdatesBanner: () -> Unit = {},
    /** *Show closed tips*: home's and this page's closed tips can show again. */
    val restoreClosedTips: () -> Unit = {},
    /** Settings › Insulin pens can be used (the wearer's phone with NFC); else its row is greyed. */
    val pens: Boolean = false,
    /** This build has Settings › Infusion set, and there is a pump for it ([infusionSetPump]; without one it is greyed). */
    val infusionSet: Boolean = false,
    val infusionSetPump: Boolean = false,
    /** This build has Settings › Insulin pump (its row and its search rows). */
    val pumpOffered: Boolean = false,
    /** This build has the updater: the GitHub version, not the Google Play one (search shows its rows only then). */
    val updater: Boolean = true,
    /** The sharing profile (name and picture followers see). */
    val openProfile: () -> Unit = {},
    /** Backup of the sharing identity (password manager, recovery code). */
    val openBackup: () -> Unit = {},
    /** Export data (CSV / Nightscout JSON). */
    val openExport: () -> Unit = {},
    /** Import history (the wearer's phone). */
    val openImport: () -> Unit = {},
    /** *Finish setup*: setup's optional steps still open. */
    val openFinishSetup: () -> Unit = {},
) {
    /** Another feature's [page], for a search result on it or inside it. */
    internal fun openOther(page: OtherPage) =
        when (page) {
            OtherPage.Source -> openSource()
            OtherPage.SourceService -> openSourceService()
            OtherPage.Sensor -> openSensor()
            OtherPage.Sharing -> openSharing()
            OtherPage.Apps -> openApps()
            OtherPage.Profile -> openProfile()
            OtherPage.Backup -> openBackup()
            OtherPage.Export -> openExport()
            OtherPage.Import -> openImport()
        }
}

/**
 * The settings start page: *Share your data with your clinic* until set up, Mute all's state with Unmute, then one row per
 * page in the order of docs/35 (as AOSP Settings' homepage, `top_level_settings.xml`: groups of coloured icons, each
 * row titled as the page it opens): [Alerts · Alert reliability] [Source] [Settings from · Readings · Graph · Metrics] [Status
 * bar · Lock screen] [Sensor · Insulin pens · Insulin pump · Infusion set] [Sharing · Share with apps · Backup · Import and export]
 * [Show closed tips · Advanced · Guides · Help and feedback · About].
 */
@Composable
fun SettingsOverviewContent(
    alertsOn: Boolean,
    alerts: AlertUiState,
    readiness: AlertReadiness,
    clock: Clock,
    actions: OverviewActions,
    appsShared: Set<AppOutput> = emptySet(),
    clinicBanner: Boolean = false,
    closedTips: Int = 0,
    sharing: OverviewSharing = OverviewSharing(),
    /** A follower's *Settings from* (null on the wearer's phone: its row is greyed). */
    settingsFrom: SettingsFromState? = null,
    /** The search's recent queries; [searchQuery]: open with the search open on it (the gallery's search states). */
    recent: RecentSearch = RecentSearch(),
    searchQuery: String? = null,
    /** Other features' rows the search finds ([SettingsDeps.moreSearch]). */
    moreSearch: List<SearchEntry> = emptyList(),
    /** The GitHub version's daily update check is off and not answered: its suggestion comes before the clinic's. */
    updatesBanner: Boolean = false,
    /** Setup's optional steps still open, by title (the *Finish setup* row's summary); null = none, no row. */
    setupExtras: String? = null,
    /** The features Android blocks: the Sharing / Share with apps row says the first in the warning colour (docs/40). */
    blocked: List<BlockedFeature> = emptyList(),
    /** What About's row says: the version, or the update waiting. */
    about: OverviewAbout = OverviewAbout(),
    /** What the phone runs on (the *Source* row's summary) and the name of the person a stream follows. */
    source: SourceSpec? = null,
    sourceName: String? = null,
    /** Settings › Source's own state: the row names the sensor and the pump that arrive. */
    sourceNow: SourceNow? = null,
    /** The pump and the set as Settings › Insulin pump knows them: what their rows say. */
    pump: InsulinPumpUi? = null,
    /** A Libre of this person's read here: its page has LibreView ([SourceNow.libreView]). */
    ownSensor: Boolean = true,
    onBack: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val closedText = stringResource(R.string.st_tip_closed)
    val shownText = stringResource(R.string.st_tips_shown)
    val undoText = stringResource(R.string.st_undo)
    val updatesOnText = stringResource(R.string.st_updates_banner_on)
    var found by remember { mutableIntStateOf(0) }
    SettingsPage(stringResource(R.string.st_settings_title), onBack, snackbar = snackbar) {
        SettingsSearchBar(
            // the menu's path: each page above the result first, so Back walks up as from the menus
            onOpen = { path ->
                SettingsIndex.inside(path.first())?.let(actions::openOther)
                // a greyed row that doesn't open: it is found on this page, and drawn again so it flashes
                if (path.last() == SettingsRoute.Overview) found++ else path.forEach(actions.open)
            },
            onOpenOther = actions::openOther,
            pump = actions.pumpOffered,
            wearer = sharing.wearer,
            updater = actions.updater,
            linked = settingsFrom != null,
            recent = recent,
            initialQuery = searchQuery,
            more = moreSearch,
        )

        // a closed tip says so, with Undo; Settings › Show closed tips brings it back later
        fun close(
            dismiss: () -> Unit,
            restore: () -> Unit,
        ) {
            haptics.confirm()
            dismiss()
            scope.launch {
                val result = snackbar.showSnackbar(closedText, undoText, withDismissAction = true, duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) restore()
            }
        }
        val updates =
            Banner(
                "updates",
                DsR.drawable.ds_ic_update,
                stringResource(R.string.st_updates_banner_title),
                stringResource(R.string.st_updates_banner_text),
                null,
                {},
                null,
                // opt-in (F-Droid's rule): two equal pills
                choices =
                    listOf(
                        BannerChoice(stringResource(R.string.st_updates_banner_turn_on), null) {
                            haptics.toggle(true)
                            actions.turnOnUpdates()
                            scope.launch {
                                snackbar.showSnackbar(
                                    updatesOnText,
                                    withDismissAction = true,
                                    duration = SnackbarDuration.Short,
                                )
                            }
                        },
                        BannerChoice(stringResource(R.string.st_updates_banner_not_now), null) {
                            close(actions.dismissUpdatesBanner, actions.restoreUpdatesBanner)
                        },
                    ),
            )
        val clinic =
            Banner(
                "clinic",
                DsR.drawable.ds_ic_cloud_upload,
                stringResource(R.string.st_clinic_title),
                stringResource(R.string.st_clinic_text),
                null,
                {},
                { close(actions.dismissClinicBanner, actions.restoreClinicBanner) },
                choices =
                    listOf(
                        BannerChoice(
                            stringResource(R.string.st_clinic_libreview),
                            Service.LibreView,
                            actions.openClinicUpload,
                        ),
                        BannerChoice(
                            stringResource(R.string.st_clinic_tidepool),
                            Service.Tidepool,
                            actions.openClinicTidepool,
                        ),
                    ),
            )
        BannerSlot(
            when {
                updatesBanner -> updates
                clinicBanner -> clinic
                else -> null
            },
        )
        // setup's optional steps left for later (#181): first, as stock Settings' "Finish setting up" suggestion; gone
        // once each is answered
        if (setupExtras != null) {
            SettingsGroup {
                NavigationRow(
                    stringResource(R.string.st_finish_setup),
                    actions.openFinishSetup,
                    summary = setupExtras,
                    leading = { CategoryIcon(DsR.drawable.ds_ic_check_circle, Category.Blue) },
                )
            }
        }
        if (sharing.wearer) {
            SettingsGroup {
                val name = sharing.name?.takeIf { it.isNotBlank() }
                NavigationRow(
                    name ?: stringResource(R.string.st_profile_add_name),
                    actions.openProfile,
                    summary = stringResource(R.string.st_profile_summary),
                    // the picture followers see (the grey initial until one is chosen), decorative: the name says who
                    leading = { AvatarImage(sharing.avatar, name.orEmpty(), size = 40.dp) },
                )
            }
        } else {
            // nobody follows this phone: there is no name to edit, so its page doesn't open
            SettingsGroup {
                key(found) {
                    NavigationRow(
                        stringResource(R.string.st_profile_title),
                        actions.openProfile,
                        summary = stringResource(R.string.st_profile_summary),
                        leading = { SectionIcon(Section.Profile) },
                        greyed = Greyed(stringResource(DsR.string.ds_only_your_glucose)),
                        opensGreyed = false,
                    )
                }
            }
        }
        MuteAllStrip(alerts, clock, actions.unmuteAll) { actions.open(SettingsRoute.Alerts) }
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_alerts_title),
                { actions.open(SettingsRoute.Alerts) },
                summary = stringResource(if (alertsOn) R.string.st_overview_alerts_on else R.string.st_overview_alerts_off),
                leading = { SectionIcon(Section.Alerts) },
            )
            NavigationRow(
                stringResource(R.string.st_reliability_title),
                { actions.open(SettingsRoute.Reliability) },
                summary =
                    readiness.firstProblem?.let { stringResource(R.string.st_overview_reliability_problem, readiness.missing.size) }
                        ?: stringResource(R.string.st_reliability_ready),
                leading = { SectionIcon(Section.Reliability) },
            )
        }
        // where the glucose comes from (docs/44): the in of *Share with apps*' out, right after what alerts need
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_source_title),
                actions.openSource,
                summary =
                    sourceNow?.let { sourceNames(it) } ?: source?.let { sourceSummary(it, sourceName) }
                        ?: stringResource(R.string.st_source_not_chosen),
                leading = { SectionIcon(Section.Source) },
            )
        }
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_from_title),
                { actions.open(SettingsRoute.SettingsFrom) },
                summary = settingsFrom?.let { settingsFromLabel(it) } ?: stringResource(R.string.st_from_what),
                leading = { SectionIcon(Section.SettingsFrom) },
                greyed = greyedUnless(settingsFrom != null, stringResource(R.string.st_from_needs)),
            )
            NavigationRow(
                stringResource(R.string.st_readings_title),
                { actions.open(SettingsRoute.Readings) },
                summary = stringResource(R.string.st_overview_readings),
                leading = { SectionIcon(Section.Readings) },
            )
            NavigationRow(
                stringResource(R.string.st_graph_title),
                { actions.open(SettingsRoute.Graph) },
                summary = stringResource(R.string.st_overview_graph),
                leading = { SectionIcon(Section.Graph) },
            )
            NavigationRow(
                stringResource(R.string.st_metrics_title),
                { actions.open(SettingsRoute.Metrics) },
                summary = stringResource(R.string.st_overview_metrics),
                leading = { SectionIcon(Section.Metrics) },
            )
        }
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_statusbar_title),
                { actions.open(SettingsRoute.StatusBar) },
                summary = stringResource(R.string.st_overview_statusbar),
                leading = { SectionIcon(Section.StatusBar) },
            )
            NavigationRow(
                stringResource(R.string.st_lock_title),
                { actions.open(SettingsRoute.LockScreen) },
                summary = stringResource(R.string.st_overview_lock),
                leading = { SectionIcon(Section.LockScreen) },
            )
        }
        // the devices on the body: the sensor (with when it ends inside), the pens, the pump and its set
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_sensor),
                actions.openSensor,
                summary = stringResource(if (ownSensor) R.string.st_sensor_summary else R.string.st_sensor_summary_other),
                leading = { SectionIcon(Section.Sensor) },
            )
            NavigationRow(
                stringResource(R.string.st_pens_title),
                { actions.open(SettingsRoute.Pens) },
                summary = stringResource(R.string.st_overview_pens),
                greyed = pensGreyed(actions.pens, source),
                leading = { SectionIcon(Section.Pens) },
            )
            // always there: without a pump it has *Choose pump*
            if (actions.pumpOffered) {
                NavigationRow(
                    stringResource(R.string.st_pump_title),
                    { actions.open(SettingsRoute.Pump) },
                    summary = pumpRowSummary(pump),
                    leading = { SectionIcon(Section.Pump) },
                )
            }
            // the one row that doesn't open while it is greyed (the owner's, #315)
            if (actions.infusionSet) {
                NavigationRow(
                    stringResource(R.string.st_set_title),
                    { actions.open(SettingsRoute.InfusionSet) },
                    summary = pump?.takeIf { actions.infusionSetPump }?.let { setRowSummary(it) } ?: stringResource(R.string.st_ipump_set),
                    greyed =
                        greyedUnless(
                            actions.infusionSetPump,
                            stringResource(R.string.st_set_needs_pump),
                            GreyedFix(stringResource(DsR.string.ds_choose_pump), actions.openChoosePump),
                        ),
                    opensGreyed = false,
                    leading = { SectionIcon(Section.InfusionSet) },
                )
            }
        }
        // your data: live to people, live to apps, an automatic copy, files you make yourself
        SettingsGroup {
            // a blocked feature marks the row whose page has its fix (as stock Settings marks a row that needs you)
            val sharingBlocked = blocked.firstOrNull { it in SHARING_FEATURES }
            NavigationRow(
                stringResource(R.string.st_sharing),
                actions.openSharing,
                summary = sharingBlocked?.let { stringResource(it.titleRes()) } ?: stringResource(R.string.st_sharing_summary),
                leading = { SectionIcon(Section.Sharing) },
                warning = sharingBlocked != null,
            )
            val appsBlocked = blocked.firstOrNull { it !in SHARING_FEATURES }
            NavigationRow(
                stringResource(R.string.st_apps),
                actions.openApps,
                summary = appsBlocked?.let { stringResource(it.titleRes()) } ?: appsSummary(appsShared),
                leading = { SectionIcon(Section.Apps) },
                warning = appsBlocked != null,
            )
            if (sharing.wearer) {
                NavigationRow(
                    stringResource(R.string.st_backup_title),
                    actions.openBackup,
                    summary =
                        stringResource(
                            when (sharing.backup) {
                                BackupState.Saved -> R.string.st_backup_saved
                                BackupState.NotSaved -> R.string.st_backup_not_saved
                                BackupState.NoIdentity -> R.string.st_backup_no_identity
                                BackupState.Unreadable -> R.string.st_backup_unreadable
                                BackupState.Paused -> R.string.st_backup_paused
                            },
                        ),
                    leading = {
                        val needsYou = sharing.backup == BackupState.NotSaved || sharing.backup == BackupState.Unreadable
                        CategoryIcon(
                            Section.Backup.icon,
                            when {
                                needsYou -> Category.Red
                                sharing.backup == BackupState.Paused -> Category.Orange
                                else -> Category.Green
                            },
                        )
                    },
                )
            } else {
                // what it saves is the identity this phone shares with: there is none, so its page doesn't open
                key(found) {
                    NavigationRow(
                        stringResource(R.string.st_backup_title),
                        actions.openBackup,
                        summary = stringResource(R.string.st_see_backup),
                        leading = { SectionIcon(Section.Backup) },
                        greyed = Greyed(stringResource(DsR.string.ds_only_your_glucose)),
                        opensGreyed = false,
                    )
                }
            }
            NavigationRow(
                stringResource(R.string.st_files_title),
                { actions.open(SettingsRoute.ImportExport) },
                summary = stringResource(R.string.st_overview_files),
                leading = { SectionIcon(Section.ImportExport) },
            )
        }
        SettingsGroup {
            if (closedTips > 0) {
                // brings the tips back here and on home (nothing opens): an action, confirmed by the haptic and the snackbar
                ActionRow(
                    stringResource(R.string.st_show_closed_tips),
                    {
                        haptics.confirm()
                        actions.restoreClosedTips()
                        scope.launch { snackbar.showSnackbar(shownText, withDismissAction = true, duration = SnackbarDuration.Short) }
                    },
                    summary = pluralStringResource(R.plurals.st_closed_tips, closedTips, closedTips),
                    leading = { CategoryIcon(DsR.drawable.ds_ic_lightbulb, Category.Grey) },
                )
            }
            NavigationRow(
                stringResource(R.string.st_adv_title),
                {
                    actions.open(SettingsRoute.Advanced)
                },
                summary =
                    stringResource(
                        R.string.st_adv_overview_summary,
                    ),
                leading = { SectionIcon(Section.Advanced) },
            )
            NavigationRow(
                stringResource(R.string.st_guides_title),
                { actions.open(SettingsRoute.Guides) },
                summary = stringResource(R.string.st_guides_summary),
                leading = { SectionIcon(Section.Guides) },
            )
            NavigationRow(
                stringResource(R.string.st_help_title),
                { actions.open(SettingsRoute.Help) },
                summary = stringResource(R.string.st_help_summary),
                leading = { SectionIcon(Section.Help) },
            )
            NavigationRow(
                stringResource(R.string.st_about_title),
                { actions.open(SettingsRoute.About) },
                summary = aboutSummary(about, actions.updater),
                leading = { SectionIcon(Section.About) },
            )
        }
    }
}

/** About's row on the start page: the installed [version] ("" = unknown: no summary) and the [update] found, if any. */
data class OverviewAbout(
    val version: String = "",
    val update: String? = null,
)

/**
 * About's summary (the owner, 2026-11-15: "a description, like updates, and links", then "only 1 line"): an update
 * found says so (*Update available: 0.14.6*); else the version and what the page has, the updater only in the GitHub
 * version (*Version 0.14.5 · updates and links*, Google Play *Version 0.14.5 · links*). One line on a phone in every
 * language (AboutSummaryTest).
 */
@Composable
private fun aboutSummary(
    about: OverviewAbout,
    updater: Boolean,
): String? =
    when {
        about.update != null -> stringResource(R.string.st_update_available, about.update)
        about.version.isEmpty() -> null
        updater -> stringResource(R.string.st_overview_about_updates, about.version)
        else -> stringResource(R.string.st_overview_about, about.version)
    }

/** The blocked features whose fix is on Settings › Sharing (the others are on Share with apps). */
private val SHARING_FEATURES = setOf(BlockedFeature.BluetoothSharing, BlockedFeature.BluetoothFollowing)

/** "LibreView · Nightscout upload · xDrip+ server", or what the page is for while nothing is on. */
@Composable
private fun appsSummary(on: Set<AppOutput>): String {
    if (on.isEmpty()) return stringResource(R.string.st_apps_summary)
    val names =
        on.sortedBy { it.ordinal }.map {
            when (it) {
                AppOutput.LibreView -> stringResource(R.string.st_apps_libreview)
                AppOutput.NightscoutUpload -> stringResource(R.string.st_apps_nightscout)
                AppOutput.XdripServer -> stringResource(R.string.st_apps_xdrip)
                AppOutput.NightscoutApi -> stringResource(R.string.st_apps_nightscout_api)
                AppOutput.Tidepool -> stringResource(R.string.st_apps_tidepool)
                AppOutput.Broadcasts -> stringResource(R.string.st_apps_broadcasts)
                AppOutput.HealthConnect -> stringResource(R.string.st_apps_health_connect)
            }
        }
    return names.joinToString(" · ")
}
