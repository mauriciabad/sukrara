// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// One state of the logic, whole: it replaces what the screens had of it.
nonisolated enum Fact: Sendable {
    case glucose(GlucoseFacts)
    case why(WhyFacts)
    case readings([GraphReading])
    /// Files brought older readings than those told, or took them away: `readings(of:from:to:)` and `oldestReading(of:)`
    /// answer something else now.
    case olderReadings
    case sensor(SensorInfo?)
    /// The pump as the shared code keeps it; `.none` = no pump.
    case pump(PumpState)
    /// Which pump is used, whose it is, and why it doesn't show.
    case pumpUse(PumpFacts)
    case treatments(LogFacts)
    /// The treatments of the Sukrara followed are all here (`FollowerSnapshot.treatmentsRead`): told after them.
    case theirLog(isRead: Bool)
    case alerts(AlertFacts)
    case link(LinkFacts)
    case source(SourceFacts)
    case accounts(AccountFacts)
    case look(LookFacts)
    case sensorEnd(SensorEndSettings)
    case sharing(SharingFacts)
    /// Never told by a build that can't send.
    case libreView(LibreViewFacts)
    /// Every state was told once. Before it the app says *Starting…*, never *No readings*.
    case ready
}

/// Why something asked for wasn't done: the words of docs/67's `failed`.
nonisolated enum Refusal: Error, Equatable, Sendable {
    case notStored, notAllowed, offline, refused, used, expired, notAnInvite, cancelled
    /// An invite nobody has: too old, or cut off.
    case notFound
    /// An invite of another version: this iPhone's Sukrara is updated, or theirs.
    case updateHere, updateThere
    /// Someone is followed already, or was asked.
    case following
    /// The scan: no NFC here, held too short, nothing held to it, another kind of sensor or no sensor, one that has ended,
    /// one that another account or *Libre by Abbott* 1.4 or newer started: both answer the same.
    case noNfc, noAnswer, timedOut, libre2, notASensor, sensorEnded, otherAccount
    /// LibreView: new terms to accept in its app, too many tries, down for maintenance.
    case terms, tooManyTries, maintenance
    /// Allowing somebody whose invite got around: the code isn't the one on their phone.
    case otherCode
    /// This build can't do it yet.
    case noLogic
}

typealias Answer = Result<Void, Refusal>

/// THE seam: what the screens ask of Sukrara's logic. Android's Kotlin fills it later (docs/59 "Whose logic"); today
/// `UnconnectedLogic` does, and `ScriptedLogic` in debug builds. A screen never sees which one it is.
/// Every question gets one answer. A state that changes with it is told first.
protocol Logic: AnyObject {
    /// Starts it. `tell` gets every state once, `ready`, and then each one that changes.
    func start(telling tell: @escaping (Fact) -> Void)

    /// Older readings of `history` (`GlucoseFacts.history`) than those told, with their trends, oldest first: from `from`
    /// on and before `to`. Only asked for once somebody looks that far back; empty = none, or it isn't what shows any more.
    func readings(of history: String, from: Date, to: Date) async -> [GraphReading]
    /// The time of the oldest reading kept of `history`; nil = none, or it isn't what shows any more.
    func oldestReading(of history: String) async -> Date?

    /// Stores `entries` together, all or none: new, changed or deleted ones (`Treatment.u`, `del`). Success = on the disk.
    func log(_ entries: [Treatment]) async -> Answer

    func mute(_ side: AlertSide, minutes: Int) async -> Answer
    func unmute(_ side: AlertSide) async -> Answer
    func repeatLess(_ side: AlertSide) async -> Answer
    func repeatAsUsual(_ side: AlertSide) async -> Answer
    func muteAll(_ mute: MuteAll) async -> Answer
    func unmuteAll() async -> Answer
    func set(alerts: AlertSettings) async -> Answer
    /// The rules that would be in force with `alerts` set: while a followed person's settings apply these are theirs in part.
    func inForce(_ alerts: AlertSettings) -> AlertSettings
    func set(look: LookFacts) async -> Answer
    func set(sensorEnd: SensorEndSettings) async -> Answer

