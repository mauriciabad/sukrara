// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Foundation
import ServiceManagement
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// Fresh settings per test, in memory: never the app's own domain, and no suite left in ~/Library/Preferences.
func scratchStore() -> InMemorySettingsStore { InMemorySettingsStore() }

/// The settings window's model over a fresh store, following nobody.
func scratchSettings(wearer: WearerSettings? = nil) -> SettingsModel {
    SettingsModel(
        store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil), wearer: wearer, version: "0")
}

/// `sukrara:` links (`AppLink`): the widget's two clicks never reach the follow step as a bad invite.
@Suite struct AppLinkTests {
    @Test func widgetLinksRouteToTheirPlace() {
        // the exact links the widget sets (`.widgetURL`)
        #expect(AppLink(URL(string: SukraraIDs.Link.newTreatment)!) == .newTreatment)
        #expect(AppLink(URL(string: SukraraIDs.Link.panel)!) == .panel)
        #expect(AppLink(URL(string: "sukrara://open/")!) == .panel)
    }

    @Test func everythingElseIsAnInviteForTheFollowStep() {
        let invite = "sukrara:join#AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        #expect(AppLink(URL(string: invite)!) == .invite(invite))
        #expect(AppLink(URL(string: "sukrara://treatment/old")!) == .invite("sukrara://treatment/old"))
    }

    /// #110: a link that launches the app arrives before the windows exist; it waits and opens once launch is done.
    @Test func aLinkThatArrivesDuringLaunchOpensAfterIt() {
        var inbox = LinkInbox()
        let invite = URL(string: "sukrara:join#AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")!
        let add = URL(string: SukraraIDs.Link.newTreatment)!
        #expect(inbox.receive([invite, URL(string: "https://example.com")!]).isEmpty)
        #expect(inbox.receive([add]).isEmpty)
        #expect(inbox.pending == [invite, add])  // only Sukrara's links, in order
        #expect(inbox.launched() == [invite, add])
        #expect(inbox.pending.isEmpty && inbox.launched().isEmpty)  // each opens once
        #expect(inbox.receive([add]) == [add])  // after launch: at once
    }

    /// The web invite link reaches the follow step too; other https links aren't Sukrara's.
    @Test func theWebInviteLinkIsAnInviteAndOtherWebLinksAreIgnored() {
        let web = Wire.inviteBase + String(repeating: "A", count: 32)
        #expect(AppLink(URL(string: web)!) == .invite(web))
        #expect(AppLink(URL(string: "https://sukrara.mauri.app/")!) == nil)
        #expect(AppLink(URL(string: "https://example.com/join#" + String(repeating: "A", count: 32))!) == nil)
        #expect(AppLink(URL(string: "http://sukrara.mauri.app/join#" + String(repeating: "A", count: 32))!) == nil)
        var inbox = LinkInbox()  // and it waits out a launch like a sukrara: link
        #expect(inbox.receive([URL(string: web)!]).isEmpty)
        #expect(inbox.launched() == [URL(string: web)!])
    }

    /// #34: a universal link (the web invite clicked in Safari, Mail, Messages…) goes where a handed-over invite goes,
    /// the follow step's confirmation; nothing else the system might hand over opens anything.
    @Test func aUniversalLinkIsTheWebInviteOnly() {
        let web = URL(string: Wire.inviteBase + String(repeating: "A", count: 32))!
        let browsing = NSUserActivityTypeBrowsingWeb
        #expect(AppLink.universal(type: browsing, url: web) == web)
        #expect(AppLink(web) == .invite(web.absoluteString))
        #expect(AppLink.universal(type: "app.mauri.sukrara.handoff", url: web) == nil)
        #expect(AppLink.universal(type: browsing, url: nil) == nil)
        #expect(AppLink.universal(type: browsing, url: URL(string: "https://sukrara.mauri.app/privacy")) == nil)
        #expect(AppLink.universal(type: browsing, url: URL(string: "https://sukrara.mauri.app/join/")) == nil)
        #expect(AppLink.universal(type: browsing, url: URL(string: "sukrara:join#AAAA")) == nil)
    }

    /// The site's `apple-app-site-association` hands this app exactly the invite page, and the profile build's
    /// entitlement names that site: the three agree with `AppLink`.
    @Test func theSiteAssociationListsTheInvitePageForThisApp() throws {
        struct Association: Decodable {
            struct Links: Decodable {
                struct Detail: Decodable {
                    var appIDs: [String]
                    var components: [[String: String]]
                }
                var details: [Detail]
            }
            var applinks: Links
        }
        let repo = LocalizationTests.macRoot.deletingLastPathComponent().deletingLastPathComponent()
        let data = try Data(contentsOf: repo.appending(path: "website/public/.well-known/apple-app-site-association"))
        let details = try JSONDecoder().decode(Association.self, from: data).applinks.details
        #expect(details.count == 1)
        #expect(details.first?.appIDs == ["\(SukraraIDs.teamID).\(SukraraIDs.appBundleID)"])
        #expect(details.first?.components.map { $0["/"] } == ["/join"])
        #expect(details.first?.components.allSatisfy { $0["#"] == nil && $0["?"] == nil } == true)  // any invite
        #expect(AppLink(URL(string: "https://\(AppLink.inviteHost)/join#AAAA")!) != nil)
        #expect(SukraraIDs.associatedDomain == "applinks:\(AppLink.inviteHost)")
        let entitlements = try String(
            contentsOf: LocalizationTests.macRoot.appending(path: "Bundle/app-profile.entitlements.in"), encoding: .utf8
        )
        #expect(entitlements.contains("<string>\(SukraraIDs.associatedDomain)</string>"))
        #expect(entitlements.contains("<string>@TEAM@.\(SukraraIDs.appBundleID)</string>"))  // the keychain group
    }
}

/// Open at login over a fake `SMAppService` (never the real login items).
@Suite struct LoginItemTests {
    final class FakeLogin: LoginService {
        var status: SMAppService.Status = .notRegistered
        var next: SMAppService.Status = .enabled
        var fail = false
        var calls: [String] = []
        struct Refused: Error {}
        func register() throws {
            calls.append("register")
            if fail { throw Refused() }
            status = next
        }
        func unregister() throws {
            calls.append("unregister")
            status = .notRegistered
        }
    }

    @Test func onOffAndApprovalFollowTheService() {
        let fake = FakeLogin()
        let item = LoginItem(service: fake)
        #expect(item.status == .off)
        item.set(true)
        #expect(item.status == .on && fake.calls == ["register"])
        item.set(false)
        #expect(item.status == .off && fake.calls == ["register", "unregister"])
        fake.next = .requiresApproval
        item.set(true)
        #expect(item.status == .needsApproval)
    }

