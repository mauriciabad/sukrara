// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

/// The settings window's state over the store: the panes, "Settings from", the card settings, the unit, the wearer's
/// mirrored values. Every change applies at once; the app picks it up through the defaults change.
@Observable
public final class SettingsModel {
    /// The panes in toolbar order (schema `settings.pane`'s values); an unknown stored one opens General.
    public enum Pane: String, CaseIterable, Sendable {
        case general, source, alerts, readings, graph, metrics, pump, infusionSet, assistants

        /// The toolbar's panes: the pump's two only in a build that has them (`pumpOffered`). HIG: a settings window's panes
        /// stay put, so they are there whether or not she uses a pump; greyed, they say what they need.
        static var shown: [Pane] {
            allCases.filter { ![.pump, .infusionSet].contains($0) || SettingsModel.pumpOffered }
        }
    }

    /// Settings › Pump and setup's *Do you use an insulin pump?* exist (on since the MiniMed source's pump, docs/54 I2).
    public static let pumpOffered = true

    @ObservationIgnored let store: any SettingsStoring
    public let alerts: AlertSettingsStore
    public let follow: FollowModel
    /// Juggluco on this network (Settings › Source).
    public let juggluco: JugglucoModel
    /// A Nightscout site (Settings › Source, setup's Connect).
    public let nightscout: NightscoutModel
    /// LibreLinkUp (Settings › Source, setup's Connect).
    public let libreLinkUp: LibreLinkUpModel
    /// Dexcom Share (Settings › Source, setup's Connect).
    public let dexcomShare: DexcomShareModel
    /// MiniMed's CareLink (Settings › Source, setup's sign-in).
    public let careLink: CareLinkModel
    /// Medtrum EasyView, a pump source (Settings › Insulin Pump).
    public let easyView: EasyViewModel
    /// Her infusion sets (Settings › Infusion Set); nil in a render that shows none.
    @ObservationIgnored public var sets: InfusionSetModel?
    /// AI apps on this Mac that may ask (Settings › Assistants); a render's own is empty.
    @ObservationIgnored var assistants = AssistantsModel()
    /// Whose glucose and where it comes from (Settings › Source, setup's two steps).
    public let source: SourceChoiceModel
    /// The sensor's start and wear length of a source that doesn't say them (Settings › Source › *Sensor*).
    public let sensorLife: SensorLifeModel
    /// *Keep following?* and the leave questions (one person, one link).
    public let leave: LeaveLinkModel
    /// Settings › Source's *Also saved on this Mac*.
    public let alsoSaved: AlsoSavedModel
    /// Why a metric of `window` seconds isn't on the card: the seconds its readings cover and need (nil = it is, or not
    /// known; `SlotNumbers.need`): Settings › Metrics says it (`MetricNeed`).
    @ObservationIgnored var need: (TimeInterval) -> (have: TimeInterval, need: TimeInterval)? = { _ in nil }
    /// The wearer's mirrored settings (nil while not following or none arrived yet).
    public var wearer: WearerSettings?
    /// Whether macOS lets Sukrara post Time Sensitive (Settings › Alerts, the setup's notification step); nil: this run
    /// posts no notifications.
    var timeSensitive: TimeSensitive?
    /// What macOS allows Sukrara now.
    var notifications: NotificationPermission = .allowed
    /// The Mac is muted or its volume is at zero (`MacSound`), as of the last `checkNotifications`.
    var macSoundOff = false
    /// Reads both again (the app's; nothing in a render or a test).
    @ObservationIgnored var checkNotifications: () -> Void = {}
    /// Why a test alert of `kind` sent now can't be seen or heard; nil: nothing known.
    func testAlertHold(_ kind: AlertKind) -> TestAlertHold? {
        TestAlertHold.of(
            permission: notifications, pack: alerts.settings.soundPack(for: kind), macSoundOff: macSoundOff)
    }
    /// What macOS turns down for Sukrara now (`NotificationPermission.down`: banners, sound).
    var quietDown: Set<String> { notifications.down }
    /// The panel's quiet-alerts warning hidden for these (schema `alerts.quietHidden`; the app keeps it in step).
    var quietHidden: Set<String> = []
    /// *Show Warning*: the app forgets the hidden warning (`AppModel.hideQuietWarning`).
    @ObservationIgnored var showQuietWarning: () -> Void = {}
    /// Banners or sound are down and the person hid the panel's warning: Settings › Alerts says so, with *Show Warning*.
    var quietWarningHidden: Bool { !quietDown.isEmpty && !QuietWarning.shown(down: quietDown, hidden: quietHidden) }
    /// Where Sukrara stands with a Focus (#184); nil: this run posts no notifications.
    var focusStatus: FocusStatus? { timeSensitive.map { FocusStatus(through: throughFocus, timeSensitive: $0) } }
    /// The pane shown; the window reopens on it.
    public var pane: Pane {
        didSet {
            store.set(pane.rawValue, for: MacSettings.settingsPane)
            pages = []  // a pane opens at its top level
            pumpNotNow = nil
        }
    }
    /// The pages open in the pane, the one shown last (its row's chevron; back: ⌘[ / Esc); empty = the pane itself.
    var pages: [SettingsPage] = [] { didSet { pagesChanged() } }
    /// The list open over the window: *Choose Pump…* or *Choose Source…*; nil = none.
    var chooser: PumpOrSource?
    /// The pump in use brought the glucose and another was chosen, or none: the glucose needs a new source first, and
    /// nothing changes until it connects.
    var leaving: PumpSystem?
    /// Medtrum was picked and nobody is signed in to EasyView yet: it is the pump once they are.
    var addingMedtrum = false
    /// *Is this Ana's pump?* closed without an answer: it isn't asked again by itself while the pane is open.
    var pumpNotNow: AccountPump?
    /// A pump just taken off with *No pump*, until its *Undo* goes.
    var removedPump: PumpSystem?
    /// *Example* or *Your Data* on every pane's preview: one choice for all of them while the window is open, never
    /// stored: Settings opens on the example (Android `PreviewChoice`).
    var previewsYours = false
    /// What the panel's card shows now (`AppModel.cardData`), for the previews' *Your Data*; nil = nothing to show (renders).
    @ObservationIgnored var cardData: () -> CardData? = { nil }
    /// "Copy the wearer's settings…", "Reset to Defaults…" and "Reset all graph settings…" are asked first.
    public var confirmingCopy = false
    public var confirmingReset = false
    public var confirmingResetAll = false
    public let version: String
    /// Which version this is (Settings › General › About says so).
    public let distribution: Distribution
    /// A release or a development build (the version's text says which).
    public let appBuild: AppBuild
    private var revision = 0

