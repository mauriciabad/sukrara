// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraVoice
import SwiftUI

/// Connects the windows (setup, settings, treatments) to the running app: one model per window kind over the one
/// settings store, fed by the follower runtime's snapshots, acting through the `FollowerAdapter` and the app's
/// services (notification permission, login item, updater). Owned by `AppDelegate`.
final class WindowCoordinator {
    let windows = AppWindows()
    let follow: FollowModel
    let setup: SetupModel
    let settings: SettingsModel
    let treatments: TreatmentsModel
    let report: ReportModel
    /// The Pump page's state (the set change it just logged, with Undo and Change).
    let pumpPage: PumpPageModel
    private let store: any SettingsStoring
    private let model: AppModel
    private let adapter: FollowerAdapter?
    /// The treatment windows' actions while Nightscout is the source: this Mac's own log.
    private let nightscoutActions: NightscoutTreatmentActions
    /// The same with LibreLinkUp as the source.
    private let libreLinkUpActions: LibreLinkUpTreatmentActions
    /// The same with Dexcom Share as the source.
    private let dexcomShareActions: DexcomShareTreatmentActions
    /// The same with MiniMed (CareLink) as the source: this Mac's own entries; the pump's stay read-only.
    private let careLinkActions: CareLinkTreatmentActions
    /// The same with Juggluco on the network as the source.
    private let jugglucoActions: JugglucoTreatmentActions

    init(model: AppModel, store: any SettingsStoring, requestNotifications: @escaping () async -> Bool) {
        self.model = model
        let adapter = model.follower.map(FollowerAdapter.init(follower:))
        self.adapter = adapter
        nightscoutActions = NightscoutTreatmentActions(model: model)
        libreLinkUpActions = LibreLinkUpTreatmentActions(model: model)
        dexcomShareActions = DexcomShareTreatmentActions(model: model)
        careLinkActions = CareLinkTreatmentActions(model: model)
        jugglucoActions = JugglucoTreatmentActions(model: model)
        follow = FollowModel(status: .notFollowing, actions: adapter)
        settings = SettingsModel(
            store: store, follow: follow, version: Self.version, distribution: model.plan.distribution,
            appBuild: .current)
        settings.newestReading = { [weak model] in model?.newestReading }
        settings.cardData = { [weak model] in model?.cardData }
        settings.alerts.pumpNow = { [weak model] in
            guard let model, !model.followsSomeoneElse else { return "" }
            return PumpSystem.inUse(
                chosen: store.value(MacSettings.sourcePump), glucose: model.sourceKind, read: model.pump.source?.id)?
                .rawValue ?? ""
        }
        settings.onRingsForgotten = { [weak model] in model?.ringsTipClosed = false }
        settings.pumpState = { [weak model] in model?.pump ?? .none }
        settings.sourceNow = { [weak model] in model?.sourceNow ?? SourceNow() }
        settings.answerPump = { [weak model] asked, same in model?.answerPump(asked, same: same) }
        settings.followsSomeoneElse = { [weak model] in model?.followsSomeoneElse ?? false }
        settings.pumpParams = { [weak model] in model?.pumpParams ?? PumpParams() }
        settings.pumpArrows = { [weak model] in model?.pumpArrows ?? false }
        settings.arrowArrives = { [weak model] in
            let now = Date()
            return TrendRate.arrives(
                model?.readings(since: now.addingTimeInterval(-TrendRate.arrivesWithin)) ?? [], now: now)
        }
        settings.source.following = { [weak model] in model?.link.isFollowing ?? false }
        setup = SetupModel(settings: settings)
        treatments = TreatmentsModel(rows: [], canWrite: false, actions: adapter)
        // the rows' glucose then: the readings the card shows (each with its own trend) and the card's unit
        treatments.readings = { [weak model] in
            // its 31 calendar days (32 × 24 h hold them), never the whole 90 days
            model?.readings(since: Date().addingTimeInterval(-Double(TreatmentsModel.shownDays + 1) * 86_400)) ?? []
        }
        treatments.unit = { [weak model] in model?.unit ?? .mgdl }
        treatments.arrows = { [weak model] in model?.graph.drawnArrows ?? .turning }
        treatments.pump = { [weak model] in model?.pump ?? .none }
        report = ReportModel(store: store, app: model)
        self.store = store
        pumpPage = PumpPageModel(treatments: treatments, app: model)
        treatments.setChoice = { [weak model] in model?.setChoice ?? SetChoice() }
        settings.sets = InfusionSetModel(app: model, treatments: treatments, store: store)
        setup.requestNotifications = requestNotifications
        setup.loginItem = model.loginItem
        follow.searchNearby = { [weak adapter] on in adapter?.searchNearby(on) }
        settings.sets?.logChange = { [weak self] in self?.openSetChange() }
        settings.sets?.editChange = { [weak self] in self?.openSetChange($0) }
        // one person, one link: the leave questions over the app model, leaving through its one function
        let leave = settings.leave
        leave.linkState = { [weak model] in model?.linkState ?? .none }
        leave.history = { [weak model] in model?.linkHistory ?? (false, nil) }
        leave.name = { [weak model] in model?.linkName }
        leave.leave = { [weak model] keep in await model?.leaveLink(keepHistory: keep) }
        leave.left = { [weak setup] picked, origin in if origin == .setup { setup?.leftLink(picked) } }
        adapter?.leave = { [weak model] keep in await model?.leaveLink(keepHistory: keep) }
        connectSources()
        adapter?.willJoin = { [weak settings] in
            guard let settings, settings.source.running?.kind != .sukrara else { return }
            settings.source.choose(.sukrara)
        }
    }