    @Test func aRefusedRegistrationSaysWhyAndTheSwitchShowsTheRealState() {
        let fake = FakeLogin()
        fake.fail = true
        let item = LoginItem(service: fake)
        item.set(true)
        #expect(item.status == .off && item.lastError != nil && item.offersLoginItems)
        item.refresh()  // becoming active: the reason stays on screen
        #expect(item.lastError != nil)
        fake.fail = false
        item.set(true)
        #expect(item.status == .on && item.lastError == nil && !item.offersLoginItems)
    }

    @Test func aRefusedUnregisterKeepsTheSwitchOn() {
        final class StuckOn: LoginService {
            var status: SMAppService.Status = .enabled
            struct Refused: Error {}
            func register() throws {}
            func unregister() throws { throw Refused() }
        }
        let item = LoginItem(service: StuckOn())
        item.set(false)
        #expect(item.status == .on && item.status.isOn && item.lastError != nil)
    }

    @Test func aThrowWhileMacOSStillAsksForApprovalIsNoFailure() {
        final class ThrowsButRegisters: LoginService {
            var status: SMAppService.Status = .notRegistered
            struct OperationNotPermitted: Error {}
            func register() throws {
                status = .requiresApproval
                throw OperationNotPermitted()
            }
            func unregister() throws {}
        }
        let item = LoginItem(service: ThrowsButRegisters())
        item.set(true)
        #expect(item.status == .needsApproval && item.lastError == nil && item.offersLoginItems)
    }

    @Test func notFoundIsOffAndARegistrationThatDoesntTakeSaysSo() {
        let fake = FakeLogin()
        fake.status = .notFound
        let item = LoginItem(service: fake)
        #expect(item.status == .off && item.lastError == nil)
        fake.next = .notFound  // register returned, but macOS still has no login item
        item.set(true)
        #expect(item.status == .off && item.lastError != nil)
    }

    /// #108: setup's Open at login step is done only once macOS has the login item on.
    @Test func theSetupStepCompletesOnlyWhenTheLoginItemIsOn() {
        let fake = FakeLogin()
        fake.fail = true
        let model = SetupModel(settings: scratchSettings())
        model.loginItem = LoginItem(service: fake)
        model.flow.open(.openAtLogin)
        model.openAtLogin()  // refused: the step stays, with the reason
        #expect(model.flow.current == .openAtLogin && model.flow.states[.openAtLogin] == nil)
        #expect(model.loginItem?.lastError != nil && model.loginItem?.offersLoginItems == true)
        fake.fail = false
        fake.next = .requiresApproval
        model.openAtLogin()  // waiting for approval: still not done
        #expect(model.flow.current == .openAtLogin && model.flow.states[.openAtLogin] == nil)
        #expect(model.loginItem?.status == .needsApproval)
        fake.status = .enabled  // allowed in System Settings › Login Items
        model.openAtLogin()
        #expect(model.flow.states[.openAtLogin] == .done && model.flow.current == nil)
        #expect(fake.calls == ["register", "register"])  // found on: not registered again
    }

    /// The Mac doesn't ask whose glucose: the source step stores the source alone, and neither of the source's two
    /// steps can be skipped (finding 19: Skip jumped to a list without another Sukrara).
    @Test func theSourceStepStoresTheSourceAlone() {
        let model = SetupModel(settings: scratchSettings())
        model.flow.open(.source)
        model.pickedKind = .lanJuggluco
        model.chooseSource()
        #expect(model.settings.source.stored == SourceSpec(kind: .lanJuggluco))
        #expect(!SetupFlow.Step.allCases.map(\.rawValue).contains("person"))
    }

    @Test func withoutALoginItemTheSetupStepDoesNothing() {
        let model = SetupModel(settings: scratchSettings())
        model.flow.open(.openAtLogin)
        model.openAtLogin()
        #expect(model.flow.current == .openAtLogin && model.flow.states[.openAtLogin] == nil)
    }

    @Test func everyStateBeyondOnAndOffHasALine() {
        #expect(OpenAtLoginRows.note(.on, error: nil) == nil && OpenAtLoginRows.note(.off, error: nil) == nil)
        #expect(OpenAtLoginRows.note(.needsApproval, error: nil) != nil)
        let refused = OpenAtLoginRows.note(.on, error: "Operation not permitted")
        #expect(refused?.contains("Operation not permitted") == true)
    }
}

/// The panel's Add Treatment… row: available only while following with the wearer's permission, else one of four
/// named reasons that say what would change it.
@Suite struct AddTreatmentAvailabilityTests {
    @Test func dimmedWithItsNamedReasonUnlessAllowed() {
        #expect(AddTreatmentAvailability(link: .following(wearer: "Ana", canWrite: true)) == .available)
        #expect(AddTreatmentAvailability(link: .following(wearer: "Ana", canWrite: true)).reason == nil)
        let notWriter = AddTreatmentAvailability(link: .following(wearer: "Ana", canWrite: false))
        #expect(notWriter == .notWriter(wearer: "Ana") && notWriter.reason?.hasPrefix("Ana hasn't") == true)
        let waiting = AddTreatmentAvailability(link: .requested(code: "1234", wearer: "Ana", pairing: nil))
        #expect(waiting.reason == "Waiting for Ana to approve this Mac")
        #expect(AddTreatmentAvailability(link: .revoked) == .revoked)
        #expect(AddTreatmentAvailability(link: .declined) == .ended)
        #expect(AddTreatmentAvailability(link: .inviteUsed) == .ended)
        #expect(AddTreatmentAvailability(link: .notFollowing) == .notFollowing)
        let reasons = [
            AddTreatmentAvailability.waiting(wearer: nil), .notWriter(wearer: nil), .revoked, .ended, .notFollowing,
        ].compactMap(\.reason)
        #expect(Set(reasons).count == 5, "each state names its own reason")
    }

    /// The card's pill: Eat carbs / Take insulin open Add Treatment on their field where this Mac may log; a mute
    /// pill opens its ways out.
    @Test func pillActions() {
        #expect(PillAction.of(.needed(.low), canAdd: true) == .treat(.carbs))
        #expect(PillAction.of(.needed(.high), canAdd: true) == .treat(.rapid))
        #expect(PillAction.of(.needed(.low), canAdd: false) == .none)
        #expect(PillAction.of(.paused(.high, until: 100), canAdd: false) == .quiet(.high))
        let mark = GraphMark(t: 0, k: "carbs", a: 20)
        #expect(PillAction.of(.taken(.low, treatment: mark, until: 100), canAdd: true) == .quiet(.low))
        #expect(PillAction.of(.muted(until: AlertStatus.never), canAdd: true) == .muteAll)
        #expect(PillAction.of(.none, canAdd: true) == .none)
        // Mute all on while out of range: the pill's way out is Mute all's
        #expect(PillAction.of(.paused(.low, until: 100), canAdd: true, muteAll: true) == .muteAll)
    }
}