    public init(
        store: any SettingsStoring, follow: FollowModel, wearer: WearerSettings? = nil, version: String,
        distribution: Distribution = .github, appBuild: AppBuild = .release
    ) {
        self.store = store
        self.alerts = AlertSettingsStore(store: store)
        self.follow = follow
        self.juggluco = JugglucoModel(store: store)
        self.nightscout = NightscoutModel(store: store)
        self.libreLinkUp = LibreLinkUpModel(store: store)
        self.dexcomShare = DexcomShareModel(store: store)
        self.careLink = CareLinkModel(store: store)
        self.easyView = EasyViewModel()
        self.source = SourceChoiceModel(store: store)
        self.sensorLife = SensorLifeModel(store: store)
        self.leave = LeaveLinkModel()
        self.alsoSaved = AlsoSavedModel()
        self.wearer = wearer
        self.version = version
        self.distribution = distribution
        self.appBuild = appBuild
        pane = Pane(rawValue: store.value(MacSettings.settingsPane)) ?? .general
        leave.settings = self
        alsoSaved.settings = self
        source.takePump = { [weak self] in self?.usePump(PumpSystem(rawValue: $0)) }
        easyView.signedIn = { [weak self] in self?.signedInToEasyView() }
    }

    // MARK: Settings from

    /// The source is another Sukrara (an unanswered Mac that follows someone included): *Settings from* and the escalation switch exist only then
    /// (one person, one link; Appendix G findings 9 and 13).
    public var linkSource: Bool { _ = revision; return source.running.map(\.stream) ?? false }

    /// Rows mirror the wearer (read-only) while following in "Settings from: Wearer".
    public var mirrors: Bool { settingsFrom == .wearer && wearer != nil }
    /// The card settings are this Mac's own and editable (Custom); otherwise the panes show what's in use, read-only.
    public var editable: Bool { settingsFrom == .custom }