    /// What each source says reaches the windows, and the pump chosen or answered for reaches the model at once.
    private func connectSources() {
        model.onNightscout = { [weak self] in self?.apply(nightscout: $0) }
        model.onLibreLinkUp = { [weak self] in self?.apply(libreLinkUp: $0) }
        model.onDexcomShare = { [weak self] in self?.apply(dexcomShare: $0) }
        model.onCareLink = { [weak self] in self?.apply(careLink: $0) }
        model.onLan = { [weak self] in self?.apply(lan: $0) }
        model.onEasyView = { [weak self] in self?.apply(easyView: $0) }
        let easyView = settings.easyView
        easyView.available = { [weak model] in model?.easyView != nil }
        easyView.snapshot = { [weak model] in model?.easyViewSnapshot ?? .off }
        easyView.signIn = { [weak model] email, password, server in
            await model?.connectEasyView(email: email, password: password, server: server)
        }
        easyView.pickSource = { [weak model] uid in model?.pickEasyView(uid) }
        easyView.retry = { [weak model] in model?.retryEasyView() }
        easyView.signOutSource = { [weak model] in model?.signOutEasyView() }
        settings.pumpChanged = { [weak model, store] in model?.takePump(from: store) }
        model.takePump(from: store)
    }

    static var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "dev"
    }

    static var build: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "" }

    // MARK: runtime → windows

    /// A follower snapshot: the link, the nearby offer, the wearer's mirrored settings and the treatments.
    func apply(_ snapshot: FollowerSnapshot) {
        adapter?.update(snapshot)
        follow.status = FollowerAdapter.status(snapshot)
        follow.matchCode = FollowerAdapter.matchCode(snapshot)
        follow.source = FollowerAdapter.source(snapshot)
        follow.problem = FollowerAdapter.problem(snapshot)
        follow.bluetoothBlocked = snapshot.link.isFollowing && snapshot.nearby == .unauthorized
        follow.untoldLeave = snapshot.untoldLeave
        follow.nearby = snapshot.nearbyOffer.map {
            NearbyPhone(wearer: $0.wearerName ?? L10n.t("A phone"), avatar: $0.wearerAvatar, update: $0.update)
        }
        follow.wearer = snapshot.wearer
        follow.wearerStatus = snapshot.link.isFollowing ? snapshot.wearerStatus : nil
        // the How You Appear row only while a follow exists (the runtime's own profile is just a default before)
        follow.me = snapshot.link == .notFollowing ? nil : snapshot.me
        // one person, one link: nothing of the link while another source is in use
        settings.wearer = model.followsSource ? Self.wearerSettings(snapshot) : nil
        settings.settleNight(snapshot.link, settings.wearer)
        // another source: the treatment windows show this Mac's own log (`apply(nightscout:)`, `apply(libreLinkUp:)`,
        // `apply(lan:)`)
        guard model.followsSource else { return }
        let canWrite = if case .following(_, true) = snapshot.link { true } else { false }
        treatments.actions = adapter
        treatments.pulled = []
        treatments.fromPump = []
        treatments.note = nil
        treatments.isFollowing = snapshot.link.isFollowing
        treatments.wearer = snapshot.link.isFollowing ? FollowerAdapter.wearerName(snapshot.link) : nil
        treatments.sync(
            snapshot.treatments, deliveries: snapshot.deliveries.compactMapValues(FollowerAdapter.delivery),
            canWrite: canWrite)
    }

    /// A Nightscout snapshot while it is the source: the treatment windows show this Mac's log, the site's entries
    /// read-only, and what a token that can only read means.
    func apply(nightscout snapshot: NightscoutSnapshot) {
        guard model.sourceKind == .nightscout else { return }
        usePumpOnFirstLink(snapshot.pump == nil ? nil : .nightscout)
        treatments.actions = nightscoutActions
        treatments.isFollowing = false
        treatments.wearer = nil
        treatments.pulled = snapshot.pulled
        treatments.fromPump = []
        treatments.note =
            snapshot.treatmentsOn && snapshot.readOnly
            ? L10n.t("This token can only read: your treatments stay on this Mac") : nil
        let own = snapshot.treatments.filter { !snapshot.pulled.contains($0.id) }
        treatments.sync(
            snapshot.treatments, deliveries: Dictionary(uniqueKeysWithValues: own.map { ($0.id, .sent) }),
            canWrite: model.nightscoutActive)
    }

    /// A LibreLinkUp snapshot while it is the source: the treatment windows show this Mac's own log (LibreLinkUp
    /// brings none, and nothing goes anywhere).
    func apply(libreLinkUp snapshot: LibreLinkUpSnapshot) {
        guard model.sourceKind == .libreLinkUp else { return }
        treatments.actions = libreLinkUpActions
        treatments.isFollowing = false
        treatments.wearer = nil
        treatments.pulled = []
        treatments.fromPump = []
        treatments.note = nil
        treatments.sync(snapshot.treatments, deliveries: [:], canWrite: model.libreLinkUpActive)
    }

    /// A Dexcom Share snapshot while it is the source: the treatment windows show this Mac's own log, as LibreLinkUp's.
    func apply(dexcomShare snapshot: DexcomShareSnapshot) {
        guard model.sourceKind == .dexcomShare else { return }
        treatments.actions = dexcomShareActions
        treatments.isFollowing = false
        treatments.wearer = nil
        treatments.pulled = []
        treatments.fromPump = []
        treatments.note = nil
        treatments.sync(snapshot.treatments, deliveries: [:], canWrite: model.dexcomShareActive)
    }

    /// A CareLink snapshot while MiniMed is the source: the treatment windows show the pump's manual boluses and meals
    /// read-only (*From your pump*) beside this Mac's own log.
    /// A pump source spoke (the MiniMed source's pump, docs/54 I2; a Nightscout site's, I1): a pump is linked, so while
    /// nobody has said which pump they use, Sukrara takes it as the answer once (the pump defaults: the treatments'
    /// mute lines off) and setup's question is done. *No pump* is an answer too, and so is *Another pump* (Android the same).
    private func usePumpOnFirstLink(_ spoke: PumpSystem?) {
        guard SettingsModel.pumpOffered, let spoke, settings.store.value(MacSettings.sourcePump).isEmpty else { return }
        settings.usePump(spoke)
        var flow = SetupFlow(store: settings.store)
        flow.complete(.pump)
        flow.save(to: settings.store)
    }

    /// An EasyView snapshot (the Medtrum pump, docs/54 I5): Settings › Source redraws. An account signed in answers which pump
    /// they use: its pump says nothing until somebody says whose it is, and that is asked of the pump in use alone.
    func apply(easyView snapshot: EasyViewSnapshot) {
        settings.easyView.revision += 1
        usePumpOnFirstLink(snapshot.signedIn ? .medtrum : nil)
    }

    func apply(careLink snapshot: CareLinkSnapshot) {
        guard model.sourceKind == .miniMed else { return }
        usePumpOnFirstLink(snapshot.pump?.status == nil ? nil : .miniMed)
        treatments.actions = careLinkActions
        treatments.isFollowing = false
        treatments.wearer = nil
        treatments.pulled = []
        treatments.fromPump = Set(snapshot.fromPump.map(\.id))
        treatments.note = nil
        let own = snapshot.treatments.filter { !$0.del }
        treatments.sync(
            own + snapshot.fromPump.map(\.treatment),
            deliveries: Dictionary(uniqueKeysWithValues: own.map { ($0.id, .sent) }),
            canWrite: model.careLinkActive)
    }

    /// A Juggluco snapshot while it is the source: the treatment windows show this Mac's own log (Juggluco's web
    /// server brings none; Appendix G finding 8: never the followed phone's).
    func apply(lan snapshot: LanSnapshot) {
        guard model.sourceKind == .lanJuggluco else { return }
        treatments.actions = jugglucoActions
        treatments.isFollowing = false
        treatments.wearer = nil
        treatments.pulled = []
        treatments.fromPump = []
        treatments.note = nil
        treatments.sync(snapshot.treatments, deliveries: [:], canWrite: model.lanActive)
    }

    /// The wearer's mirrored settings while following (nil otherwise: this Mac's own values apply).
    static func wearerSettings(_ snapshot: FollowerSnapshot) -> WearerSettings? {
        guard snapshot.link.isFollowing, let mirrored = snapshot.wearerSettings else { return nil }
        return WearerSettings(json: mirrored.json, wearer: FollowerAdapter.wearerName(snapshot.link))
    }

    // MARK: opening windows

    /// First launch (the walk never started): open the setup window.
    func showSetupIfFirstRun() {
        if setup.flow.isFirstRun { openSetup() }
    }

    /// "Finish setup" (nil = where the walk was left, else the first unfinished step) or one step (Follow… → `.follow`).
    func openSetup(at step: SetupFlow.Step? = nil) {
        if let step { setup.flow.open(step) } else { setup.flow.reopen() }
        windows.show(.setup, title: L10n.t("Set Up Sukrara")) {
            SetupView(model: setup) { [weak self] in self?.windows.close(.setup) }
        }
    }

    func openFollow() { openSetup(at: .follow) }

    /// Settings on its last pane, or on `pane` (a no-data reason's way out).
    func openSettings(pane: SettingsModel.Pane? = nil) {
        if let pane { settings.pane = pane }
        windows.show(
            .settings, title: settings.pane.title, sizedByWindow: true,
            configure: { [weak self] w in
                guard let self else { return }
                settingsChrome = SettingsWindowChrome(window: w, model: settings)
            }
        ) {
            SettingsWindowContent(
                model: settings, app: model, openFollow: { [weak self] in self?.openFollow() },
                answerSource: { [weak self] in self?.openSetup(at: .phone) },
                openAbout: { [weak self] in self?.openAbout() }, openGuide: { [weak self] in self?.openGuide() })
        }
    }

    /// The settings window's toolbar and size (kept while the window lives; a new window makes a new one).
    private var settingsChrome: SettingsWindowChrome?

    /// About Sukrara (app menu, right-click menu, Settings › General).
    func openAbout() {
        windows.show(.about, title: L10n.t("About Sukrara"), configure: AboutWindow.configure) {
            AboutView(
                version: Self.version, build: Self.build, distribution: model.plan.distribution, appBuild: .current)
        }
    }

    func openTreatments() {
        windows.show(.treatments, title: L10n.t("Treatments")) {
            TreatmentsView(model: treatments) { [weak self] in self?.openAddTreatment(atPointer: true) }
        }
    }

    /// The Pump page: the card's badge stack or shape, the panel's *Pump…*, the right-click menu.
    func openPump() {
        windows.show(.pump, title: L10n.t("Pump")) {
            PumpPageView(
                app: model, page: pumpPage,
                openSettings: { [weak self] in self?.openSettings(pane: $0) })
        }
    }

    /// *Log Set Change* (the panel, the right-click menu, the high-glucose checklist): logged at once, the last set and
    /// now; then the window opens on that change, to correct or delete it.
    func logSetChange() {
        guard treatments.canWrite else { return openPump() }
        let change = pumpPage.change(at: Int64(Date().timeIntervalSince1970))
        Task {
            if await treatments.log(change) {
                NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
                openAddTreatment(logged: change)
            } else {
                // not stored: the window says so, the same change ready to save again
                openAddTreatment(treatment: true)
                if !quick.touched { quick.start() }
                quick.side = .set
                quick.problem = .notSaved
            }
        }
    }

    /// The quick actions window's two sides, kept while it is open.
    private lazy var quick = QuickActions(
        now: { [weak self] in self?.setNow ?? SetNow(offer: SetChoice(), part: nil) },
        save: { [weak self] stored, entry in await self?.saveChange(stored, entry) ?? false },
        delete: { [weak self] stored in await self?.deleteChange(stored) ?? false },
        addSet: { [weak self] in
            self?.settings.sets?.sheet = .add
            self?.openSettings(pane: .infusionSet)
        })

    /// *Log Change…* (`logged` nil) and *Last Change*'s *Edit…* in Settings › Infusion Set: the same window, on its set side.
    private func openSetChange(_ logged: Treatment? = nil) {
        openAddTreatment(atPointer: true, logged: logged)
        quick.side = .set
    }

    private func saveChange(_ stored: Treatment?, _ entry: Treatment) async -> Bool {
        guard let stored else { return await treatments.log(entry) }
        guard let row = treatments.rows.first(where: { $0.treatment.id == stored.id }) else { return false }
        return await treatments.log(entry, correcting: row)
    }

    private func deleteChange(_ stored: Treatment) async -> Bool {
        guard let row = treatments.rows.first(where: { $0.treatment.id == stored.id }) else { return false }
        return await treatments.delete(row)
    }

    /// Her set now, as the card has it.
    private var setNow: SetNow {
        let params = model.pumpParams
        let nowS = Int64(model.now.timeIntervalSince1970)
        let look = PumpCard.site(model.pump, now: nowS, params: params, sites: model.siteEntries)?.look
        return SetNow(
            offer: model.setChoice,
            part: PumpCard.sitePart(model.pump, now: nowS, params: params, sites: model.siteEntries),
            word: PumpSets.word(model: model.pump.status?.model ?? model.pump.source?.model, look: look),
            dayStartMin: params.dayStartMin, zone: params.zone, adds: !model.followsSomeoneElse)
    }

    /// The new reservoir the window already opened on *Set* for: the phone asks the question and keeps the answer, so
    /// here it is offered once.
    private var refillShown: Int64?

    /// Starts the window's sides as it opens: the change logged under 6 h ago that this Mac wrote, else a new one (at a
    /// new reservoir's time), and the side (`PumpSets.opens`).
    private func startQuick(_ facts: KindFacts, logged: Treatment?, treatment: Bool) {
        if let logged {
            quick.start(stored: logged)
            quick.side = .set
            return
        }
        let nowS = Int64(model.now.timeIntervalSince1970)
        let rows = treatments.rows.filter { $0.treatment.k == .site }
        let row = PumpSets.correct(rows.compactMap { SiteEntry($0.treatment) }, now: nowS).map { rows[$0] }
        let stored = row.flatMap { treatments.canChange($0) ? $0.treatment : nil }
        let site = PumpCard.site(model.pump, now: nowS, params: model.pumpParams, sites: model.siteEntries)
        let refill = model.pump.parts
            .filter { $0.kind == .insulin && $0.by == .pump && $0.start <= nowS }.map(\.start).max()
            .flatMap { PumpSets.refillAsk(now: nowS, refill: $0, site: site?.start, asked: refillShown) ? $0 : nil }
        quick.start(stored: stored, reservoir: refill)
        quick.side = PumpSets.opens(
            refill: refill != nil, correcting: stored != nil, low: KindOrder.low(facts),
            ringing: !facts.ringing.isEmpty,
            treatment: treatment)
        if quick.side == .set { refillShown = refill }
    }

    func openReport() {
        windows.show(.report, title: L10n.t("Glucose Report")) { ReportView(model: report) }
    }

    /// The card guide (#303): the Help menu, the right-click menu, Settings › General, the panel's tip.
    func openGuide() {
        windows.show(.guide, title: GuideText.title) { GuideView(app: model, settings: settings) }
    }

    /// The status item's frame on screen (set by `AppDelegate`): Add Treatment opened from the panel opens under it.
    var statusItemFrame: () -> NSRect? = { nil }
    private let addFocus = AddTreatmentFocus()
    /// Makes what hears a treatment said in Add Treatment; nil = this Mac or this run can't.
    var makeListener: (() -> any SpeechListener)?

    /// The open form's; a language that is being downloaded outlives its window.
    private(set) weak var voice: TreatmentDictation?

    /// The microphone of this run (nil = none), and what closes it: never the one without the other.
    func takeMicrophone(of services: AppServices) {
        makeListener = services.speechListener
        services.alertSounded = { [weak self] in self?.alertSounded() }
    }

    /// An alert sounds: nobody is listened to over it.
    func alertSounded() { voice?.interrupt() }

    /// A treatment said into the form, for one opening of the window.
    private func dictation() -> TreatmentDictation? {
        if let voice, case .downloading = voice.state {
            voice.close()
            return voice
        }
        let voice = makeListener.map { make in
            let chosen = store.value(MacSettings.voiceLanguage)
            return TreatmentDictation(
                listener: make(), language: chosen.isEmpty ? SpokenLanguage.preferred() : chosen,
                numbers: L10n.numbers,
                usual: { [weak self] in
                    guard let self else { return UsualAmounts() }
                    return self.treatments.usual(pump: self.model.logsSetChanges)
                },
                picked: { [weak self] in self?.store.set($0, for: MacSettings.voiceLanguage) })
        }
        self.voice = voice
        return voice
    }

    /// Why there is none.
    private var noVoice: String? {
        guard makeListener == nil else { return nil }
        if #available(macOS 26, *) { return L10n.t("This offline run doesn't use the microphone.") }
        return L10n.t("Needs macOS 26")
    }

    /// Add treatment: the field THE kinds' order puts first has the focus (`KindOrder` over `AppModel.kindFacts`;
    /// `answering` = the alert whose *Treatment* opened it, counted as ringing). It opens under the status item (from
    /// the panel) or, `atPointer`, centred on the pointer (a click elsewhere: a desktop widget, the Treatments window's +).
    /// A pump user's window has two sides (`QuickActions`): `logged` = the set change just logged, shown on *Set*;
    /// `treatment` = opened to log one (*Eat carbs*, *Take insulin*), so on *Treatment*.
    func openAddTreatment(
        answering: AlertKind? = nil, atPointer: Bool = false, logged: Treatment? = nil, treatment: Bool = false
    ) {
        var facts = model.kindFacts
        if let answering { facts.ringing.insert(answering.rawValue) }
        let field = KindOrder.focus(facts, now: Int64(model.now.timeIntervalSince1970))
        // already open: the focus moves to that field (nothing typed is lost)
        let asked = treatment || answering != nil
        if !windows.isOpen(.addTreatment) {
            startQuick(facts, logged: logged, treatment: asked)
        } else if let logged {
            if !quick.touched { startQuick(facts, logged: logged, treatment: false) } else { quick.side = .set }
        } else {
            if asked { quick.side = .treatment }
            addFocus.request(field)
        }
        let placement: AppWindows.Placement =
            atPointer ? .atPointer(NSEvent.mouseLocation) : .underMenuBar(anchor: statusItemFrame())
        quick.onSide = { [weak self] in
            guard let self else { return }
            let set = self.quick.side == .set && self.model.logsSetChanges
            self.windows.rename(
                .addTreatment, set ? SetChangeText.title(self.setNow.word) : L10n.t("Add Treatment"))
        }
        let title =
            quick.side == .set && model.logsSetChanges ? SetChangeText.title(setNow.word) : L10n.t("Add Treatment")
        windows.show(.addTreatment, title: title, placement: placement) {
            AddTreatmentView(
                focus: field, focusRequests: addFocus,
                quiet: { [weak model] rapid, carbs, at in
                    TreatmentQuietNote.of(
                        rapid: rapid, carbs: carbs, at: at, now: Int64(Date().timeIntervalSince1970),
                        settings: model?.alerts?.settings, mirroring: model?.alerts?.mirroring ?? false)
                },
                penDuplicates: { [weak self] entries in self?.treatments.penDuplicates(of: entries) ?? [] },
                quick: model.logsSetChanges ? quick : nil,
                pumpDuplicates: { [weak model] entries in
                    guard let model, model.pump.source != nil,
                        let rapid = entries.first(where: { $0.k == .rapid })
                    else { return [] }
                    return PumpList.near(model.pump.boluses, t: rapid.t)
                },
                voice: dictation(), noVoice: noVoice,
                save: { [weak self] entries, close in
                    guard let self else { return }
                    Task { await self.treatments.add(entries) }
                    if close { self.windows.close(.addTreatment) }
                },
                cancel: { [weak self] in self?.windows.close(.addTreatment) })
        }
    }

    /// Opens the menu bar panel (set by `AppDelegate`; `sukrara://open`).
    var openPanel: () -> Void = {}

    /// Links opened on this Mac: `sukrara://treatment/new` opens Add treatment, `sukrara://open` (a widget click with
    /// no data) the panel; an invite link (`sukrara:join#…`, any other `sukrara:` link, or
    /// `https://sukrara.mauri.app/join#…`) opens Follow, looks the invite up and shows who is inviting with *Follow* /
    /// *Cancel*: it never follows by itself (nothing reaches the relays unless it parses as an invite). Other links are
    /// ignored.
    func open(_ url: URL) {
        switch AppLink(url) {
        case .newTreatment:
            // a widget click: the pointer is on the widget
            if treatments.canWrite { openAddTreatment(atPointer: true) } else { openTreatments() }
        case .panel:
            openPanel()
        case .invite(let text):
            openFollow()
            Task { await follow.open(link: text) }
        case nil:
            break
        }
    }

}

