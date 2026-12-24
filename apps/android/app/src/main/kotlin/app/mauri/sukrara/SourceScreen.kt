// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.source.flow.FlowClinicActions
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.follower.settingsFromLabel
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsActions
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsViewModel
import app.mauri.sukrara.feature.settings.source.AlsoSaved
import app.mauri.sukrara.feature.settings.source.ConnectPumpActions
import app.mauri.sukrara.feature.settings.source.ConnectPumpContent
import app.mauri.sukrara.feature.settings.source.ConnectPumpState
import app.mauri.sukrara.feature.settings.source.GlucoseWith
import app.mauri.sukrara.feature.settings.source.JugglucoHistoryRow
import app.mauri.sukrara.feature.settings.source.JugglucoRows
import app.mauri.sukrara.feature.settings.source.SourceActions
import app.mauri.sukrara.feature.settings.source.SourcePageContent
import app.mauri.sukrara.feature.settings.source.SourcePageState
import app.mauri.sukrara.feature.sharing.FollowBehindDialogs
import app.mauri.sukrara.feature.sharing.LeaveFacts
import app.mauri.sukrara.feature.sharing.follower.FollowingPage
import app.mauri.sukrara.feature.sharing.follower.FollowingViewModel
import app.mauri.sukrara.feature.sharing.setup.DexcomAppScreen
import app.mauri.sukrara.feature.sharing.setup.MiniMedScreen
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.integrations.dexcomapp.DexcomAppSourceActions
import app.mauri.sukrara.integrations.dexcomapp.DexcomAppSourceRows
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSourceActions
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSourceRows
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceActions
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceRows
import app.mauri.sukrara.integrations.minimed.MiniMedSourceActions
import app.mauri.sukrara.integrations.minimed.MiniMedSourceRows
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSourceActions
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSourceRows
import app.mauri.sukrara.monitor.service.StartReason
import app.mauri.sukrara.sensor.juggluco.JugglucoHistoryView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.feature.settings.R as SettingsR

/**
 * Settings › Source (docs/44 "The model"), joined here because it speaks of several features: the settings page itself, the
 * sensor's, the accounts' and sharing's. *Whose glucose*, *Choose pump* and *Choose source* open setup's steps on their own
 * ([openStep]); a service's row opens its own page ([SourceServiceScreen], the sensor's, a pump's).
 */