    public var settingsFrom: SettingsFrom {
        get { _ = revision; return store.settingsFrom }
        set {
            store.set(newValue.rawValue, for: MacSettings.settingsFrom)
            // `alerts.source` is derived from `follower.settingsFrom` (schema): wearer = mirror, else own rules.
            let source: AlertSource = newValue == .wearer ? .wearer : .own
            if alerts.settings.source != source { alerts.update { $0.source = source } }
            revision += 1
        }
    }

    /// "Use my own settings": this Mac's values, editable.
    public func useOwn() { settingsFrom = .custom }

    /// "Copy the wearer's settings" (after the confirmation): this Mac's own card settings and alert rules become the
    /// wearer's mirrored ones, as a starting point, and Custom applies them. Sounds and what isn't mirrored stay.
    public func copyWearer() {
        guard let wearer else { return }
        let g = GraphConfig.load(from: WearerOnly(), wearer: wearer)
        writeGraph(g)
        let copied = alerts.settings.withMirroredDefaults().mirroring(wearer)
        alerts.update { $0 = copied }
        settingsFrom = .custom
    }

    /// Makes the settings in use this Mac's own and applies them (Custom): the wearer's, as "Copy the wearer's
    /// settings" does, or Sukrara's defaults. Nothing on screen changes; from then on a change to a mirrored value made
    /// outside the Settings window (setup's alert step) applies. Already Custom: nothing to do.
    public func useInUseAsOwn() {
        switch settingsFrom {
        case .custom: return
        case .wearer where wearer != nil: copyWearer()
        case .wearer:
            writeGraph(GraphConfig())
            let defaults = alerts.settings.withMirroredDefaults()
            alerts.update { $0 = defaults }
            settingsFrom = .custom
        }
    }

    /// Sukrara's defaults as this Mac's own (leaving a link with *Sukrara's defaults*, or their settings were the
    /// defaults): the mirrored card settings and alert rules at their defaults, *This Mac's own*.
    public func useDefaultsAsOwn() {
        writeGraph(GraphConfig())
        let defaults = alerts.settings.withMirroredDefaults()
        alerts.update { $0 = defaults }
        settingsFrom = .custom
    }

    /// "Reset to Defaults" (after the confirmation, Custom only): this Mac's own mirrored settings (ranges, graph,
    /// metrics, lines, last treatment, sensor countdown, alert rules and quiet rules) become Sukrara's defaults. Sounds,
    /// the no-data alert, Mute all, the notification actions and each place's own time stay.
    public func resetToDefaults() {
        guard editable else { return }
        var defaults = GraphConfig()
        // *When they don't fit* is this Mac's own, not one of the mirrored ones
        defaults.metricsSmaller = graph.metricsSmaller
        writeGraph(defaults)
        let reset = alerts.settings.withMirroredDefaults()
        alerts.update { $0 = reset }
    }

    /// Who the mirrored settings come from now, in one sentence (General › Settings › In use).
    public var inUse: String {
        switch settingsFrom {
        case .custom: return L10n.t("This Mac's own settings, in the Alerts, Readings, Graph and Metrics panes.")
        case .wearer:
            let who = wearer?.wearer ?? L10n.t("this person")
            if wearer != nil { return L10n.t("\(who)'s settings from their phone.") }
            guard case .following = follow.status else {
                return L10n.t("Not following anyone, so Sukrara's defaults are used.")
            }
            return L10n.t("Waiting for \(who)'s settings. Sukrara's defaults are used until they arrive.")
        }
    }

    /// Where a read-only (mirrored) value comes from, said after it: "from Marta" while the wearer's settings apply,
    /// "Sukrara's default" before their settings arrived. Empty in This Mac's own (editable).
    public var mirrorSource: String {
        switch settingsFrom {
        case .custom: return ""
        case .wearer where wearer != nil: return L10n.t("from \(wearer?.wearer ?? L10n.t("this person"))")
        case .wearer: return L10n.t("Sukrara's default")
        }
    }

    // MARK: card settings