/// Add Treatment's *When?* chip, quiet line and the Treatments window's days.
@Suite struct AddTreatmentFormTests {
    let now = Date(timeIntervalSince1970: 1_800_000_000)

    @Test func theTimeButtonsWords() {
        let n = Int64(now.timeIntervalSince1970)
        func label(_ ago: Int64) -> String { WhenButton.label(.init(own: n - ago), now: now) }
        #expect(WhenButton.label(.init(), now: now) == "Now")
        #expect(WhenButton.label(.init(.ago(15)), now: now) == "15 min ago")
        // any time in the last hour counts too
        #expect(label(20 * 60) == "20 min ago" && label(59 * 60 + 59) == "59 min ago")
        let cur = Calendar.current
        func daysAgo(_ d: Int) -> Date { cur.date(byAdding: .day, value: -d, to: now)! }
        func label(daysAgo d: Int) -> String { label(n - Int64(daysAgo(d).timeIntervalSince1970)) }
        #expect(label(30).hasPrefix("Today ") && label(daysAgo: 1).hasPrefix("Yesterday "))
        // an older day by its name, with the year when it is another
        let day = daysAgo(5).formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))
        #expect(label(daysAgo: 5) == day + " " + Clock.time(daysAgo(5)))
        #expect(label(daysAgo: 400).contains("\(cur.component(.year, from: daysAgo(400)))"))
        // later than now keeps its words
        let tomorrow = TreatmentForm.When(.at(TreatmentForm.Day(now).adding(1), minute: 600))
        #expect(
            WhenButton.label(tomorrow, now: now).hasSuffix(
                Clock.time(
                    cur.date(
                        bySettingHour: 10, minute: 0, second: 0, of: now)!)))
    }

    @Test func quietLineSaysWhatTheEntriesQuiet() {
        let n = Int64(now.timeIntervalSince1970)
        let s = AlertSettings()
        #expect(
            TreatmentQuietNote.of(rapid: true, carbs: true, at: n, now: n, settings: s, mirroring: false)
                == "Highs quiet for 1 h · lows quiet for 15 min")
        #expect(
            TreatmentQuietNote.of(rapid: false, carbs: true, at: n - 600, now: n, settings: s, mirroring: false)
                == "Lows quiet for 5 min")
        #expect(TreatmentQuietNote.of(rapid: true, carbs: false, at: n, now: n, settings: s, mirroring: true) == nil)
        #expect(
            TreatmentQuietNote.of(rapid: false, carbs: true, at: n - 3600, now: n, settings: s, mirroring: false)
                == nil)
        var off = s
        off.on = false
        #expect(TreatmentQuietNote.of(rapid: true, carbs: true, at: n, now: n, settings: off, mirroring: false) == nil)
    }

    @Test func treatmentsWindowShows31DaysByDay() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let n = Int64(now.timeIntervalSince1970)
        let agos: [Int64] = [0, 1, 3600, 86400 + 60, 30 * 86400, 32 * 86400]
        var rows: [TreatmentsModel.Row] = []
        for (i, ago) in agos.enumerated() {
            let t = Treatment(id: "\(i)", k: .carbs, a: 10, t: n - ago, u: 1, o: .phone)
            rows.append(TreatmentsModel.Row(treatment: t, delivery: nil))
        }
        let days = TreatmentsModel.byDay(rows.reversed(), now: now, calendar: cal)
        let ids: [String] = days.flatMap { $0.rows.map { $0.id } }
        #expect(ids == ["0", "1", "2", "3", "4"], "newest first, nothing older than 31 days")
        #expect(Set(days.map { $0.day }).count == days.count)
    }

    /// The pump's piles and automatic runs sit between her entries by time (docs/50 "Treatments"; Android's
    /// `TreatmentListTest` the same), and a pump bolus reads as the pump says it.
    @Test func treatmentsWindowAddsThePumpsRows() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let n = Int64(now.timeIntervalSince1970)
        let meal = Treatment(id: "meal", k: .rapid, a: 2.1, t: n - 100 * 60, u: 1, o: .phone)
        var pump = PumpState()
        pump.doses = [-130, -110, -90, -80].map { AutoDose(t: n + Int64($0) * 60, units: 0.5, bolus: true) }
        pump.boluses = [
            PumpBolusDetail(record: "u", t: n - 3600, delivered: 1.5, programmed: 1.5, unconfirmed: true),
            PumpBolusDetail(
                record: "b", t: meal.t, treatment: "meal", delivered: 2.1, programmed: 4, ended: .cancelled),
        ]
        let days = TreatmentsModel.byDay(
            [TreatmentsModel.Row(treatment: meal, delivery: nil)], pump: pump, now: now, calendar: cal)
        let ids = days.flatMap { $0.rows.map(\.id) }
        #expect(ids == ["pile-u", "run-\(n - 90 * 60)", "meal", "run-\(n - 130 * 60)"])
        let bolus = TreatmentsModel.bolus(meal, pump)
        #expect(bolus == BolusText(.short, 2.1, of: 4))
        #expect(TreatmentsView.title(meal, bolus: bolus, mine: []) == "2.1 of 4u rapid insulin")
    }
}

private extension DateComponents {
    func second(_ d: Date, _ cal: Calendar) -> Int { cal.component(.second, from: d) }
}

@Suite struct SetupFlowTests {
    @Test func walksEveryStepInOrder() {
        var f = SetupFlow()
        #expect(f.isFirstRun && f.current == .welcome)
        for step in SetupFlow.Step.allCases {
            #expect(f.current == step)
            f.complete(step)
        }
        #expect(f.current == nil && f.isComplete && !f.needsFinishing)
    }

    /// docs/44: a Mac that finished setup before the phone question and Source existed has them left:
    /// Finish Setup… asks them, first.
    @Test func aMacFromBeforeTheQuestionIsAskedItOnce() {
        var f = SetupFlow(states: [
            .welcome: .done, .follow: .done, .alerts: .done, .notifications: .done, .openAtLogin: .done,
        ])
        #expect(f.needsFinishing && f.unfinished == [.phone, .source])
        f.reopen()
        #expect(f.current == .phone)
        f.complete(.phone)
        #expect(f.current == .source)
        f.complete(.source)
        #expect(f.isComplete)
    }