/// Where a link opened on this Mac goes (`WindowCoordinator.open`).
enum AppLink: Equatable {
    /// `sukrara://treatment/new`: the widget's quick Add treatment.
    case newTreatment
    /// `sukrara://open`: the widget with no data asks for the app.
    case panel
    /// An invite link (`https://sukrara.mauri.app/join#…`, `sukrara:join#…` or any other `sukrara:` link), checked by
    /// the follow step before it reaches the relays.
    case invite(String)

    /// nil: not Sukrara's (an `https` link elsewhere than the invite page).
    init?(_ url: URL) {
        if url.scheme == SukraraIDs.urlScheme {
            switch (url.host(), url.path()) {
            case ("treatment", "/new"): self = .newTreatment
            case ("open", ""), ("open", "/"): self = .panel
            default: self = .invite(url.absoluteString)
            }
        } else if url.scheme == "https", url.host() == Self.inviteHost, url.path() == "/join" {
            self = .invite(url.absoluteString)
        } else {
            return nil
        }
    }

    /// The web invite's host (`Wire.inviteBase`).
    static let inviteHost = "sukrara.mauri.app"

    /// A universal link's page when it is the web invite (`https://sukrara.mauri.app/join#…` in a browsing-web
    /// activity), else nil: the system hands over only what the site's `apple-app-site-association` lists, but the
    /// app still opens nothing else.
    static func universal(type: String, url: URL?) -> URL? {
        guard type == NSUserActivityTypeBrowsingWeb, let url, url.scheme == "https", case .invite = AppLink(url) else {
            return nil
        }
        return url
    }
}