    /// The card settings in use (the menu bar's; each place may show its own time).
    public var graph: GraphConfig {
        _ = revision
        return GraphConfig.load(from: store, wearer: wearer)
    }

    /// The readings come from a pump that sends its own arrow (`AppModel.pumpArrows`, #289): what *Same as your pump* and
    /// *By your pump* are about; without one, the sensor's.
    @ObservationIgnored public var pumpArrows: () -> Bool = { false }

    /// The readings come with a rate of their own (the sensor's or the pump's); false = there is no arrow to take.
    @ObservationIgnored public var arrowArrives: () -> Bool = { true }

    /// The card's settings in use, with whether the readings are a pump's (`graph` doesn't know it: it is the source's).
    private var arrowGraph: GraphConfig {
        var g = graph
        g.pumpArrows = pumpArrows()
        return g
    }

    /// *Same as your pump* / *Same as your sensor's app* (Readings › Trend arrow; mirrored): on, the two below wait.
    public var trendSame: Bool {
        get { graph.trendSame.isOn(pump: pumpArrows()) }
        set { updateGraph { $0.trendSame = newValue ? .on : .off } }
    }

    /// *How the trend is calculated*: the one in use. While `trendSame` is on that is the rate that comes with each
    /// reading, or where none comes the calculation that stands in for it. A pick is the person's own choice, which
    /// turning `trendSame` off brings back.
    public var trend: TrendSetting {
        get {
            guard trendSame else { return graph.trend }
            return arrowArrives() ? .sensor : arrowGraph.usedTrend.otherwise ?? .ownStandard
        }
        set { updateGraph { $0.trend = newValue } }
    }

    /// *How the arrow looks*, the same way.
    public var arrows: ArrowStyle {
        get { arrowGraph.drawnArrows }
        set { updateGraph { $0.arrows = newValue } }
    }

    /// Where every arrow takes the trend from now.
    public var usedTrend: TrendSetting { arrowGraph.usedTrend.setting }

    // MARK: Settings › Pump (schema section `pump`)

    /// The pump hub's state now (`AppModel.pump`): the source linked, her usual, the pump's maximum, her shape.
    @ObservationIgnored public var pumpState: () -> PumpState = { .none }
    /// The glucose and the pump as they arrive (`AppModel.sourceNow`); an empty one in a render that shows none.
    @ObservationIgnored var sourceNow: () -> SourceNow = { SourceNow() }
    /// *Is this Ana's pump?* answered, about the question that was on screen (`AppModel.answerPump`).
    @ObservationIgnored var answerPump: (_ asked: AccountPump, _ same: Bool) -> Void = { _, _ in }
    /// The glucose this Mac shows is someone else's (`AppModel.followsSomeoneElse`): Settings › Alerts doesn't show
    /// *Where should your alerts ring?* nor the unexplained-high checklist then (contracts/alerts/SPEC.md §2, §9).
    @ObservationIgnored public var followsSomeoneElse: () -> Bool = { false }
    /// The pump as the card has it: its states, its parts with their time left; nil = nothing heard of one.
    func pumpCard() -> PumpCard? {
        cardData()?.pump ?? PumpCard.of(pumpState(), now: Int64(Date().timeIntervalSince1970), params: pumpParams())
    }
    /// A pump sends active insulin: the metrics not chosen start with it, and it can be chosen.
    public var sendsIob: Bool { pumpState().source?.caps.sendsIob == true }
    /// The pump logic's settings in use (the day from the alert settings' night end), for her usual and her shape.
    @ObservationIgnored public var pumpParams: () -> PumpParams = { PumpParams() }

    /// They use a pump (each device's own; schema `source.pump`): one was chosen. Set without saying which: one Sukrara
    /// can't name.
    public var pumpUser: Bool {
        get { _ = revision; return store.usesPump }
        set { usePump(newValue ? store.pumpSystem ?? .other : nil) }
    }

    /// The stored pump changed (`AppModel.takePump`): one taken off leaves at once.
    @ObservationIgnored var pumpChanged: () -> Void = {}