    @Test func skippingLeavesFinishSetup() {
        var f = SetupFlow()
        f.complete(.welcome)
        f.complete(.phone)
        f.complete(.source)
        f.skip(.follow)
        #expect(f.current == .alerts)
        f.complete(.alerts)
        f.skip(.notifications)
        f.complete(.openAtLogin)
        #expect(f.current == nil && f.needsFinishing)
        #expect(f.unfinished == [.follow, .notifications])
        f.resume()
        #expect(f.current == .follow)
        f.complete(.follow)
        #expect(f.current == .notifications)
        f.complete(.notifications)
        #expect(f.isComplete && !f.needsFinishing)
    }

    /// #175: closing the window half-way and choosing Finish Setup… resumes exactly there, never at an earlier skipped
    /// step; after a relaunch at the first step not reached; once the walk is over at the first unfinished step.
    @Test func finishSetupReopensWhereTheWalkWasLeft() {
        var f = SetupFlow()
        f.complete(.welcome)
        f.complete(.phone)
        f.complete(.source)
        f.skip(.follow)
        f.reopen()
        #expect(f.current == .alerts)
        // Back to a step, window closed: the same step
        f.back()
        f.reopen()
        #expect(f.current == .follow)
        var relaunched = SetupFlow(states: f.states)
        relaunched.reopen()
        #expect(relaunched.current == .alerts)
        relaunched.complete(.alerts)
        relaunched.complete(.notifications)
        relaunched.complete(.openAtLogin)
        #expect(relaunched.current == nil && relaunched.needsFinishing)
        relaunched.reopen()
        #expect(relaunched.current == .follow)
        // the first run keeps its welcome page
        var first = SetupFlow()
        first.reopen()
        #expect(first.current == .welcome)
    }

    @Test func skipNeverUndoesADoneStep() {
        var f = SetupFlow(states: [.welcome: .done, .follow: .done])
        f.open(.follow)
        f.skip(.follow)
        #expect(f.states[.follow] == .done)
    }

    @Test func backGoesToThePreviousStep() {
        var f = SetupFlow()
        f.complete(.welcome)
        f.back()
        #expect(f.current == .welcome)
    }

    /// The setup window slides a step in from the side it came from: Back from the leading edge, any other move from
    /// the trailing one; Reduce Motion only fades.
    @Test func backSlidesFromTheLeadingEdgeEverythingElseFromTheTrailing() {
        var f = SetupFlow()
        f.complete(.welcome)
        #expect(!f.wentBack)
        f.back()
        #expect(f.wentBack)
        f.complete(.welcome)
        #expect(!f.wentBack)
        f.back()
        f.open(.alerts)
        #expect(!f.wentBack)
        #expect(SetupView.stepSlide > 0)
    }

    /// The owner, 2026-11-18: picking a big choice card played the pick on both cards. Only the card being picked
    /// springs; the one left eases back without bounce; Reduce Motion animates neither.
    @Test func onlyTheCardBeingPickedSprings() {
        #expect(ChoiceCardMotion.animation(picked: true, reduceMotion: false) == .spring(duration: 0.35, bounce: 0.25))
        #expect(ChoiceCardMotion.animation(picked: false, reduceMotion: false) == .easeOut(duration: 0.15))
        #expect(ChoiceCardMotion.animation(picked: true, reduceMotion: true) == nil)
        #expect(ChoiceCardMotion.animation(picked: false, reduceMotion: true) == nil)
    }

    /// *Do you use an insulin pump?*: before the source, which it decides; an install that answered a later step (a followed
    /// phone brings its own pump) isn't sent back for it, nor told it's unfinished.
    @Test func thePumpQuestionComesBeforeTheSourceAndNeverBackwards() {
        #expect(SetupFlow.steps.firstIndex(of: .pump) == SetupFlow.steps.firstIndex(of: .source)! - 1)
        var f = SetupFlow(states: [.welcome: .done, .phone: .done])
        #expect(f.current == .pump)
        let before = SetupFlow(states: [
            .welcome: .done, .phone: .done, .source: .done, .follow: .done, .alerts: .done, .notifications: .done,
            .openAtLogin: .done,
        ])
        #expect(before.isComplete && before.current == nil)
        f.skip(.pump)
        #expect(f.current == .source && f.unfinished.contains(.pump))
    }

    @Test func persistsUnderTheSchemaKey() {
        let store = scratchStore()
        var f = SetupFlow(store: store)
        #expect(f.isFirstRun)
        f.complete(.welcome)
        f.complete(.phone)
        f.complete(.source)
        f.skip(.follow)
        f.save(to: store)
        let again = SetupFlow(store: store)
        #expect(again.states == f.states && again.current == .alerts)
        #expect(SettingsSpec.Keys.setupSteps == MacSettings.setupSteps.key)
    }
}

/// #107: setup's alert step has Android's rows (the five levels and no data), each changeable; nothing is stored
/// before Use these, and a changed level applies (this Mac's own rules) even while the wearer's are mirrored.
@Suite struct SetupAlertStepTests {
    static let marta = WearerSettings(
        json: #"{"alerts":{"alerts":{"low":{"on":true,"mgdl":72},"high":{"on":true,"mgdl":200}}}}"#, wearer: "Marta")

    @Test func theRowsAreTheFiveLevelsAndNoDataInUse() {
        let m = SetupModel(settings: scratchSettings(wearer: Self.marta))
        #expect(SetupModel.reviewedKinds == [.veryLow, .low, .high, .veryHigh, .extremelyHigh, .noData])
        #expect(SetupModel.reviewedKinds.map(m.threshold) == [55, 72, 200, 250, 300, 20])
        #expect(m.levelsMirrored && m.thresholdsInOrder)
    }

    @Test func noDataIsThisMacsOwnAndTheWearersLevelsStay() {
        let settings = scratchSettings(wearer: Self.marta)
        let m = SetupModel(settings: settings)
        m.flow.open(.alerts)
        m.setThreshold(30, .noData)
        #expect(m.threshold(.noData) == 30 && settings.alerts.settings[.noData].threshold == 20)  // not stored yet
        m.confirmThresholds()
        #expect(settings.alerts.settings[.noData].threshold == 30)
        #expect(settings.settingsFrom == .wearer && settings.shownAlerts[.low].threshold == 72)
        #expect(m.flow.states[.alerts] == .done && m.editedThresholds.isEmpty)
    }

    @Test func aChangedLevelBecomesThisMacsOwnStartingFromTheWearers() {
        let settings = scratchSettings(wearer: Self.marta)
        let m = SetupModel(settings: settings)
        m.flow.open(.alerts)
        m.setThreshold(80, .low)
        m.confirmThresholds()
        #expect(settings.settingsFrom == .custom && !m.levelsMirrored)
        #expect(settings.shownAlerts[.low].threshold == 80 && settings.shownAlerts[.high].threshold == 200)
        #expect(m.flow.states[.alerts] == .done)
    }

    @Test func levelsOutOfOrderWait() {
        let settings = scratchSettings()
        let m = SetupModel(settings: settings)
        m.flow.open(.alerts)
        m.setThreshold(65, .veryLow)
        m.setThreshold(60, .low)  // below very low: both are values each input offers
        #expect(!m.thresholdsInOrder)
        m.confirmThresholds()
        #expect(m.flow.states[.alerts] == nil && m.flow.current == .alerts && settings.settingsFrom == .wearer)
        m.setThreshold(70, .low)
        #expect(m.thresholdsInOrder)
    }

    @Test func useTheseWithoutAChangeStoresNothing() {
        let settings = scratchSettings()
        let m = SetupModel(settings: settings)
        m.flow.open(.alerts)
        m.setThreshold(70, .low)  // the value in use: no change
        m.confirmThresholds()
        #expect(m.flow.states[.alerts] == .done && settings.settingsFrom == .wearer)
        #expect(settings.store.value(MacSettings.alerts).isEmpty)
    }
}

final class RecordingSender: TreatmentActions {
    var sent: [Treatment] = []
    var accept = true
    func send(_ treatment: Treatment) async -> Bool {
        sent.append(treatment)
        return accept
    }
}

@Suite struct TreatmentsUndoTests {
    static let mine = Treatment(id: "a", k: .rapid, a: 4, t: 1000, u: 1, o: .mac)
    static let phones = Treatment(id: "b", k: .carbs, a: 30, t: 900, u: 1, o: .phone)