/// The links macOS hands the app (`sukrara:` and the web invite: `AppLink`), held until the windows exist: a link that
/// launches Sukrara arrives before `applicationDidFinishLaunching`, and opening it then would drop it. Other links are
/// ignored.
struct LinkInbox {
    /// Links that arrived before launch finished, in order.
    private(set) var pending: [URL] = []
    /// Launch finished: links are opened as they arrive.
    private(set) var isOpen = false

    /// The links to open now; before launch finished they wait (none now).
    mutating func receive(_ urls: [URL]) -> [URL] {
        let ours = urls.filter { AppLink($0) != nil }
        guard isOpen else {
            pending += ours
            return []
        }
        return ours
    }

    /// Launch finished: the links that waited, in the order they came (each handed out once).
    mutating func launched() -> [URL] {
        isOpen = true
        defer { pending = [] }
        return pending
    }
}

/// The settings window with the app's live parts: open at login (the login item), the updater.
private struct SettingsWindowContent: View {
    let model: SettingsModel
    let app: AppModel
    let openFollow: () -> Void
    let answerSource: () -> Void
    let openAbout: () -> Void
    let openGuide: () -> Void

    var body: some View {
        SettingsView(
            model: model,
            loginItem: app.loginItem,
            updates: app.updates,
            openFollow: openFollow,
            reconnect: app.follower == nil ? nil : { [weak app] in app?.networkCameBack() },
            answerSource: answerSource,
            alerts: app.alerts,
            openAbout: openAbout, openGuide: openGuide)
    }
}