@Composable
internal fun SourceScreen(
    graph: AppGraph,
    openStep: (SetupStep) -> Unit,
    openSensor: () -> Unit,
    /** The service that brings the glucose, on its own page. */
    openService: () -> Unit,
    openPump: (PumpSystem) -> Unit,
    openInsulinPump: () -> Unit,
    openImport: () -> Unit,
    /** The map's *Set up LibreView* / *Tidepool*. */
    openClinic: (FlowPlace) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val stored by remember(graph) { graph.source.data.map { it.spec } }.collectAsStateWithLifecycle(null)
    val answered by remember(graph) { graph.source.data.map { it.spec != null } }.collectAsStateWithLifecycle(true)
    // your MiniMed read from CareLink alone
    val careLinkOnly by remember(graph) { graph.source.data.map { it.careLinkOnly } }.collectAsStateWithLifecycle(false)
    val source by graph.pump.now.collectAsStateWithLifecycle(null)
    val removed by graph.pump.removed.collectAsStateWithLifecycle()
    val now = rememberSourceNow(graph)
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
    val savedDexcom by remember(graph) {
        graph.integrations.dexcomShareSource.view
            .map { v -> v.name.takeIf { it.isNotEmpty() } }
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
    // *No pump* happened on its list: said here with its way back
    val snackbar = remember { SnackbarHostState() }
    val gone = removed?.let { stringResource(SettingsR.string.st_source_removed, stringResource(it.nameRes)) }
    val undo = stringResource(DsR.string.ds_undo)
    LaunchedEffect(gone) {
        if (gone == null) return@LaunchedEffect
        when (snackbar.showSnackbar(gone, undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> graph.pump.undo()
            SnackbarResult.Dismissed -> graph.pump.removed.value = null
        }
    }
    SettingsPage(stringResource(SettingsR.string.st_source_title), onBack, snackbar = snackbar) {
        val n = source ?: return@SettingsPage
        val spec = n.spec
        val saved =
            AlsoSaved(
                libreLinkUp =
                    savedLlu
                        ?.takeIf { spec?.kind != SourceKind.LibreLinkUp }
                        ?.ifEmpty { stringResource(SettingsR.string.st_source_saved_llu) },
                dexcomShare = savedDexcom?.takeIf { spec?.kind != SourceKind.DexcomShare },
                nightscout =
                    savedSite
                        ?.takeIf { spec?.kind != SourceKind.Nightscout }
                        ?.ifEmpty { stringResource(SettingsR.string.st_source_saved_ns) },
                // on while nothing reads an app's notification (another source, CareLink alone, another pump than Omnipod 5)
                notificationAccess =
                    miniMedPage.access && n.pump != PumpSystem.Omnipod5 && spec?.kind != SourceKind.DexcomApp &&
                        (spec?.kind != SourceKind.MiniMed || spec.person == Person.Theirs || careLinkOnly),
                careLink = careLink?.username?.takeIf { it.isNotEmpty() && spec?.kind != SourceKind.MiniMed },
            )
        SourcePageContent(
            SourcePageState(
                n,
                answered = answered || stored != null,
                saved = saved,
                untold = untold,
                careLinkOnly = spec?.kind == SourceKind.MiniMed && spec.person == Person.Yours && careLinkOnly,
            ),
            now,
            SourceActions(
                changePerson = { openStep(SetupStep.Person) },
                changeSource = { openStep(SetupStep.Source) },
                changePump = { openStep(SetupStep.Pump) },
                openSource = { if (spec?.kind == SourceKind.Sensor) openSensor() else openService() },
                openPump = openPump,
                openInsulinPump = openInsulinPump,
                answerPump = { id, same -> pageScope.launch { graph.answerPump(id, same) } },
                clinic =
                    FlowClinicActions(
                        setUp = openClinic,
                        // the same no as closing home's *Share your data with your clinic* tip
                        decline = graph.settingsUi.deps::dismissClinicBanner,
                    ),
                openSensor = openSensor,
                openImport = openImport,
                signOutLibreLinkUp = { pageScope.launch { graph.signOut(graph.integrations.libreLinkUpSource::signOut) } },
                signOutDexcomShare = { pageScope.launch { graph.signOut(graph.integrations.dexcomShareSource::signOut) } },
                signOutCareLink = { pageScope.launch { graph.signOut(graph.integrations.careLinkChannel::signOut) } },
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
        )
    }
}

@Composable
private fun rememberSourceNow(graph: AppGraph): Instant {
    val now by produceState(graph.clock.now()) {
        while (true) {
            delay(NOW_MS)
            value = graph.clock.now()
        }
    }
    return now
}

/** [forget]s a sign-in; when it was the one in use, monitoring sees at once that nothing is left to read (home says so). */
private suspend fun AppGraph.signOut(forget: suspend () -> Unit) {
    forget()
    startMonitoring(StartReason.App)
}

/**
 * Settings › Source › the service that brings the glucose: Juggluco, a Nightscout site, LibreLinkUp, the Dexcom app, Dexcom
 * Share, MiniMed (MiniMed Mobile's section, then CareLink's) or another Sukrara's follow: its access, its account, *Sign
 * out*. The sensor Sukrara reads itself has Settings › Sensor.
 */
@Composable
internal fun SourceServiceScreen(
    graph: AppGraph,
    openStep: (SetupStep) -> Unit,
    openSensor: () -> Unit,
    /** The new-sensor flow (LibreLinkUp's *Read the sensor in Sukrara*: the takeover). */
    openNewSensor: () -> Unit,
    /** Dexcom Share instead of the Dexcom app's notification: what changes, then its sign-in. */
    openDexcomShare: () -> Unit,
    openImport: () -> Unit,
    openSettingsFrom: () -> Unit,
    onLeftStream: () -> Unit,
    onBack: () -> Unit,
) {
    val loaded by graph.specLoaded.collectAsStateWithLifecycle(null)
    val careLinkOnly by remember(graph) { graph.source.data.map { it.careLinkOnly } }.collectAsStateWithLifecycle(false)
    val glucose by graph.monitor.hub.state
        .collectAsStateWithLifecycle()
    val spec = loaded?.spec
    val title =
        when {
            spec == null -> {
                stringResource(SettingsR.string.st_source_title)
            }

            spec.kind == SourceKind.MiniMed && spec.person == Person.Yours -> {
                stringResource(DsR.string.ds_pump_minimed)
            }

            spec.kind == SourceKind.PhoneApp -> {
                Service.Juggluco.name
            }

            spec.kind == SourceKind.Sukrara -> {
                glucose.name?.let { stringResource(DsR.string.ds_flow_named_sukrara, it) }
                    ?: stringResource(spec.titleRes())
            }

            else -> {
                stringResource(spec.titleRes())
            }
        }
    val now = rememberSourceNow(graph)
    SettingsPage(title, onBack) {
        when (spec?.kind) {
            SourceKind.PhoneApp -> {
                JugglucoService(graph)
            }

            SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.DexcomShare, SourceKind.MiniMed -> {
                AccountService(graph, spec, now, careLinkOnly, openStep, openSensor, openNewSensor, openImport)
            }

            SourceKind.Sukrara -> {
                FollowService(graph, openStep, openSettingsFrom, onLeftStream)
            }

            SourceKind.DexcomApp -> {
                DexcomAppService(graph, now, openStep, openSensor, openNewSensor, openDexcomShare)
            }

            SourceKind.Sensor, null -> {
                Unit
            }
        }
    }
}

@Composable
private fun JugglucoService(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val vm: SensorSettingsViewModel = viewModel(factory = SensorSettingsViewModel.factory(graph.sensorSettings))
    val sensor by vm.state.collectAsStateWithLifecycle()
    JugglucoRows(sensor, SensorSettingsActions(setJugglucoSecret = vm::setJugglucoSecret)) {
        graph.sensor.source.jugglucoHistory?.let { h ->
            val v by h.view.collectAsStateWithLifecycle(JugglucoHistoryView())
            JugglucoHistoryRow(v.pulling, v.fill, pull = { scope.launch { h.pull() } }, stop = h::stop)
        }
    }
}

/** The Dexcom app's notification: its page reads it while it's open (the listener stays bound, the access re-read on resume). */
@Composable
private fun DexcomAppService(
    graph: AppGraph,
    now: Instant,
    openStep: (SetupStep) -> Unit,
    openSensor: () -> Unit,
    openNewSensor: () -> Unit,
    openDexcomShare: () -> Unit,
) {
    val source = graph.integrations.dexcomAppSource
    val setup = graph.setup.dexcomApp
    DisposableEffect(Unit) {
        val hold = source.hold()
        onDispose { hold.close() }
    }
    LifecycleResumeEffect(Unit) {
        setup.refresh()
        onPauseOrDispose { }
    }
    val page by source.page.collectAsStateWithLifecycle()
    val sensor by source.sensorLife.collectAsStateWithLifecycle(null)
    DexcomAppSourceRows(
        page,
        sensor,
        now,
        DexcomAppSourceActions(
            openChecklist = { openStep(SetupStep.Sensor) },
            openAccess = { setup.open(DexcomAppScreen.Access) },
            openDexcom = { setup.open(DexcomAppScreen.Dexcom) },
            openNotifications = { setup.open(DexcomAppScreen.Notifications) },
            choose = setup::choose,
            checkAgain = setup::checkAgain,
            sendReport = { setup.open(DexcomAppScreen.Report) },
            checkUpdates = { setup.open(DexcomAppScreen.Update) },
            openSensor = openSensor,
            readSensor = openNewSensor,
            useShare = openDexcomShare,
        ),
    )
}

@Composable
private fun FollowService(
    graph: AppGraph,
    openStep: (SetupStep) -> Unit,
    openSettingsFrom: () -> Unit,
    onLeftStream: () -> Unit,
) {
    val from by graph.followerSettings.state.collectAsStateWithLifecycle(null)
    FollowingPage(
        viewModel = viewModel(factory = FollowingViewModel.factory(graph.setup.follower, graph.link)),
        onJoinAgain = { openStep(SetupStep.Join) },
        onLeft = onLeftStream,
        embedded = true,
    )
    // which settings and alerts apply: the stream's own row (the start page has it too)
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
}

@Composable
private fun AccountService(
    graph: AppGraph,
    spec: SourceSpec,
    now: Instant,
    careLinkOnly: Boolean,
    openStep: (SetupStep) -> Unit,
    openSensor: () -> Unit,
    openNewSensor: () -> Unit,
    openImport: () -> Unit,
) {
    val context = LocalContext.current
    val miniMedPage by graph.integrations.miniMedSource.page
        .collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // someone else's MiniMed: CareLink is the source's only channel, its rows here
    if (spec?.kind == SourceKind.MiniMed && spec.person == Person.Theirs) {
        CareLinkRows(graph, openSensor)
        return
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
                    openChecklist = { openStep(SetupStep.Sensor) },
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
                                (miniMedPage.check == AppCheck.Passed || miniMedPage.check == AppCheck.Reduced)
                        if (on && !ready) openStep(SetupStep.Sensor)
                    },
                ),
            reading = !careLinkOnly,
        )
        // your own account brings back 90 days
        CareLinkRows(graph, openSensor, openImport = openImport)
        return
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
                    editAccount = { openStep(SetupStep.Sensor) },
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
                    signOut = { scope.launch { graph.signOut(graph.integrations.libreLinkUpSource::signOut) } },
                    openSensor = openSensor,
                ),
            )
        }
        return
    }
    if (spec?.kind == SourceKind.DexcomShare) {
        val dexcom by graph.integrations.dexcomShareSource.view
            .collectAsStateWithLifecycle(null)
        dexcom?.let { v ->
            DexcomShareSourceRows(
                v,
                spec.person,
                now,
                DexcomShareSourceActions(
                    editAccount = { openStep(SetupStep.Sensor) },
                    retry = graph.integrations.dexcomShareSource::kick,
                    signOut = { scope.launch { graph.signOut(graph.integrations.dexcomShareSource::signOut) } },
                    openSensor = openSensor,
                ),
            )
        }
        return
    }
    val site by graph.integrations.nightscoutSource.view
        .collectAsStateWithLifecycle(null)
    site?.let { v ->
        NightscoutSourceRows(
            v,
            spec?.person ?: Person.Yours,
            now,
            NightscoutSourceActions(
                editSite = { openStep(SetupStep.Sensor) },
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
}

/** Settings › Source › *Choose pump* › a pump: what it needs, before and while it is the one in use. */
@Composable
internal fun ConnectPumpScreen(
    graph: AppGraph,
    system: PumpSystem,
    /** The pump goes on to a glucose source: that step, which stores both once it is there. */
    openSource: (review: SourceSpec?, pump: PumpSystem?) -> Unit,
    openImport: () -> Unit,
    /** Omnipod 5's page, over what follows: the steps past Android's restricted settings are there. */
    openOmnipod: () -> Unit,
    /** The pump is the one in use now. */
    onConnect: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val source by graph.pump.now.collectAsStateWithLifecycle(null)
    val omnipod by graph.integrations.omnipod5.view
        .collectAsStateWithLifecycle()
    val now = rememberSourceNow(graph)
    LifecycleResumeEffect(Unit) {
        graph.integrations.omnipod5.refresh()
        onPauseOrDispose { }
    }
    SettingsPage(stringResource(system.nameRes), onBack) {
        val n = source ?: return@SettingsPage
        ConnectPumpContent(
            ConnectPumpState(system, n, used = n.pump == system, access = omnipod.access),
            now,
            ConnectPumpActions(
                connect = { from ->
                    val needsAccess = system == PumpSystem.Omnipod5 && !omnipod.access
                    // Android may block it as a restricted setting: steps to walk then, not one page to open
                    val steps = needsAccess && omnipod.restriction != AccessRestriction.None
                    if (needsAccess && !steps) {
                        val access = graph.integrations.miniMedPhone.access
                        context.openPage(access.page(), access.list())
                    }
                    when (from) {
                        GlucoseWith.Now -> {
                            scope.launch { graph.pump.choose(system) }
                            onConnect()
                        }

                        GlucoseWith.Dexcom -> {
                            openSource(SourceSpec.YourSensor, system)
                        }

                        GlucoseWith.LibrePlus -> {
                            openSource(SourceSpec(Person.Yours, SourceKind.LibreLinkUp), system)
                        }

                        GlucoseWith.DexcomApp -> {
                            openSource(SourceSpec(Person.Yours, SourceKind.DexcomApp), system)
                        }

                        GlucoseWith.DexcomShare -> {
                            openSource(SourceSpec(Person.Yours, SourceKind.DexcomShare), system)
                        }

                        GlucoseWith.PumpSensor -> {
                            openSource(SourceSpec(Person.Yours, SourceKind.MiniMed), system)
                        }
                    }
                    if (steps) openOmnipod()
                },
                // the pump in use brings the glucose: another source first, and both change together
                openSource = { openSource(null, system.takeIf { n.together && n.pump != system }) },
                openApp = {
                    AapsSystem.PACKAGES
                        .firstNotNullOfOrNull(context.packageManager::getLaunchIntentForPackage)
                        ?.let { context.openPage(it) }
                        ?: Toast.makeText(context, SettingsR.string.st_connect_aaps_missing, Toast.LENGTH_SHORT).show()
                },
                openImport = openImport,
                answerPump = { id, same -> scope.launch { graph.answerPump(id, same) } },
            ),
        )
    }
}

/**
 * On EasyView's page while it isn't the pump in use: the sign-in made here chooses it; an account signed in before has the
 * button of every other pump. While the pump in use brings the glucose, another source is asked first ([openSource]).
 */
@Composable
internal fun UseMedtrum(
    graph: AppGraph,
    fromList: Boolean,
    openSource: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val source by graph.pump.now.collectAsStateWithLifecycle(null)
    val view by graph.integrations.medtrumPump.view
        .collectAsStateWithLifecycle()
    val n = source ?: return
    if (n.pump == PumpSystem.Medtrum) return
    val use = {
        if (n.together && n.spec?.person == Person.Yours) openSource() else scope.launch { graph.pump.choose(PumpSystem.Medtrum) }
        Unit
    }
    val before = rememberSaveable { view.signedIn }
    LaunchedEffect(view.signedIn) { if (fromList && view.signedIn && !before) use() }
    if (view.signedIn) {
        Button(use, Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp)) {
            Text(stringResource(SettingsR.string.st_connect_use, stringResource(PumpSystem.Medtrum.nameRes)))
        }
    }
}

/** How often the page's "last reading 2 minutes ago" is written again. */
private const val NOW_MS = 30_000L