    @Test func deleteSendsATombstoneAndUndoBringsItBack() async {
        var clock = Date(timeIntervalSince1970: 2000)
        let sender = RecordingSender()
        let m = TreatmentsModel(
            rows: [.init(treatment: Self.mine, delivery: .accepted)], canWrite: true, actions: sender, now: { clock })
        await m.delete(m.rows[0])
        #expect(m.rows.isEmpty && m.undoAvailable)
        #expect(sender.sent.last?.del == true)
        clock += 5
        await m.undoLast()
        #expect(m.rows.map(\.id) == ["a"] && m.rows[0].delivery == .sending)
        #expect(sender.sent.last?.del == false)
        #expect(sender.sent.last!.u > sender.sent.first!.u)
    }

    /// #315: a set change that can't be stored is never listed as logged, corrected or deleted; saved again, it is.
    @Test func aSetChangeIsLoggedOnlyOnceItIsStored() async {
        let sender = RecordingSender()
        let m = TreatmentsModel(
            rows: [], canWrite: true, actions: sender, now: { Date(timeIntervalSince1970: 2000) })
        let change = Treatment(id: "s", k: .site, a: 0, t: 1000, u: 1, o: .mac, st: "minimed-quick-set", sd: 3)
        sender.accept = false
        #expect(await !m.log(change))
        #expect(m.rows.isEmpty)
        sender.accept = true
        #expect(await m.log(change))
        #expect(m.rows.map(\.id) == ["s"] && m.rows[0].delivery == .sending)
        // corrected: the stored one stays as it is until the new version is in the log
        var corrected = change
        corrected.st = "minimed-extended"
        corrected.sd = 7
        sender.accept = false
        #expect(await !m.log(corrected, correcting: m.rows[0]))
        #expect(m.rows.map(\.treatment.st) == ["minimed-quick-set"] && !m.undoAvailable)
        #expect(await !m.delete(m.rows[0]))
        #expect(m.rows.map(\.id) == ["s"])
        sender.accept = true
        #expect(await m.log(corrected, correcting: m.rows[0]))
        #expect(m.rows.map(\.treatment.st) == ["minimed-extended"] && m.undoAvailable)
        #expect(m.rows[0].treatment.u > change.u)
    }

    /// #337: Return and ⌫ in the list act only on an entry this Mac wrote, never on the pump's or another person's; after a
    /// delete the line under it is picked, over it after the last.
    @Test func theKeysActOnlyOnThisMacsEntries() {
        let mine = Treatment(id: "c", k: .carbs, a: 20, t: 800, u: 1, o: .mac)
        let m = TreatmentsModel(
            rows: [
                .init(treatment: Self.mine, delivery: .accepted), .init(treatment: Self.phones),
                .init(treatment: mine, delivery: .accepted),
            ], canWrite: true, actions: nil)
        #expect(m.changeable("a")?.id == "a" && m.changeable("b") == nil && m.changeable(nil) == nil)
        #expect(m.changeable("pile-1") == nil && m.ofPump("pile-1") && !m.ofPump("b"))
        m.fromPump = ["a"]
        #expect(m.changeable("a") == nil && m.ofPump("a"))
        let days = TreatmentsModel.byDay(m.rows, now: Date(timeIntervalSince1970: 2000))
        #expect(TreatmentsModel.neighbour(of: "a", in: days) == "b")
        #expect(TreatmentsModel.neighbour(of: "c", in: days) == "b")
        #expect(TreatmentsModel.neighbour(of: "x", in: days) == nil)
    }

    @Test func undoEndsAfterTenSeconds() async {
        var clock = Date(timeIntervalSince1970: 2000)
        let sender = RecordingSender()  // the model holds its actions weakly
        let m = TreatmentsModel(
            rows: [.init(treatment: Self.mine, delivery: .accepted)], canWrite: true, actions: sender,
            now: { clock })
        await m.delete(m.rows[0])
        #expect(m.rows.isEmpty)
        clock += TreatmentsModel.undoSeconds + 0.1
        #expect(!m.undoAvailable)
        await m.undoLast()
        #expect(m.rows.isEmpty)
    }

    @Test func editSendsANewerVersionAndUndoTakesItBack() async {
        var clock = Date(timeIntervalSince1970: 2000)
        let sender = RecordingSender()
        let m = TreatmentsModel(
            rows: [.init(treatment: Self.mine, delivery: .accepted)], canWrite: true, actions: sender, now: { clock })
        await m.edit(m.rows[0], amount: 5.5, note: "", at: 1100)
        #expect(m.rows.map(\.treatment.a) == [5.5] && m.rows[0].treatment.t == 1100 && m.rows[0].delivery == .sending)
        #expect(sender.sent.last?.id == "a" && sender.sent.last?.a == 5.5 && sender.sent.last!.u > Self.mine.u)
        #expect(m.undo?.kind == .changed && m.undo?.shown.a == 5.5)
        clock += 3
        await m.undoLast()
        #expect(m.rows[0].treatment.a == 4 && m.rows[0].treatment.t == 1000 && !m.undoAvailable)
        #expect(sender.sent.count == 2 && sender.sent[1].u > sender.sent[0].u && !sender.sent[1].del)
    }