    /// The pump used (nil = no pump). The first one takes the treatments' mute lines off this Mac's own *Treatments on the
    /// graph*, none puts them back (the pump defaults, `PumpLook.marks`).
    public func usePump(_ pump: PumpSystem?) {
        let had = store.usesPump
        store.set(pump?.rawValue ?? PumpSystem.none, for: MacSettings.sourcePump)
        if had != (pump != nil) {
            store.set(
                PumpLook.marks(MarkShow.parseSettings(store.value(MacSettings.marks)), pump: pump != nil).settingsText,
                for: MacSettings.marks)
        }
        pumpChanged()
        // another pump, or none: where her alarms ring was said of the one before (SPEC §2 "Alert sources")
        if pump == nil || alerts.settings.ringsPump != pump?.rawValue { forgetRings() }
        revision += 1
    }

    /// Where her alarms ring was answered about another pump: every alert rings as set and the panel asks again, also when its
    /// tip was closed for the pump before.
    func forgetRings() {
        guard !alerts.settings.rings.isEmpty else { return }
        alerts.update { $0.rings = [] }
        store.set(false, for: MacSettings.alertRingsTipClosed)
        onRingsForgotten()
    }

    /// The panel's *Where should your alerts ring?* shows again (`AppModel.ringsTipClosed`).
    @ObservationIgnored var onRingsForgotten: () -> Void = {}

    /// The active-insulin shape: a person's own look, never mirrored.
    public var pumpShape: PumpShapeKind {
        get { _ = revision; return PumpShapeKind(rawValue: store.value(MacSettings.pumpShape)) ?? .drop }
        set { store.set(newValue.rawValue, for: MacSettings.pumpShape); revision += 1 }
    }

    /// Active insulin beside the glucose in the menu bar ("124 2.4u"): this Mac's own.
    public var menubarPumpIob: Bool {
        get { _ = revision; return BarText(stored: store.value(MacSettings.menubarPumpIob)).insulin }
        set {
            store.set((newValue ? BarText.withInsulin : .glucose).rawValue, for: MacSettings.menubarPumpIob)
            revision += 1
        }
    }

    /// Changes Settings › Pump's mirrored rows (Custom only), like the card's other settings.
    public func updatePump(_ change: (inout PumpLook) -> Void) { updateGraph { change(&$0.pump) } }

    /// The treatments' mute lines show (any kind's): Settings › Pump's second place for *Treatments on the graph*.
    public var muteLines: Bool {
        get { PumpLook.muteLines(graph.marks) }
        set { updateGraph { $0.marks = PumpLook.marks($0.marks, pump: !newValue) } }
    }

    /// The newest reading the app shows, with its trend (Readings › Trend arrow's preview); nil = none.
    @ObservationIgnored public var newestReading: () -> Reading? = { nil }

    public var unit: GlucoseUnit {
        get { _ = revision; return store.unit }
        set { store.set(newValue.rawValue, for: MacSettings.unit); revision += 1 }
    }

    /// AI apps on this Mac can ask (schema `assistants.ask`); the app follows the change.
    var assistantsAsk: Bool {
        get { _ = (revision, assistants.on); return store.value(MacSettings.assistantsAsk) }  // it can go off by itself
        set { store.set(newValue, for: MacSettings.assistantsAsk); revision += 1 }
    }

    /// Read Glucose Aloud from any app with its keys (schema `general.readAloudShortcut`); the app follows the change.
    public var readAloudShortcut: Bool {
        get { _ = revision; return store.value(MacSettings.readAloudShortcut) }
        set { store.set(newValue, for: MacSettings.readAloudShortcut); revision += 1 }
    }

    /// How the status item looks (schema `statusbar.macValue`, `statusbar.macColor`, `statusbar.macTrend`): always
    /// this Mac's own, never mirrored; the status item follows the change.
    var menubarStyle: MenubarStyle {
        get { _ = revision; return MenubarStyle(store: store) }
        set {
            let old = MenubarStyle(store: store)
            if newValue.value != old.value { store.set(newValue.value.rawValue, for: MacSettings.menubarValue) }
            if newValue.corners != old.corners {
                store.set(newValue.corners.rawValue, for: MacSettings.menubarPillCorners)
            }
            if newValue.color != old.color { store.set(newValue.color, for: MacSettings.menubarColor) }
            if newValue.trend != old.trend { store.set(newValue.trend.rawValue, for: MacSettings.menubarTrend) }
            revision += 1
        }
    }

