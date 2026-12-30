// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// The pages of sharing: what each state shows and says, where an invite is, and what is told outside the app.
struct SharingTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)

    init() { AppLanguage.forced = .en }

    private func facts(_ scene: SharingScene, isYours: Bool = true) -> SharingFacts {
        scene.facts(isYours: isYours, now: now)
    }

    // MARK: Where it may go out

    /// What is made up, and whatever a simulator reads, never reaches a real relay: only one of this computer, or none.
    @Test func nothingMadeUpReachesARealRelay() {
        let here = URL(string: "ws://127.0.0.1:7447")!
        #expect(SharingRelays.of(isMadeUp: false, relay: nil, isSimulator: false, port: nil) == .real)
        for (isMadeUp, isSimulator) in [(true, false), (false, true), (true, true)] {
            func of(_ relay: URL?, _ port: String?) -> SharingRelays {
                .of(isMadeUp: isMadeUp, relay: relay, isSimulator: isSimulator, port: port)
            }
            #expect(of(nil, nil) == .none)
            #expect(of(nil, "7447") == .only(here))
            #expect(of(here, nil) == .only(here))
            for no in ["", "wss://relay.example", "70000", "7447.relay.example"] { #expect(of(nil, no) == .none) }
        }
        #expect(SharingRelays.real.instead == nil && SharingRelays.none.instead == [])
        #expect(SharingRelays.only(here).instead == ["ws://127.0.0.1:7447"])
    }

    // MARK: Which page, and what stops a change

    /// The question before *Forget This Sensor* names them only when they get this iPhone's readings.
    @Test func whoIsToldBeforeTheSensorIsForgotten() {
        let anna = Follower(id: "a", name: "Anna", since: .now, canAdd: false)
        #expect(SharingFacts(state: .sharing, followers: [anna]).reachesSomebody)
        #expect(!SharingFacts(state: .sharing).reachesSomebody)
        #expect(!SharingFacts(state: .sharing, isOn: false, followers: [anna]).reachesSomebody)
        #expect(!SharingFacts(state: .notYours, followers: [anna]).reachesSomebody)
        #expect(!SharingFacts().reachesSomebody)
    }

    @Test func everyStateHasItsPage() {
        #expect(SharingFacts().page == .starting)
        #expect(facts(.nobody).page == .nobody(isYours: true))
        #expect(facts(.nobody, isYours: false).page == .nobody(isYours: false))
        #expect(facts(.followers).page == .people)
        #expect(facts(.followers, isYours: false).page == .people)
        #expect(facts(.starting).page == .locked)
        #expect(facts(.broken).page == .broken)
        #expect(SharingFacts(state: .elsewhere(reaches: true)).page == .people)
        #expect(facts(.stuck).page == .stuck)
        #expect(facts(.allLeft).page == .people)
        #expect(facts(.newIPhone).page == .people)
        // stopped for everyone: as before the first one
        #expect(SharingFacts(state: .sharing, name: "Alex").page == .nobody(isYours: true))
    }

    /// Never taken for *nobody yet*: a new invite then would cut everyone off.
    @Test func whatCantBeReadIsntNobody() {
        for scene in [SharingScene.starting, .stuck, .broken] {
            let facts = facts(scene)
            #expect(facts.page != .nobody(isYours: true))
            #expect(facts.lockForNew == .unreadable)
        }
    }

    @Test func offStopsOnlyWhatIsNew() {
        #expect(facts(.off).lock == nil)
        #expect(facts(.off).lockForNew == .off)
        #expect(facts(.followers).lockForNew == nil)
        #expect(facts(.elsewhere).lock == .elsewhere)
        #expect(facts(.followers, isYours: false).lock == .notYours)
    }

    // MARK: The words

    @Test func settingsRowSaysHowItIs() {
        #expect(Words.row(nil) == "Followers and devices")
        #expect(Words.row(facts(.nobody)) == "Nobody follows you yet")
        #expect(Words.row(facts(.followers)) == "3 people follow you")
        #expect(Words.row(facts(.asked)) == "Pau asks to follow you")
        #expect(Words.row(facts(.askedTwice)) == "2 people ask to follow you")
        #expect(Words.row(facts(.off)) == "Off · nobody gets anything")
        #expect(Words.row(facts(.broken)) == "Nobody gets your glucose now")
        #expect(Words.row(facts(.stuck)) == "Nobody gets your glucose now")
        #expect(Words.row(facts(.starting)) == "Starting…")
        #expect(Words.row(facts(.allLeft)) == "Berta stopped following you")
        #expect(Words.row(facts(.newIPhone)) == "Marta and Joan get nothing from this iPhone")
        // somebody did follow once: not *yet*
        #expect(Words.row(SharingFacts(state: .sharing)) == "Nobody follows you now")
        #expect(Words.row(facts(.elsewhere)) == "Another phone shares as you")
        #expect(Words.row(facts(.followers, isYours: false)) == "Needs your own glucose on this iPhone")
        var two = facts(.followers)
        two.followers.removeLast()
        #expect(Words.row(two) == "Marta and Joan follow you")
        two.followers.removeLast()
        #expect(Words.row(two) == "Marta follows you")
    }

    /// Connected is said only when it is, and never that somebody saw it.
    @Test func whetherItGoesOut() {
        #expect(Words.goesOut(facts(.followers)).hasPrefix("Connected"))
        #expect(Words.goesOut(facts(.offline)) == "Waiting for a connection")
        #expect(Words.goesOut(facts(.off)).hasPrefix("Off"))
    }

    /// Yesterday's time never looks like today's.
    @Test func whenItLastWentOut() {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let noon = utc.startOfDay(for: now).addingTimeInterval(12 * 3600)
        var facts = facts(.followers)
        func said(_ before: TimeInterval) -> String {
            facts.taken = noon.addingTimeInterval(-before)
            return Words.goesOut(facts, now: noon, calendar: utc)
        }
        #expect(said(60).contains("last reading sent at "))
        #expect(said(86_400).contains("last reading sent yesterday at "))
        #expect(!said(3 * 86_400).contains("yesterday") && !said(3 * 86_400).contains("sent at"))
    }

    /// Off is for privacy too, and what happened meanwhile goes out at *On*.
    @Test func aPauseSaysThatItIsMadeUpFor() {
        let sensor = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        #expect(
            Words.whileClosed(facts(.off), sensor).contains("When you turn it on again, they also get"))
        #expect(!Words.whileClosed(facts(.followers), sensor).contains("When you turn it on again"))
    }

    /// Asleep, an iPhone sends with a sensor of its own, and with an account only now and then.
    @Test func closedDependsOnTheSource() {
        let sensor = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        let account = SourceFacts(person: .yours, kind: .nightscout)
        #expect(Words.whileClosed(facts(.followers), sensor).contains("each reading of the sensor wakes it"))
        #expect(Words.whileClosed(facts(.followers), account).contains("only when iPhone wakes Sukrara"))
        #expect(Words.whileClosed(facts(.off), sensor).contains("warns that no readings come"))
    }

    @Test func theInviteAndItsTimes() {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let day = utc.startOfDay(for: now)
        let noon = day.addingTimeInterval(12 * 3600)
        #expect(
            Words.works(until: noon.addingTimeInterval(86_400), now: noon, calendar: utc)
                .hasPrefix("Works once, until tomorrow at"))
        #expect(!Words.works(until: noon, now: day, calendar: utc).contains("tomorrow"))
        #expect(Words.moment(noon, now: noon.addingTimeInterval(86_400), calendar: utc).hasPrefix("yesterday"))
        #expect(Words.invite(for: "") == "Invite")
        #expect(Words.invite(for: "Mom") == "Invite for Mom")
    }

    @Test func whoAsks() {
        let request = SharingScene.request(1, "Pau", for: "my brother", now)
        #expect(Words.asks(request) == "Pau asks to follow you")
        #expect(Words.used(request, now: now).hasPrefix("Invite for my brother · "))
        #expect(Words.asks(SharingScene.request(2, "  ", for: "", now)) == "Someone asks to follow you")
    }

    /// Before it ends for one: they are told, and the others aren't touched.
    @Test func endingForOne() {
        let marta = facts(.followers).followers[0]
        #expect(Words.stopping(marta, of: 1).contains("their Sukrara says that you stopped"))
        #expect(!Words.stopping(marta, of: 1).contains("the others"))
        #expect(Words.stopping(marta, of: 3).contains("Nothing changes for the others"))
    }

    @Test func refusalsSayWhatToDo() {
        func text(_ doing: Doing, _ why: Refusal) -> String { Words.text(Problem(doing: doing, why: why)) }
        #expect(text(.inviteSomeone, .notStored).contains("nobody was invited"))
        #expect(text(.allow, .used).contains("new invite"))
        #expect(text(.stopSharing, .offline).contains("Turn sharing on"))
        #expect(text(.sharing, .notAllowed).contains("doesn't share as you now"))
        #expect(Words.title(Problem(doing: .stopSharing, why: .notStored)) == "Still Shared")
        #expect(Words.title(Problem(doing: .allow, why: .used)) == "This Request Is Gone")
    }

    @Test func aNameIsCutAsOnAndroid() {
        #expect(SharedName.clean("  Alex ") == "Alex")
        #expect(SharedName.clean("   ").isEmpty)
        #expect(SharedName.clean(String(repeating: "a", count: 60)).count == 40)
    }

    // MARK: Home

    @Test func homeSaysOnlyWhatNeedsThePerson() {
        #expect(SharingSign.of(nil) == nil)
        for scene in [SharingScene.nobody, .followers, .offline, .starting] {
            #expect(SharingSign.of(facts(scene)) == nil)
        }
        #expect(SharingSign.of(facts(.asked)) == .asks(facts(.asked).requests))
        // the switch is easy to forget while somebody counts on it
        #expect(SharingSign.of(facts(.off)) == .off)
        #expect(SharingSign.of(SharingFacts(state: .sharing, isOn: false)) == nil)
        #expect(SharingSign.of(facts(.broken)) == .broken)
        #expect(SharingSign.of(facts(.stuck)) == .broken)
        #expect(SharingSign.of(facts(.elsewhere)) == .elsewhere)
        #expect(SharingSign.of(facts(.left)) == .left(facts(.left).left))
        #expect(SharingSign.of(facts(.newIPhone)) == .lost(["Marta", "Joan"]))
        // somebody can't be answered now, so nobody is said to wait
        #expect(SharingSign.of(facts(.asked, isYours: false)) == nil)
    }

    // MARK: An invite's way

    private func step(
        _ facts: SharingFacts, invite: SentInvite? = nil, seen: FollowRequest? = nil, answering: Bool = false,
        given: InviteStep.Given? = nil, after: TimeInterval = 0
    ) -> InviteStep {
        .of(
            facts, invite: invite, seen: seen, isAnswering: answering, given: given,
            now: now.addingTimeInterval(after))
    }

    @Test func theInviteGoesOnByItself() {
        let invite = SharingScene.invite(7, "Mom", hoursAgo: 0, now)
        var facts = SharingFacts(state: .sharing, name: "Alex", invites: [invite])
        #expect(step(facts) == .form)
        #expect(step(facts, invite: invite) == .waits(invite))
        var mine = SharingScene.request(3, "Lola", for: "Mom", now)
        mine.invite = invite.id
        // somebody else's request doesn't take the code away, also when that invite was called the same
        facts.requests = [SharingScene.request(1, "Pau", for: "Mom", now)]
        #expect(step(facts, invite: invite) == .waits(invite))
        (facts.requests, facts.invites) = (facts.requests + [mine], [])
        #expect(step(facts, invite: invite) == .asks(mine))
        // the state is told before the answer: the page doesn't say *gone* in between
        facts.requests = []
        #expect(step(facts, invite: invite, seen: mine, answering: true) == .asks(mine))
        #expect(step(facts, invite: invite, seen: mine, given: .allowed) == .allowed(mine))
        #expect(step(facts, invite: invite, seen: mine, given: .denied) == .denied(mine))
    }

    @Test func theInviteEndsWithoutAnAnswer() {
        let invite = SharingScene.invite(7, "Mom", hoursAgo: 0, now)
        let facts = SharingFacts(state: .sharing, name: "Alex", invites: [invite])
        #expect(step(facts, invite: invite, after: 86_400) == .tooOld)
        // used, and taken back before it was seen here
        #expect(step(SharingFacts(state: .sharing, name: "Alex"), invite: invite) == .gone)
        let asked = SharingScene.request(1, "Pau", for: "", now)
        #expect(step(facts, seen: asked) == .gone)
        // it needs the code now: another phone tried the link meanwhile
        var later = asked
        later.needsCode = true
        var now = facts
        now.requests = [later]
        #expect(step(now, seen: asked) == .asks(later))
    }

    // MARK: Through the model

    private func model(_ scene: SharingScene) -> AppModel {
        let model = AppModel(logic: ScriptedLogic(.ordinary, sharing: scene), phone: ScriptedPhone(.ordinary))
        return model
    }

    @Test func aVersionWithoutItKeepsTheRowGreyed() async {
        #expect(AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone()).sharing == nil)
        #expect(model(.later).sharing == nil)
        #expect(model(.nobody).sharing != nil)
        let refused = await model(.later).inviteSomeone(label: "", canAdd: false, name: "Alex")
        #expect(throws: Problem.Error.self) { try refused.get() }
    }

    @Test func theFirstInviteNeedsYourName() async throws {
        let model = model(.nobody)
        guard case .failure(let error) = await model.inviteSomeone(label: "Mom", canAdd: true, name: nil) else {
            Issue.record("invited without a name")
            return
        }
        #expect(error.problem == Problem(doing: .inviteSomeone, why: .notAllowed))
        let invite = try await model.inviteSomeone(label: "Mom", canAdd: true, name: "Alex").get()
        #expect(model.sharing?.name == "Alex")
        #expect(model.sharing?.invites == [invite])
        #expect(model.inviteLinks[invite.id] != nil)
    }

    @Test func allowAskForTheCodeAndEndIt() async {
        let model = model(.askedTwice)
        let second = model.sharing!.requests[1]
        #expect(await model.allow(second, canAdd: false, code: "1111")?.why == .otherCode)
        #expect(await model.allow(second, canAdd: true, code: "4821") == nil)
        #expect(model.sharing?.followers.last?.canAdd == true)
        #expect(await model.deny(model.sharing!.requests[0]) == nil)
        #expect(model.sharing?.requests.isEmpty == true)
        let marta = model.sharing!.followers[0]
        #expect(await model.remove(marta) == nil)
        #expect(model.sharing?.followers.contains(marta) == false)
        #expect(await model.stopSharing() == nil)
        #expect(model.sharing?.page == .nobody(isYours: true))
    }

    /// The model says with each state whether a page in front shows who asks.
    @Test func theModelSaysWhetherItIsShown() async {
        let model = model(.asked)
        var told: [Set<String>] = []
        model.tellsSharing = { told.append($1) }
        let asks = model.sharing!.requests[0]
        model.asksInFront = AsksInFront(invite: asks.invite)
        _ = await model.set(sharing: false)
        model.asksInFront = AsksInFront(request: asks.id)
        _ = await model.set(sharing: true)
        // the page of another invite shows nothing of them
        model.asksInFront = AsksInFront(invite: "another", request: "someone else")
        _ = await model.set(sharing: false)
        model.asksInFront = AsksInFront()
        _ = await model.set(sharing: true)
        #expect(told == [[asks.id], [asks.id], [], []])
    }

    // MARK: Outside the app

    /// iOS and one iPhone's disk; `again` starts Sukrara anew on it.
    private final class Outside {
        let ios = MadeUpIOS(FakeClock(Date(timeIntervalSince1970: 1_798_135_200), steady: true))
        let home = URL.temporaryDirectory.appending(path: "asks-" + UUID().uuidString, directoryHint: .isDirectory)
        private(set) lazy var notices = SharingNotices(system: ios, paths: SukraraPaths(home: home))
        isolated deinit { try? FileManager.default.removeItem(at: home) }

        func again() { notices = SharingNotices(system: ios, paths: SukraraPaths(home: home)) }
        func look(_ facts: SharingFacts, shown: Set<String> = []) async {
            notices.look(facts, shown: shown)
            await notices.settled()
        }
        var shown: [String] { ios.delivered.values.map(\.title).sorted() }
    }

    @Test func whoAsksIsToldOnce() async {
        let phone = Outside()
        await phone.look(facts(.asked))
        #expect(phone.shown == ["Pau asks to follow you"])
        #expect(phone.ios.delivered.values.allSatisfy { $0.interruptionLevel == .active && $0.sound != nil })
        let count = phone.ios.sounded.count
        await phone.look(facts(.asked))
        phone.again()
        // not known yet after a start: nothing is taken away, nothing told again
        await phone.look(SharingFacts())
        await phone.look(facts(.asked))
        #expect(phone.ios.sounded.count == count)
        #expect(phone.shown == ["Pau asks to follow you"])
        // answered: it goes
        await phone.look(facts(.followers))
        #expect(phone.shown.isEmpty)
    }

    @Test func iOSRefusesThenTakesIt() async {
        let phone = Outside()
        phone.ios.refusesNotifications = true
        await phone.look(facts(.asked))
        #expect(phone.shown.isEmpty)
        phone.ios.refusesNotifications = false
        await phone.look(facts(.asked))
        #expect(phone.shown == ["Pau asks to follow you"])
    }

    /// The page with the code shows who asks itself.
    @Test func notToldOverItsOwnPage() async {
        let phone = Outside()
        let pau = facts(.asked).requests[0].id
        await phone.look(facts(.asked), shown: [pau])
        await phone.look(facts(.asked))
        #expect(phone.ios.sounded.isEmpty)
        // another one asks while Pau's page is open
        await phone.look(facts(.askedTwice), shown: [pau])
        #expect(phone.shown == ["Someone asks to follow you"])
    }

    /// In Android's words, once, and gone when it was seen.
    @Test func whoStoppedIsToldOnce() async {
        let phone = Outside()
        await phone.look(facts(.left))
        #expect(phone.shown == ["Berta stopped following you"])
        #expect(
            phone.ios.delivered.values.first?.body
                == "They no longer see your glucose or get your alerts.")
        let count = phone.ios.sounded.count
        phone.again()
        await phone.look(facts(.left))
        #expect(phone.ios.sounded.count == count)
        await phone.look(facts(.followers))
        #expect(phone.shown.isEmpty)
    }

    /// Followers hear that no glucose comes, also where only this iPhone knows why; *connecting* passes for fine with them, so only a
    /// first reading that isn't late is that.
    @Test func whatFollowersHearOfTheSensor() {
        func told(_ state: WhyFacts.State) -> String { state.contract }
        #expect(told(.connecting(FirstLink())) == "connecting")
        #expect(told(.connecting(FirstLink(isLate: true))) == "noReadings")
        #expect(told(.connecting(FirstLink(isConnected: true, isLate: true))) == "noReadings")
        for state in [WhyFacts.State.sensorQuiet, .sensorSilent, .sensorElsewhere] {
            #expect(told(state) == "noReadings")
        }
        #expect(told(.sensorTaken) == "scanNeeded")
    }
}