    /// #324: an edit or an Undo this Mac can't store (a full disk) changes nothing in the list, never says *Changed*, and
    /// can be tried again; the log's next word (`sync`) finds the same entry.
    @Test func anEditOrUndoThatCantBeStoredChangesNothing() async {
        let sender = RecordingSender()
        let m = TreatmentsModel(
            rows: [.init(treatment: Self.mine, delivery: .accepted)], canWrite: true, actions: sender,
            now: { Date(timeIntervalSince1970: 2000) })
        sender.accept = false
        #expect(await !m.edit(m.rows[0], amount: 5.5, note: "", at: 1100))
        #expect(m.rows == [.init(treatment: Self.mine, delivery: .accepted)] && m.undo == nil)
        sender.accept = true
        #expect(await m.edit(m.rows[0], amount: 5.5, note: "", at: 1100))
        #expect(m.rows.map(\.treatment.a) == [5.5] && m.undo?.kind == .changed)
        sender.accept = false
        #expect(await !m.undoLast())
        #expect(m.rows.map(\.treatment.a) == [5.5] && m.undoAvailable)
        sender.accept = true
        #expect(await m.undoLast())
        #expect(m.rows.map(\.treatment.a) == [4] && !m.undoAvailable)
    }

    @Test func anEditWithoutAChangeSendsNothing() async {
        let sender = RecordingSender()
        let m = TreatmentsModel(rows: [.init(treatment: Self.mine, delivery: .sent)], canWrite: true, actions: sender)
        await m.edit(m.rows[0], amount: 4, note: "", at: 1000)
        #expect(sender.sent.isEmpty && m.undo == nil)
    }

    @Test func aChangedEntryStaysListedWhileItsUndoIsOffered() async {
        let sender = RecordingSender()
        let m = TreatmentsModel(rows: [.init(treatment: Self.mine, delivery: .sent)], canWrite: true, actions: sender)
        await m.edit(m.rows[0], amount: 6, note: "", at: 1000)
        var echoed = Self.mine
        echoed.a = 6
        echoed.o = .follower
        m.sync([echoed], deliveries: ["a": .accepted], canWrite: true)
        #expect(m.rows.map(\.treatment.a) == [6] && m.rows[0].delivery == .accepted)
    }

    /// The runtime keeps this Mac's entries as `o: follower` (how every writer sends them): they stay this Mac's to
    /// edit and delete by their delivery state; another follower's entry never is.
    @Test func ownEntriesStayChangeableInTheRuntimesCopy() {
        let m = TreatmentsModel(rows: [], canWrite: true, actions: nil)
        var own = Self.mine
        own.o = .follower
        let other = Treatment(id: "c", k: .carbs, a: 20, t: 950, u: 1, o: .follower)
        m.sync([own, other, Self.phones], deliveries: ["a": .accepted], canWrite: true)
        #expect(m.rows.map { m.canChange($0) } == [true, false, false])
        #expect(TreatmentsView.loggedBy(own, mine: true) == "Logged on this Mac")
        #expect(TreatmentsView.loggedBy(Self.phones, wearer: "Ana") == "Logged on Ana's phone")
        m.sync([own], deliveries: ["a": .accepted], canWrite: false)
        #expect(!m.canChange(m.rows[0]))
    }

    @Test func theEditSheetParsesLikeAddTreatment() {
        #expect(EditTreatmentView.text(of: Self.mine) == "4")
        #expect(EditTreatmentView.edited(Self.mine, text: "4,5")! == (4.5, ""))
        #expect(EditTreatmentView.edited(Self.mine, text: "150") == nil)
        #expect(EditTreatmentView.edited(Self.phones, text: "30.4")! == (30, ""))
        let note = Treatment(id: "n", k: .note, a: 0, t: 1000, n: "Walk", u: 1, o: .mac)
        #expect(EditTreatmentView.edited(note, text: "  Run ")! == (0, "Run"))
        #expect(EditTreatmentView.edited(note, text: " ") == nil)
    }

    @Test func thePhonesEntriesCantBeChanged() async {
        let sender = RecordingSender()
        let m = TreatmentsModel(rows: [.init(treatment: Self.phones, delivery: nil)], canWrite: true, actions: sender)
        #expect(!m.canChange(m.rows[0]))
        await m.delete(m.rows[0])
        #expect(m.rows.count == 1 && sender.sent.isEmpty)
    }

    @Test func refusedSendShowsFailedAndRetrySendsAgain() async {
        let sender = RecordingSender()
        sender.accept = false
        let m = TreatmentsModel(rows: [], canWrite: true, actions: sender)
        await m.add([Self.mine])
        #expect(m.rows[0].delivery == .failed)
        sender.accept = true
        await m.retry(m.rows[0])
        #expect(m.rows[0].delivery == .sending && sender.sent.count == 2)
    }
}

/// The Treatments window's rows (#207): the glucose then, and the delivery shown only while it says something.
@Suite struct TreatmentRowTests {
    static func at(_ s: TimeInterval) -> Date { Date(timeIntervalSince1970: s) }
    static let readings = [
        Reading(t: at(1000), mgdl: 100), Reading(t: at(1300), mgdl: 120), Reading(t: at(1600), mgdl: 140),
    ]

    @Test func glucoseThenIsTheNearestReadingWithinFiveMinutes() {
        let pick = { TreatmentsModel.glucoseThen(Self.readings, at: Self.at($0))?.mgdl }
        #expect(pick(1290) == 120 && pick(1000) == 100 && pick(1500) == 140)
        // a tie: the earlier reading
        #expect(pick(1150) == 100 && pick(1450) == 120)
        // before the first and after the last, up to 5 min away
        #expect(pick(700) == 100 && pick(1900) == 140)
        #expect(pick(699) == nil && pick(1901) == nil)
        #expect(TreatmentsModel.glucoseThen([], at: Self.at(1000)) == nil)
    }

    @Test func aRowsGlucoseThenComesFromTheModelsReadings() {
        let m = TreatmentsModel(
            rows: [.init(treatment: TreatmentsUndoTests.mine, delivery: nil)], canWrite: false, actions: nil)
        #expect(m.glucoseThen(m.rows[0]) == nil)
        m.readings = { Self.readings }
        #expect(m.glucoseThen(m.rows[0])?.mgdl == 100)
    }