    /// Let Sukrara through a Focus (schema `alerts.throughFocus`); the notifier reads it at each post.
    public var throughFocus: Bool {
        get { _ = revision; return store.value(MacSettings.throughFocus) }
        set { store.set(newValue, for: MacSettings.throughFocus); revision += 1 }
    }

    /// The shown value of a number setting: this Mac's in Custom, else the source's (`GraphSource`).
    public func number(_ n: MacSettings.Number) -> Double {
        _ = revision
        return GraphSource(store: store, wearer: wearer).number(n)
    }

    public func setNumber(_ v: Double, _ n: MacSettings.Number) {
        guard editable else { return }
        if store.setNumber(v, for: n) { revision += 1 }
    }

    /// A place's own time shown (0 = Same as the menu bar): always this Mac's (docs/38).
    public func placeHours(_ p: GraphPlace) -> Double { _ = revision; return store.number(p.hours) }
    public func setPlaceHours(_ v: Double, _ p: GraphPlace) { if store.setNumber(v, for: p.hours) { revision += 1 } }
    /// A part of the graph on the menu bar's card, which the widgets follow.
    public func shows(_ part: GraphPart) -> Bool { graph[keyPath: part.path] }
    public func show(_ part: GraphPart, _ on: Bool) {
        if let own = part.own {
            store.set(on, for: own)
            revision += 1
        } else {
            updateGraph { $0[keyPath: part.path] = on }
        }
    }
    /// The widgets' own of a part (nil = Same as the menu bar); always this Mac's.
    public func widgetsShow(_ part: GraphPart) -> Bool? {
        _ = revision
        return PlaceOverride(stored: store.value(part.widgets)).own
    }
    public func setWidgetsShow(_ part: GraphPart, _ own: Bool?) {
        store.set(PlaceOverride(own: own).rawValue, for: part.widgets)
        revision += 1
    }
    /// The widgets' own *Metrics shown* (nil = Same as the menu bar); always this Mac's.
    public var widgetsMetrics: Int? {
        get { _ = revision; return Int(store.value(MacSettings.widgetMetricsCount)) }
        set {
            store.set(newValue.map(String.init) ?? PlaceOverride.same.rawValue, for: MacSettings.widgetMetricsCount)
            revision += 1
        }
    }
    /// *When they don't fit*: this Mac's own, also while the rest comes from the wearer.
    public var metricsSmaller: Bool {
        get { graph.metricsSmaller }
        set { store.set(newValue ? "smaller" : "fewer", for: MacSettings.metricsFit); revision += 1 }
    }

    /// Changes this Mac's card settings (Custom only): `change` edits the current ones, the result is stored.
    public func updateGraph(_ change: (inout GraphConfig) -> Void) {
        guard editable else { return }
        var g = graph
        change(&g)
        writeGraph(g)
    }

    public func addLine(_ mgdl: Double) {
        updateGraph { $0.lines = GraphConfig.parseLines(GraphConfig.linesText($0.lines + [Int(mgdl)])) }
    }

    public func removeLine(_ mgdl: Int) { updateGraph { $0.lines.removeAll { $0 == mgdl } } }