    /// Also asked while a source is in use: that one goes on, with its alerts, until the new one is there.
    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer
    /// Only reads the invite: nobody hears of it.
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal>
    /// The invite of a link that was opened: looked up like any other, it is `LinkFacts.opened` until it is answered.
    func open(invite: String) async -> Answer
    /// The opened invite isn't wanted, found or not yet: `LinkFacts.opened` goes.
    func forgetInvite() async
    /// `whose` = theirs, or your own on your other phone. Success = asked, and `link` said so before. Whoever is followed or
    /// was asked is left for it.
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer
    /// Also takes back a request and forgets one that ended without a yes. Afterwards no source is chosen, unless
    /// another one was in use.
    func stopFollowing() async -> Answer

    /// Opens iOS's scan sheet and pairs the sensor held to it.
    func scanSensor() async -> Result<ScanOutcome, Refusal>
    func signInToLibreView(email: String, password: String) async -> Answer
    /// Lets go of the sensor and forgets its keys: afterwards none is paired, and its readings stay.
    func forgetSensor() async -> Answer
    /// Reads a sensor of another brand from here on, instead of the one before: it is looked for, and home says how it stands.
    func pair(_ family: OtherSensorFamily) async -> Answer
    /// Whether the one that was found (`OtherSensor.State.isItYours`) is worn by this person.
    func isYours(_ yes: Bool)

    /// The accounts and sites glucose comes from (LibreLinkUp, Dexcom Share, Nightscout).
    var accounts: any Accounts { get }
    /// Which pump is used, whose it is, and Medtrum's account.
    var pumps: any Pumps { get }
    /// Your own glucose, for those who follow you.
    var sharing: any Sharing { get }
    /// How the others see you: your followers, and whoever you follow.
    func set(me: Me) async -> Answer
    /// Asking somebody beside this iPhone.
    var nearby: any NearbyFollowing { get }
    /// Your sensor's glucose, for your doctor.
    var libreView: any LibreViewUpload { get }
    /// The history and the settings as files; nil = this logic has none.
    var fileDesk: FileDesk? { get }
    /// What the packages add, one each.
    var doors: Doors { get }
}

extension Logic {
    var libreView: any LibreViewUpload { NoLibreView() }
    var fileDesk: FileDesk? { nil }
    func set(me: Me) async -> Answer { await sharing.set(me: me) }
    var nearby: any NearbyFollowing { NobodyNearby.shared }
    func inForce(_ alerts: AlertSettings) -> AlertSettings { alerts }
    func readings(of history: String, from: Date, to: Date) async -> [GraphReading] { [] }
    func oldestReading(of history: String) async -> Date? { nil }
}

/// What only iOS knows or asks.
protocol Phone: AnyObject {
    func facts() async -> PhoneFacts
    /// The first start was over once: known without asking iOS.
    var isSetUp: Bool { get }
    /// iOS's own questions, in the order the page lists them; answers when the last one is closed.
    func askToAlert(bluetooth: Bool) async
    /// Bluetooth alone; once it was answered iOS asks no more.
    func askForBluetooth() async
    func finishSetUp()
    /// Rings `kind` in some seconds, marked as a test, to hear it with the iPhone locked: with the sound `rules` have for it,
    /// and like an alarm or as a notification.
    func tryAlert(_ kind: AlertKind, isAlarm: Bool, by rules: AlertSettings) async
    /// Takes it back, ringing or not yet.
    func stopTryingAlert()
}

extension Phone {
    func askForBluetooth() async {}
    func tryAlert(_ kind: AlertKind, isAlarm: Bool, by rules: AlertSettings) async {}
    func stopTryingAlert() {}
}

extension Logic {
    // nobody is there to ask
    func pair(_ family: OtherSensorFamily) async -> Answer { .failure(.noLogic) }
    func isYours(_ yes: Bool) {}
}