    @Test func deliveryShowsOnlyWhenItSaysSomething() {
        let now = Self.at(5000)
        #expect(TreatmentsModel.shown(.sending, acceptedUntil: nil, now: now) == .sending)
        #expect(TreatmentsModel.shown(.failed, acceptedUntil: nil, now: now) == .failed)
        #expect(TreatmentsModel.shown(.sent, acceptedUntil: nil, now: now) == nil)
        #expect(TreatmentsModel.shown(.accepted, acceptedUntil: nil, now: now) == nil)
        #expect(TreatmentsModel.shown(.accepted, acceptedUntil: Self.at(5001), now: now) == .accepted)
        #expect(TreatmentsModel.shown(.accepted, acceptedUntil: now, now: now) == nil)
        #expect(TreatmentsModel.shown(nil, acceptedUntil: Self.at(5001), now: now) == nil)
    }

    @Test func anEntryAcceptedWhileWatchedShowsItsCheckForThreeSeconds() async {
        var clock = Self.at(2000)
        let sender = RecordingSender()
        let m = TreatmentsModel(rows: [], canWrite: true, actions: sender, now: { clock })
        await m.add([TreatmentsUndoTests.mine])
        #expect(m.shown(m.rows[0]) == .sending)
        m.set("a", .sent)
        #expect(m.shown(m.rows[0]) == nil)
        m.sync([TreatmentsUndoTests.mine], deliveries: ["a": .accepted], canWrite: true)
        #expect(m.shown(m.rows[0]) == .accepted)
        clock += TreatmentsModel.acceptedSeconds - 0.1
        #expect(m.shown(m.rows[0]) == .accepted)
        clock += 0.2
        #expect(m.shown(m.rows[0]) == nil)
        // the window's fade-out clears it; a later sync of the same state shows nothing again
        m.acceptedShown("a")
        m.sync([TreatmentsUndoTests.mine], deliveries: ["a": .accepted], canWrite: true)
        #expect(m.shown(m.rows[0]) == nil && m.justAccepted.isEmpty)
    }

    @Test func entriesAlreadyAcceptedWhenTheyFirstArriveShowNoCheck() {
        let m = TreatmentsModel(rows: [], canWrite: true, actions: nil)
        m.sync([TreatmentsUndoTests.mine], deliveries: ["a": .accepted], canWrite: true)
        #expect(m.shown(m.rows[0]) == nil)
        m.set("a", .accepted)
        #expect(m.shown(m.rows[0]) == nil)
    }
}

@Suite struct QRImportTests {
    /// The short invite link of contracts/protocol/identity/vectors.json.
    static let link: String = {
        let root =
            try! JSONSerialization.jsonObject(
                with: Data(contentsOf: Contracts.url("protocol/identity/vectors.json"))) as! [String: Any]
        return (root["invite"] as! [String: String])["short_link"]!
    }()

    @Test func readsTheInviteFromAQRImage() {
        let img = QRImport.image(of: Self.link)!
        #expect(QRImport.inviteText(in: img) == Self.link)
    }

    @Test func aQRCodeThatIsNoInviteIsRefusedWithTheExactText() async {
        #expect(QRImport.inviteText(in: QRImport.image(of: "https://example.com")!) == nil)
        let m = FollowModel(status: .notFollowing, actions: nil, macName: "Mac")
        await m.lookUp(qrText: nil)
        #expect(m.failure?.message == "No Sukrara invite QR code found in that image.")
    }

    @Test func pastedTextThatIsNoLinkNeverReachesTheRelays() async {
        final class Never: FollowActions {
            var calls = 0
            var joined = 0
            var names: [String] = []
            func lookUp(link: String) async throws(FollowFailure) -> Invite? {
                calls += 1
                return InviteConfirmTests.marta
            }
            func join(invite: Invite) async throws(FollowFailure) { joined += 1 }
            func joinNearby(name: String) async throws(FollowFailure) { calls += 1 }
            func confirmNearby(same: Bool) async -> Bool { false }
            func setProfile(name: String, avatar: Avatar?) async { names.append(name) }
            func setName(_ name: String) async { names.append(name) }
            func cancelJoin() async {}
            func unfollow() async {}
        }
        let a = Never()
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        m.linkText = "hello"
        await m.lookUp()
        #expect(m.failure == .invalidLink && a.calls == 0 && m.status == .notFollowing)
        m.linkText = Self.link
        m.macName = "Ana's MacBook"
        await m.lookUp()
        #expect(a.calls == 1 && m.failure == nil && a.joined == 0 && a.names.isEmpty)
        await m.confirmInvite()
        #expect(a.joined == 1)
        #expect(a.names == ["Ana's MacBook"])  // the typed name goes with the request
    }

    /// Nearby: asking shows "Asking Marta's phone…"; *Different Code* ends the join and says why; *Same Code* keeps it.
    @Test func nearbyCodesSameOrDifferent() async {
        final class Pairing: FollowActions {
            var confirmed: [Bool] = []
            func lookUp(link: String) async throws(FollowFailure) -> Invite? { nil }
            func join(invite: Invite) async throws(FollowFailure) {}
            func joinNearby(name: String) async throws(FollowFailure) {}
            func confirmNearby(same: Bool) async -> Bool {
                confirmed.append(same)
                return true
            }
            func setProfile(name: String, avatar: Avatar?) async {}
            func setName(_ name: String) async {}
            func cancelJoin() async {}
            func unfollow() async {}
        }
        let a = Pairing()
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        m.nearby = NearbyPhone(wearer: "Marta")
        await m.askNearby()
        #expect(m.status == .waiting(wearer: "Marta", pairing: .init(code: nil, confirmed: false)))
        m.status = .waiting(wearer: "Marta", pairing: .init(code: "021472", confirmed: false))
        await m.confirmNearby(same: true)
        #expect(m.failure == nil && a.confirmed == [true])
        await m.confirmNearby(same: false)
        #expect(m.failure == .codesDiffered && m.status == .notFollowing && a.confirmed == [true, false])
        #expect(m.failure?.message.hasPrefix("The codes didn't match") == true)
    }
}

/// Every invite opens a confirmation: who is inviting (from the invite) with *Follow* / *Cancel*; nothing is sent
/// before *Follow*, whether the link was opened, pasted or read from a QR image.
@Suite struct InviteConfirmTests {
    static let marta = Invite(
        identity: String(repeating: "ab", count: 32), token: "t", expiry: Int.max, relays: [],
        profile: Profile(name: "Marta", avatar: .v1(c: 6, s: "dots", a: 45, n: 11)))

    final class Recorder: FollowActions {
        var lookups: [String] = []
        var joined: [Invite] = []
        var lookUpFails: FollowFailure?
        func lookUp(link: String) async throws(FollowFailure) -> Invite? {
            lookups.append(link)
            if let lookUpFails { throw lookUpFails }
            return InviteConfirmTests.marta
        }
        func join(invite: Invite) async throws(FollowFailure) { joined.append(invite) }
        func joinNearby(name: String) async throws(FollowFailure) {}
        func confirmNearby(same: Bool) async -> Bool { false }
        func setProfile(name: String, avatar: Avatar?) async {}
        func setName(_ name: String) async {}
        func cancelJoin() async {}
        func unfollow() async {}
    }