    public var rangesChanged: Bool { graph.bands != GraphConfig().bands }
    public func resetRanges() { updateGraph { $0.bands = GraphConfig().bands } }
    /// The treatments' marks as Sukrara starts them: a pump user's without their mute lines (`PumpLook.marks`).
    private var startMarks: MarkShow {
        PumpLook.marks(.defaults, pump: pumpUser || pumpState().source != nil)
    }
    public var marksChanged: Bool { graph.marks != startMarks }
    public func resetMarks() {
        let marks = startMarks
        updateGraph { $0.marks = marks }
    }
    public var ringOrderChanged: Bool { graph.ringOrder != DEFAULT_RING_ORDER }
    public func resetRingOrder() { updateGraph { $0.ringOrder = DEFAULT_RING_ORDER } }
    /// Any setting of the Metrics pane differs from the defaults.
    public var metricsChanged: Bool {
        let d = GraphConfig()
        return graph.slots != d.slots || graph.lastOn != d.lastOn || graph.lastShown != d.lastShown
            || graph.metricsShown != d.metricsShown || graph.metricsSmaller != d.metricsSmaller
            || graph.mainLeft != d.mainLeft || graph.temporaryBefore != d.temporaryBefore
            || graph.pump.statuses != d.pump.statuses || graph.ringRange != d.ringRange
            || graph.ringMarks != d.ringMarks
            || graph.ringOrder != d.ringOrder || widgetsMetrics != nil
    }
    /// "Reset Metrics…" (after the confirmation): the metrics, the last treatment and the rings' look back to their
    /// defaults; the ranges stay.
    public func resetMetrics() {
        let d = GraphConfig()
        updateGraph {
            $0.slots = d.slots
            $0.lastOn = d.lastOn
            $0.lastShown = d.lastShown
            $0.metricsShown = d.metricsShown
            $0.metricsSmaller = d.metricsSmaller
            $0.mainLeft = d.mainLeft
            $0.temporaryBefore = d.temporaryBefore
            $0.pump.statuses = d.pump.statuses
            $0.ringRange = d.ringRange
            $0.ringMarks = d.ringMarks
            $0.ringOrder = d.ringOrder
        }
        widgetsMetrics = nil
    }
    /// `g` with what the Graph pane shows at its defaults; what the other panes show (ranges and trend arrow, metrics
    /// and last treatment, pump) stays. Android `GraphSection.All`.
    private func graphPaneReset(_ g: GraphConfig) -> GraphConfig {
        let d = GraphConfig()
        var g = g
        g.hours = d.hours
        g.side = d.side
        g.columnCrown = d.columnCrown
        g.gridHours = d.gridHours
        g.marks = startMarks
        g.lines = d.lines
        g.countdownHours = d.countdownHours
        (g.iobGraph, g.pumpLine, g.pump.line, g.pump.bands) = (d.iobGraph, d.pumpLine, d.pump.line, d.pump.bands)
        (g.pump.reservoir, g.pump.battery) = (d.pump.reservoir, d.pump.battery)
        return g
    }
    /// Any setting of the Graph pane differs from the defaults (the places' own ones included).
    public var graphChanged: Bool {
        graph != graphPaneReset(graph) || GraphPart.allCases.contains { !shows($0) || widgetsShow($0) != nil }
            || GraphPlace.allCases.contains { placeHours($0) != $0.hours.format.default }
    }

    /// "Reset Graph Settings…" (after the confirmation): what the Graph pane shows back to its defaults, the widgets'
    /// own included; the other panes' settings stay.
    public func resetGraph() {
        guard editable else { return }
        let reset = graphPaneReset(graph)
        updateGraph { $0 = reset }
        for p in GraphPlace.allCases { store.set(p.hours.format.default, for: p.hours.spec) }
        for part in GraphPart.allCases {
            store.set(PlaceOverride.same.rawValue, for: part.widgets)
            if let own = part.own { store.set(true, for: own) }
        }
        revision += 1
    }

