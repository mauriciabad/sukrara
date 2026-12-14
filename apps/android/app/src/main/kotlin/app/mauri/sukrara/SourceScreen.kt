// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.follower.settingsFromLabel
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsActions
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsViewModel
import app.mauri.sukrara.feature.settings.source.AlsoSaved
import app.mauri.sukrara.feature.settings.source.JugglucoHistoryRow
import app.mauri.sukrara.feature.settings.source.SourceActions
import app.mauri.sukrara.feature.settings.source.SourcePageContent
import app.mauri.sukrara.feature.settings.source.SourcePageState
import app.mauri.sukrara.feature.sharing.FollowBehindDialogs
import app.mauri.sukrara.feature.sharing.LeaveFacts
import app.mauri.sukrara.feature.sharing.follower.FollowingPage
import app.mauri.sukrara.feature.sharing.follower.FollowingViewModel
import app.mauri.sukrara.feature.sharing.setup.MiniMedScreen
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceActions
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceRows
import app.mauri.sukrara.integrations.minimed.MiniMedSourceActions
import app.mauri.sukrara.integrations.minimed.MiniMedSourceRows
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSourceActions
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSourceRows
import app.mauri.sukrara.sensor.juggluco.JugglucoHistoryView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.mauri.sukrara.feature.settings.R as SettingsR

/**
 * Settings › Source (docs/44 "Settings"), joined here because its rows come from three features: the settings page
 * itself, the sensor's (Juggluco's API secret, its state) and sharing's (another Sukrara's follow). *Whose glucose* and
 * *Where it comes from* open setup's steps on their own ([openStep]); the stream's *Stop following* leaves for setup,
 * as it always did.
 */