    @Test func anOpenedLinkShowsWhoIsInvitingAndNeverFollowsByItself() async {
        let a = Recorder()
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        await m.open(link: QRImportTests.link)
        #expect(a.lookups == [QRImportTests.link])
        #expect(m.invite == Self.marta && a.joined.isEmpty && m.status == .notFollowing)
        // Cancel: nothing sent, and the opened link leaves the field
        m.cancelInvite()
        #expect(m.invite == nil && m.linkText.isEmpty && a.joined.isEmpty)
        // Follow without an invite shown does nothing
        await m.confirmInvite()
        #expect(a.joined.isEmpty)
    }

    @Test func followAsksTheWearerWithTheInviteShown() async {
        let a = Recorder()
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        m.linkText = QRImportTests.link
        await m.lookUp()
        await m.confirmInvite()
        #expect(a.joined == [Self.marta] && m.invite == nil)
    }

    @Test func aPastedLinkStaysAfterCancel() async {
        let a = Recorder()
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        m.linkText = QRImportTests.link
        await m.lookUp()
        m.cancelInvite()
        #expect(m.invite == nil && m.linkText == QRImportTests.link && a.joined.isEmpty)
    }

    @Test func aLookupThatFailsSaysWhyAndShowsNoInvite() async {
        let a = Recorder()
        a.lookUpFails = .expired
        let m = FollowModel(status: .notFollowing, actions: a, macName: "Mac")
        await m.open(link: QRImportTests.link)
        #expect(m.invite == nil && m.failure == .expired && m.status == .notFollowing && a.joined.isEmpty)
    }
}

@Suite struct SettingsPanesTests {
    @Test func numbersAreCoercedAndOnlyValidValuesStored() {
        let s = scratchStore()
        #expect(s.number(MacSettings.bandLow) == 70)
        #expect(!s.setNumber(500, for: MacSettings.bandLow))
        #expect(s.setNumber(72, for: MacSettings.bandLow))
        #expect(s.number(MacSettings.bandLow) == 72)
        s.set(9999, for: MacSettings.graphHours.spec)
        #expect(s.number(MacSettings.graphHours) == 48)
    }

    @Test func alertSettingsKeepTheLastGoodValueWhenUnreadable() {
        let s = scratchStore()
        let a = AlertSettingsStore(store: s)
        a.update { $0.rules[.low]?.threshold = 75 }
        s.set(Data("not json".utf8), for: MacSettings.alerts)
        a.reload()
        #expect(a.readError && a.settings.on && a.settings[.low].threshold == 75)
        a.resetToDefaults()
        #expect(!a.readError && a.settings[.low].threshold == 70)
    }

    @Test func wearerSettingsMirrorByWirePath() {
        let json =
            #"{"v":5,"type":"settings","u":1,"graph":{"low":65,"defaultHours":999},"alerts":{"alerts":{"low":{"on":false,"mgdl":72}}}}"#
        let w = WearerSettings(json: json, wearer: "Ana")!
        #expect(w.number("graph.band.low") == 65)
        #expect(w.number("graph.hours") == 48)  // coerced to the schema's range
        #expect(w.number("alerts.threshold.low") == 72)
        #expect(w.bool("alerts.kind.on", kind: "low") == false)
        #expect(w.number("graph.band.high") == nil)
        #expect(w.number("alerts.threshold.no_data") == nil)  // not mirrored
    }

    @Test func graphConfigLoadsOwnOrMirroredValues() {
        let s = scratchStore()
        s.setNumber(75, for: MacSettings.bandLow)
        s.setNumber(6, for: MacSettings.graphHours)
        let w = WearerSettings(json: #"{"graph":{"low":65}}"#, wearer: "Ana")
        #expect(GraphConfig.load(from: s, wearer: w).bands.low == 65)  // default settingsFrom = wearer
        s.set(SettingsFrom.custom.rawValue, for: MacSettings.settingsFrom)
        let own = GraphConfig.load(from: s, wearer: w)
        #expect(own.bands.low == 75 && own.hours == 6)
    }

    /// Add Treatment from the panel opens centred under the status item, kept 12 pt inside the screen, 6 pt under the
    /// menu bar (the status item stands above the visible frame: its screen is the one it is over).
    @Test func addTreatmentOpensUnderTheStatusItem() {
        let area = NSRect(x: 0, y: 0, width: 1440, height: 875),
            other = NSRect(x: 1440, y: 0, width: 1920, height: 1055)
        let size = NSSize(width: 400, height: 300)
        func at(_ p: AppWindows.Placement) -> NSPoint {
            AppWindows.origin(size: size, p, screens: [area, other], main: area)
        }
        #expect(at(.underMenuBar(anchor: NSRect(x: 900, y: 875, width: 60, height: 24))) == NSPoint(x: 730, y: 569))
        #expect(at(.underMenuBar(anchor: NSRect(x: 1400, y: 875, width: 40, height: 24))).x == 1028)
        #expect(at(.underMenuBar(anchor: nil)).x == 1028)
        // the status item on the second screen's menu bar
        #expect(at(.underMenuBar(anchor: NSRect(x: 2000, y: 1055, width: 40, height: 24))) == NSPoint(x: 1820, y: 749))
    }

    /// From a widget (or any click away from the panel) it opens centred on the pointer, kept whole on that screen
    /// (#181: "I'd expect it near my cursor").
    @Test func addTreatmentOpensAtThePointer() {
        let area = NSRect(x: 0, y: 0, width: 1440, height: 875),
            other = NSRect(x: 1440, y: 0, width: 1920, height: 1055)
        let size = NSSize(width: 440, height: 250)
        func at(_ p: NSPoint) -> NSPoint {
            AppWindows.origin(size: size, .atPointer(p), screens: [area, other], main: area)
        }
        #expect(at(NSPoint(x: 700, y: 400)) == NSPoint(x: 480, y: 275))
        // near the top right corner: whole, 12 pt in
        #expect(at(NSPoint(x: 1430, y: 870)) == NSPoint(x: 988, y: 613))
        // near the bottom
        #expect(at(NSPoint(x: 700, y: 5)).y == 12)
        // a widget on the second screen
        #expect(at(NSPoint(x: 2400, y: 500)) == NSPoint(x: 2180, y: 375))
    }

    @Test func aPillAsksTheOpenWindowToMoveTheFocus() {
        let f = AddTreatmentFocus()
        f.request(.carbs)
        f.request(.carbs)
        #expect(f.field == .carbs && f.count == 2)  // the same field again still moves the focus back
    }
}