    /// Stores every mirrored card setting of `g` in its stored form.
    private func writeGraph(_ g: GraphConfig) {
        let b = g.bands
        let numbers: [(MacSettings.Number, Int)] = [
            (MacSettings.bandVeryLow, b.veryLow), (MacSettings.bandLow, b.low), (MacSettings.bandTight, b.tight),
            (MacSettings.bandHigh, b.high), (MacSettings.bandVeryHigh, b.veryHigh),
            (MacSettings.bandExtremelyHigh, b.extremelyHigh), (MacSettings.graphHours, g.hours),
            (MacSettings.gridHours, g.gridHours),
            (MacSettings.countdownHours, g.countdownHours),
        ]
        for (n, v) in numbers { store.setNumber(Double(v), for: n) }
        store.set(g.slots.map(GraphConfig.slotsText) ?? "", for: MacSettings.slots)
        store.set(String(g.metricsShown), for: MacSettings.metricsCount)
        store.set(g.metricsSmaller ? "smaller" : "fewer", for: MacSettings.metricsFit)
        store.set(g.mainLeft ? "left" : "right", for: MacSettings.metricsSide)
        store.set(g.temporaryBefore ? "before" : "after", for: MacSettings.temporaryPlace)
        store.set(g.ringRange.rawValue, for: MacSettings.ringRange)
        store.set(GraphConfig.ringOrderText(g.ringOrder), for: MacSettings.ringOrder)
        store.set(g.ringMarks, for: MacSettings.ringMarks)
        store.set(g.side, for: MacSettings.side)
        store.set(g.columnCrown, for: MacSettings.columnCrown)
        store.set(g.marks.settingsText, for: MacSettings.marks)
        store.set(GraphConfig.linesText(g.lines), for: MacSettings.lines)
        store.set(g.lastOn, for: MacSettings.lastTreatment)
        store.setNumber(g.lastShown.rapid / 3600, for: MacSettings.lastRapidHours)
        store.setNumber(g.lastShown.carbs / 3600, for: MacSettings.lastCarbsHours)
        store.set(g.trendSame.rawValue, for: MacSettings.trendSame)
        store.set(g.trend.rawValue, for: MacSettings.trend)
        store.set(g.arrows.rawValue, for: MacSettings.arrowStyle)
        // Settings › Pump's mirrored rows (the shape is this Mac's own, never written from here)
        let p = g.pump
        store.set(p.corrections, for: MacSettings.pumpCorrections)
        store.setNumber(Double(p.windowMin), for: MacSettings.pumpWindow)
        store.set(p.scale.auto, for: MacSettings.pumpScaleAuto)
        let scale: [(MacSettings.Number, Double)] = [
            (MacSettings.colourTimes, p.scale.colourTimes), (MacSettings.colourDays, Double(p.scale.colourDays)),
            (MacSettings.colourExtra, p.scale.colourExtra), (MacSettings.tipTimes, p.scale.tipTimes),
            (MacSettings.tipDays, Double(p.scale.tipDays)), (MacSettings.tipExtra, p.scale.tipExtra),
        ]
        for (n, v) in scale { store.setNumber(v, for: n) }
        store.set(p.reservoir.rawValue, for: MacSettings.reservoirFormat)
        store.set(p.battery.rawValue, for: MacSettings.batteryFormat)
        store.set(PumpLook.modeNamesText(p.modeNames), for: MacSettings.pumpModeNames)
        store.set(g.iobGraph, for: MacSettings.iobGraph)
        store.set(g.pumpLine, for: MacSettings.pumpLine)
        store.set(PumpLook.kindsText(p.line), for: MacSettings.pumpLineKinds)
        store.set(PumpLook.bandsText(p.bands), for: MacSettings.pumpBands)
        store.set(PumpLook.statusesText(p.statuses), for: MacSettings.pumpStatus)
        revision += 1
    }

    // MARK: alert settings

    /// The follow as its runtime says it: what an earlier version stored of the night is settled (`AlertSettingsStore`),
    /// before the rules run with it. `theirs`: the wearer's settings while they are the source. Following nobody may only
    /// mean that the follow isn't read yet.
    func settleNight(_ link: LinkState, _ theirs: WearerSettings?) {
        switch link {
        case .following where theirs != nil:
            alerts.settleNight(inTheirs: settingsFrom == .wearer && theirs?.bool("alerts.night.on") == true)
        case .joining, .requested: alerts.settleNight(inTheirs: false)
        default: break
        }
    }

    /// The alert rules in use as the Alerts pane shows them: the wearer's mirrored values, the defaults (Default) or
    /// this Mac's own; what isn't mirrored is always this Mac's. Her *Alert sources* only on her own glucose (SPEC §2).
    public var shownAlerts: AlertSettings {
        _ = revision
        var s = alerts.settings.inUse(from: settingsFrom, wearer: wearer)
        if followsSomeoneElse() { s.rings = [] }
        return s
    }

    /// The mirrored alert rows (thresholds, repeats, quiet times) are read-only outside Custom: they come from the
    /// wearer or the defaults.
    public var alertsMirrored: Bool { !editable }
}

/// A store with nothing in it and "Settings from: Wearer": loads only what the wearer sent (else the defaults).
final class WearerOnly: SettingsStoring, Sendable {
    func value<Value>(_ spec: SettingSpec<Value>) -> Value {
        spec.key == MacSettings.settingsFrom.key
            ? (SettingsFrom.wearer.rawValue as? Value ?? spec.defaultValue)
            : spec.defaultValue
    }
    func set<Value>(_ value: Value, for spec: SettingSpec<Value>) {}
}