@Composable
internal fun SourceScreen(
    graph: AppGraph,
    openStep: (app.mauri.sukrara.feature.sharing.setup.SetupStep) -> Unit,
    openSensor: () -> Unit,
    /** The new-sensor flow (LibreLinkUp's *Read the sensor in Sukrara*: the takeover). */
    openNewSensor: () -> Unit,
    openImport: () -> Unit,
    openSettingsFrom: () -> Unit,
    onLeftStream: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val loaded by graph.specLoaded.collectAsStateWithLifecycle(null)
    val stored by remember(graph) { graph.source.data.map { it.spec } }.collectAsStateWithLifecycle(null)
    // your MiniMed picked as *MiniMed CareLink*: CareLink alone
    val careLinkOnly by remember(graph) { graph.source.data.map { it.careLinkOnly } }.collectAsStateWithLifecycle(false)
    val glucose by graph.monitor.hub.state
        .collectAsStateWithLifecycle()
    val sensorVm: SensorSettingsViewModel = viewModel(factory = SensorSettingsViewModel.factory(graph.sensorSettings))
    val sensor by sensorVm.state.collectAsStateWithLifecycle()
    val from by graph.followerSettings.state.collectAsStateWithLifecycle(null)
    val now by produceState(graph.clock.now()) {
        while (true) {
            delay(NOW_MS)
            value = graph.clock.now()
        }
    }
    // what this phone keeps for a source not in use (Appendix G finding 12): only what the rows say, so the views'
    // tickers never redraw the page
    val savedLlu by remember(graph) {
        graph.integrations.libreLinkUpSource.view
            .map { v -> v.email.takeIf { v.signedIn || v.email.isNotEmpty() } }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    val savedSite by remember(graph) {
        graph.integrations.nightscoutSource.view
            .map { v -> v.host.takeIf { v.configured || v.host.isNotEmpty() } }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    // CareLink's sign-in, kept while another source is in use (Also saved: *Sign out of CareLink*)
    val careLink by graph.integrations.careLinkChannel.view
        .collectAsStateWithLifecycle(null)
    // MiniMed's notification access, on while another source is in use (Also saved: *Turn off*)
    val miniMedPage by graph.integrations.miniMedSource.page
        .collectAsStateWithLifecycle()
    val pageScope = rememberCoroutineScope()
    val untold by graph.untoldLeave.collectAsStateWithLifecycle(null)
    // a live follow found behind the source in use at start: asked here, never left unasked (link.json `behind`)
    val behind by graph.followBehind.collectAsStateWithLifecycle()
    behind?.let { inUse ->
        val facts by produceState<LeaveFacts?>(null, inUse) { value = graph.link.behindFacts(inUse) }
        facts?.let { f ->
            FollowBehindDialogs(
                f,
                inUse.kind,
                onKeep = { pageScope.launch { graph.keepFollowingBehind() } },
                onLeave = { pageScope.launch { graph.stopFollowingBehind() } },
            )
        }
    }
    SettingsPage(stringResource(SettingsR.string.st_source_title), onBack) {
        val spec = loaded?.spec
        // what this phone keeps for a source it doesn't read now (Appendix G finding 12)
        val saved =
            AlsoSaved(
                libreLinkUp =
                    savedLlu
                        ?.takeIf { spec?.kind != SourceKind.LibreLinkUp }
                        ?.ifEmpty { stringResource(SettingsR.string.st_source_saved_llu) },
                nightscout =
                    savedSite
                        ?.takeIf { spec?.kind != SourceKind.Nightscout }
                        ?.ifEmpty { stringResource(SettingsR.string.st_source_saved_ns) },
                // on while nothing reads MiniMed Mobile's notification (another source, or CareLink alone)
                notificationAccess =
                    miniMedPage.access && (spec?.kind != SourceKind.MiniMed || spec.person == Person.Theirs || careLinkOnly),
                careLink = careLink?.username?.takeIf { it.isNotEmpty() && spec?.kind != SourceKind.MiniMed },
            )
        SourcePageContent(
            SourcePageState(
                spec,
                answered = stored != null,
                name = glucose.name,
                latest = glucose.latest?.t,
                saved = saved,
                untold = untold,
                careLinkOnly = spec?.kind == SourceKind.MiniMed && spec.person == Person.Yours && careLinkOnly,
            ),
            sensor,
            now,
            SourceActions(
                changePerson = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Person) },
                changeSource = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Source) },
                openSensor = openSensor,
                openImport = openImport,
                signOutLibreLinkUp = { pageScope.launch { graph.integrations.libreLinkUpSource.signOut() } },
                signOutCareLink = { pageScope.launch { graph.integrations.careLinkChannel.signOut() } },
                openNotificationAccess = {
                    MiniMedScreens.open(
                        context,
                        graph.integrations.miniMedPhone.access
                            .page(),
                    )
                },
                forgetNightscout = {
                    pageScope.launch {
                        graph.integrations.nightscoutAccount.forget()
                        graph.nightscoutSourceConfig.set(
                            graph.nightscoutSourceConfig.data
                                .first()
                                .copy(url = ""),
                        )
                    }
                },
            ),
            SensorSettingsActions(setJugglucoSecret = sensorVm::setJugglucoSecret),
            siteRows = {
                val scope = rememberCoroutineScope()
                // someone else's MiniMed: CareLink is the source's only channel, its rows here
                if (spec?.kind == SourceKind.MiniMed && spec.person == Person.Theirs) {
                    CareLinkRows(graph, openSensor)
                    return@SourcePageContent
                }
                // your MiniMed: one page whichever picker row was picked: MiniMed Mobile's section (its notification
                // read or not: THE setting the two rows show), then CareLink's
                if (spec?.kind == SourceKind.MiniMed) {
                    // the page reads the channel while it's open (the listener stays bound, access re-read on resume)
                    DisposableEffect(Unit) {
                        val hold = graph.integrations.miniMedSource.hold()
                        onDispose { hold.close() }
                    }
                    LifecycleResumeEffect(Unit) {
                        graph.integrations.miniMedSource.refresh()
                        onPauseOrDispose { }
                    }
                    val phone = graph.integrations.miniMedPhone
                    val setup = graph.setup.miniMed

                    fun open(screen: MiniMedScreen) = setup.open(screen)
                    MiniMedSourceRows(
                        miniMedPage,
                        now,
                        actions =
                            MiniMedSourceActions(
                                openChecklist = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Sensor) },
                                openAccess = { open(MiniMedScreen.Access) },
                                checkAgain = graph.integrations.miniMedSource::checkAgain,
                                sendReport = { open(MiniMedScreen.Report) },
                                checkUpdates = { open(MiniMedScreen.Update) },
                                openMiniMed = { open(MiniMedScreen.MiniMed) },
                                openNotifications = { open(MiniMedScreen.Notifications) },
                                openDevOptions = { MiniMedScreens.open(context, phone.devWatch.page()) },
                                openSensor = openSensor,
                                // on: its step next when the access or the check is still to do; off: CareLink alone
                                readNotification = { on ->
                                    scope.launch { graph.readMiniMedNotification(on) }
                                    val ready =
                                        miniMedPage.access &&
                                            (miniMedPage.check == MiniMedCheck.Passed || miniMedPage.check == MiniMedCheck.Reduced)
                                    if (on && !ready) openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Sensor)
                                },
                            ),
                        reading = !careLinkOnly,
                    )
                    // your own account brings back 90 days
                    CareLinkRows(graph, openSensor, openImport = openImport)
                    return@SourcePageContent
                }
                if (spec?.kind == SourceKind.LibreLinkUp) {
                    val llu by graph.integrations.libreLinkUpSource.view
                        .collectAsStateWithLifecycle(null)
                    llu?.let { v ->
                        LibreLinkUpSourceRows(
                            v,
                            spec.person,
                            now,
                            LibreLinkUpSourceActions(
                                editAccount = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Sensor) },
                                retry = {
                                    scope.launch {
                                        // the person accepted the terms or invited the account: whom it follows, read again
                                        // (an answer asks for the graph at once; a refusal isn't followed by more calls)
                                        graph.integrations.libreLinkUpSource.recheck()
                                    }
                                },
                                choose = { id -> scope.launch { graph.integrations.libreLinkUpSource.choose(id) } },
                                keepPerson = graph.integrations.libreLinkUpSource::keepPerson,
                                takeOver = openNewSensor,
                                signOut = { scope.launch { graph.integrations.libreLinkUpSource.signOut() } },
                                openSensor = openSensor,
                            ),
                        )
                    }
                    return@SourcePageContent
                }
                val site by graph.integrations.nightscoutSource.view
                    .collectAsStateWithLifecycle(null)
                site?.let { v ->
                    NightscoutSourceRows(
                        v,
                        spec?.person ?: Person.Yours,
                        now,
                        NightscoutSourceActions(
                            editSite = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Sensor) },
                            retry = graph.integrations.nightscoutSource::kick,
                            setTreatments = { on ->
                                scope.launch {
                                    graph.nightscoutSourceConfig.set(
                                        graph.nightscoutSourceConfig.data
                                            .first()
                                            .copy(treatments = on),
                                    )
                                    if (on) graph.integrations.nightscoutSource.retryWrites()
                                }
                            },
                            pullHistory = {
                                scope.launch {
                                    graph.integrations.nightscoutSource.pullHistory()
                                }
                            },
                            stopPull = graph.integrations.nightscoutSource::stopPull,
                        ),
                    )
                }
            },
            jugglucoHistory = {
                graph.sensor.source.jugglucoHistory?.let { h ->
                    val v by h.view.collectAsStateWithLifecycle(JugglucoHistoryView())
                    JugglucoHistoryRow(v.pulling, v.fill, pull = { pageScope.launch { h.pull() } }, stop = h::stop)
                }
            },
            streamRows = {
                FollowingPage(
                    viewModel = viewModel(factory = FollowingViewModel.factory(graph.setup.follower, graph.link)),
                    onJoinAgain = { openStep(app.mauri.sukrara.feature.sharing.setup.SetupStep.Join) },
                    onLeft = onLeftStream,
                    embedded = true,
                )
                // which settings and alerts apply: the stream's own row (the overview has it too)
                from?.let { f ->
                    SettingsGroup {
                        NavigationRow(
                            stringResource(SettingsR.string.st_from_title),
                            openSettingsFrom,
                            summary = settingsFromLabel(f),
                            leading = { SectionIcon(Section.SettingsFrom) },
                        )
                    }
                }
            },
        )
    }
}

/** How often the page's "last reading 2 minutes ago" is written again. */
private const val NOW_MS = 30_000L
