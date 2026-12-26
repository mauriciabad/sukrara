// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

// The sockets between the parts of the real app. `LiveLogic` (App/Live) is the one hub: it keeps what sources tell,
// runs the alert rules over it and fills the seam (`Logic`). A source knows no rule, no store and no screen. Which source is
// on, and the change from one to the next, is `SourceDesk`'s (App/Sources): the hub hears one stream, of one person.

/// What a source tells the hub. Each case is whole: it replaces what was known of it, except `readings`, which add.
nonisolated enum SourceNews: Sendable {
    /// What is chosen, and how far a sensor's pairing is: at every start before anything else, and at every change.
    case source(SourceFacts)
    /// Whose glucose comes from here on: an id that is the same for the same person for ever, and never another's. nil =
    /// nobody's: no source, a sensor not paired yet, a follow not accepted yet. *No data* counts from it. It is of the person in
    /// the last `source`, and comes again when that one is said to be somebody else.
    case history(String?)
    /// The person scanned this iPhone's own sensor, the one of before or another: it starts anew, and *No data* counts from now.
    case scanned
    /// New ones, or ones that fill a gap, in any order; the hub sorts, merges and keeps them.
    case readings([Reading])
    /// The source keeps older days now than it did (`Desk.stored`): there is more to look back at.
    case olderStored
    /// Run once all told before is on this iPhone's disk, and not at all if the disk refuses it: a source that asks for a
    /// reading only once (a sensor) counts it as told then. iOS may end the app at any moment before.
    case stored(@MainActor () -> Void)
    /// The source answered now, with or without a reading: *No data* and the words for it need to know.
    case answered(Date)
    /// Why nothing comes, `.live` once it does.
    case why(WhyFacts)
    case sensor(SensorInfo?)
    /// The sensor that this iPhone reads itself, by its serial: at every start and at every change of it, before what it says. nil =
    /// none any more.
    case worn(WornSensor?)
    /// What it said in its own words, after the readings made of it: LibreView gets these. `done` gives iOS's time back.
    case said(SensorSaid, done: @Sendable () -> Void)
    /// It sent again all that it keeps from that minute of its life on (`SensorSource.resend`), and all of it was said.
    case resent(from: Int)
    /// The glucose comes from LibreLinkUp: the app that uploads it to LibreView, at every answer. nil = none.
    case libreApp(LibreApp?)
    /// Whose glucose it is, as the source says it (nil = yours).
    case name(String?)
    /// Entries that came with the glucose, and which of them can't be changed here.
    case treatments(LogFacts)
    case pump(PumpState)
    /// Which pump is used, whose it is, and why it doesn't show.
    case pumpUse(PumpFacts)
    /// Following: the alarms open on their pump now, from its newest event (SPEC §8).
    case pumpAlarms(PumpAlarmsNow)
    /// Following another Sukrara: how it stands, all that the Mac's follower code knows of the wearer (settings, alerts
    /// in force, quiets), and each alert of theirs as it comes.
    case link(LinkFacts)
    case wearer(FollowerSnapshot)
    case wearerAlert(AlertPayload)
    /// The accounts and sites this iPhone knows, whether one is the source or not.
    case accounts(AccountFacts)
    /// The person deleted what was kept of this history: the hub's files of it go too.
    case forgotten(String)
}

/// A sensor of this iPhone's own. Its serial is for LibreView alone: never on a screen, nor in a log.
nonisolated struct WornSensor: Equatable, Sendable {
    var serial: String
    var start: Date
    var warmupEnd: Date
    var end: Date
    /// When it was scanned here last; nil = with a version that didn't keep it. What it told before somebody else may have sent.
    var scanned: Date?
}

/// The app that uploads a person's glucose to LibreView while it comes from LibreLinkUp.
nonisolated struct LibreApp: Equatable, Sendable {
    /// Which one: LibreLinkUp's device type (`dtid`); nil = it doesn't say.
    var type: Int?
    /// Its newest reading there, and when LibreLinkUp last answered: whether its upload goes on.
    var newest: Date?
    var answered: Date?
}

/// Values as the sensor said them, each by the minute of its life that it was measured in.
nonisolated struct SensorSaid: Equatable, Sendable {
    struct Value: Equatable, Sendable {
        var minute: Int
        /// Its own number, over 400 too.
        var mgdl: Int
        var at: Date
        /// mg/dL a minute.
        var rate: Double?
    }

    /// The value of this minute; nil = none, or a *Low*, which has no number.
    var live: Value?
    /// Its 5-minute values, told before or not.
    var fives: [Value] = []
}

/// One source of glucose, for as long as it is the chosen one. The hub never runs two at once.
protocol LiveSource: AnyObject {
    var kind: SourceKind { get }
    /// `since`: the newest reading the hub has of this history, so that a gap can be filled.
    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void)
    /// Ends every connection and task; nothing is told after it returns.
    func stop() async
    /// iOS woke the app or it came to the front: look now if it isn't connected.
    func look()
    /// New, changed or deleted entries of the log, all or none. nil = this source keeps no log of its own: the hub's.
    /// The log comes back as `treatments`.
    func log(_ entries: [Treatment]) async -> Answer?
}

extension LiveSource {
    func log(_ entries: [Treatment]) async -> Answer? { nil }
}

/// A sensor this iPhone reads itself. Pairing belongs to the source; the screens ask for it through `Logic`.
protocol SensorSource: LiveSource {
    /// It holds the keys of a sensor: whatever became of the scan's sheet, that sensor sends to this iPhone alone.
    var isPaired: Bool { get }
    /// iOS's scan sheet; ends when the sensor is paired, already someone's, or the person closed it.
    func scan() async -> Result<ScanOutcome, Refusal>
    func signInToLibreView(email: String, password: String) async -> Answer
    /// Lets go of the sensor and forgets its keys.
    func forget() async
    /// Has it send its 5-minute values again from that minute of its life on, once nothing else is asked of it (`SourceNews.resent`).
    /// Nothing happens without a connection: it is asked for again.
    func resend(from minute: Int)

    /// It is of another brand (`OwnSensor`).
    var family: OtherSensorFamily? { get }
    /// Reads one of another brand from here on, instead of the one before.
    func pair(_ family: OtherSensorFamily) async -> Answer
    /// The person's answer to `OtherSensor.State.isItYours`.
    func isYours(_ yes: Bool)
}

extension SensorSource {
    // a Libre 3's own
    var family: OtherSensorFamily? { nil }
    func pair(_ family: OtherSensorFamily) async -> Answer { .failure(.noLogic) }
    func isYours(_ yes: Bool) {}
}

/// What shows outside the app: the Live Activity, the widgets, the badge. Alerts ring through the Mac's `AlertNotifying`,
/// which the iPhone fills with notifications and AlarmKit, and which also plans what rings if nothing new comes.
protocol Outside: AnyObject {
    /// Everything that stands now, whole.
    func show(_ facts: OutsideFacts)
}

/// The value and its state for the Lock Screen, the Dynamic Island and the widgets.
nonisolated struct OutsideFacts: Sendable {
    /// Home's card at this moment; without readings there is nothing to show.
    var card: CardData?
    var newest: Reading?
    var why = WhyFacts()
    var alerts = AlertFacts()
    var glucose = GlucoseFacts()
    var look = LookFacts()
    /// The sensor this iPhone reads, for its reminders; nil = none, or another phone has it now.
    var sensor: SensorInfo?
    /// What it reminds of.
    var sensorEnd = SensorEndSettings()
    /// The person's night, minutes after midnight.
    var night = (from: NightSettings().from, to: NightSettings().to)
    /// The set's reminders and what is asked about the pump.
    var pumpCare = PumpToTell.unchanged
    /// This iPhone reads the sensor itself: its alerts ring whether Sukrara is open or not.
    var ownSensor = false
}
