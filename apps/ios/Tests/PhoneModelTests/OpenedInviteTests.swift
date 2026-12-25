// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// A link that was opened, up to *Follow Ana?*.
struct OpenedInviteTests {
    private let link = "https://sukrara.mauri.app/join#0123456789abcdefghijklmnopqrstuv"
    private var ana: InviteFacts { InviteFacts(link: link, by: "Ana", of: "ana") }

    /// A link as iOS hands it over: an `NSURL`, and with one of those `path()` of a link without "//" is empty.
    private func opened(_ text: String) throws -> URL { try #require(NSURL(string: text)) as URL }

    @Test func onlyAnInviteIsTaken() throws {
        for (text, isInvite) in [
            (link, true), ("sukrara:join#0123456789abcdefghijklmnopqrstuv", true),
            // whoever cut it off is told that it isn't one
            ("https://sukrara.mauri.app/join", true),
            ("https://sukrara.mauri.app/features", false), ("https://example.org/join#x", false),
            ("http://sukrara.mauri.app/join#x", false), ("sukrara://open", false),
            ("sukrara:jo", true), ("sukrara://join#0123456789abcdefghijklmnopqrstuv", true),
        ] {
            #expect(try opened(text).isInvite == isInvite, "\(text)")
            #expect(try #require(URL(string: text)).isInvite == isInvite, "\(text), written here")
        }
    }

    /// It lies on top of where the person was, so *Back* leads there.
    @Test func itsPageLiesOnTopOfTheStepsSoFar() {
        let before: [StartStep] = [.whereFrom, .followSomeone(.theirs)]
        let looking = StartStep.path(before, with: .lookingUp)
        #expect(looking == before + [.openedInvite])
        #expect(StartStep.path(looking, with: .lookingUp) == looking)
        #expect(StartStep.path(looking, with: .failed(Problem(doing: .invite, why: .offline))) == looking)
        #expect(StartStep.path(looking, with: .found(ana)) == before + [.follow(ana, .theirs)])
        #expect(StartStep.path(looking, with: nil) == before)
        // answered: the request is out, and its page stays until the next one comes
        let shown = before + [.follow(ana, .theirs)]
        #expect(StartStep.path(shown, with: nil) == shown)
        // a newer one takes its place
        let leo = InviteFacts(link: "https://sukrara.mauri.app/join#vutsrqponmlkjihgfedcba9876543210", by: "Leo")
        #expect(StartStep.path(shown, with: .lookingUp) == looking)
        #expect(StartStep.path(shown, with: .found(leo)) == before + [.follow(leo, .theirs)])
    }

    // MARK: The first start, with its model and its steps as the app puts them together

    /// The first start's page: what `StartView` does with what the model says.
    private final class Start {
        let model: AppModel
        var way = StartWay()
        var isOver = false

        init(_ model: AppModel) { self.model = model }

        func look() { if way.take(model.wayFacts) { isOver = true } }

        func until(_ path: [StartStep]) async -> Bool {
            for _ in 0..<100 {
                look()
                if way.path == path { return true }
                try? await Task.sleep(for: .milliseconds(50))
            }
            return false
        }

        /// iOS's back button.
        func back() {
            way.path.removeLast()
            model.leaveOpenedInvite()
        }
    }

    @Test(arguments: [
        "sukrara:join#0123456789abcdefghijklmnopqrstuv",
        "https://sukrara.mauri.app/join#0123456789abcdefghijklmnopqrstuv",
    ])
    func aTappedLinkLeadsToItsQuestion(_ text: String) async throws {
        let start = Start(DebugScene.firstStart.model())
        let page = StartStep.follow(InviteFacts(link: text, by: "Ana", of: "ana"), .theirs)
        // it started the app: neither the logic nor iOS has said anything yet
        try start.model.open(opened(text))
        start.look()
        await start.model.readPhone()
        #expect(await start.until([page]))
        #expect(start.model.page == .start && start.model.source.person == nil && !start.isOver)

        // *Back*, and tapped again, also twice
        start.back()
        await start.model.forgetInvite()
        #expect(await start.until([]))
        try start.model.open(opened(text))
        try start.model.open(opened(text))
        #expect(await start.until([page]))
        try start.model.open(opened(text))
        start.look()
        #expect(start.way.path == [page])

        // half way
        await start.model.forgetInvite()
        start.way.path = [.followSomeone(.theirs)]
        try start.model.open(opened(text))
        #expect(await start.until([.followSomeone(.theirs), page]))

        // a broken one says so on a page of its own, which its *OK* takes away
        try start.model.open(opened("sukrara:join"))
        #expect(await start.until([.followSomeone(.theirs), .openedInvite]))
        #expect(await until(start.model) { $0.openedInvite == .failed(Problem(doing: .invite, why: .notAnInvite)) })
        // another one tapped while the alert is open takes it away, and is looked up
        try start.model.open(opened("sukrara:jo"))
        start.model.closeInviteProblem()
        #expect(start.model.openedInvite == .lookingUp)
        #expect(await until(start.model) { $0.openedInvite == .failed(Problem(doing: .invite, why: .notAnInvite)) })
        start.model.closeInviteProblem()
        #expect(await start.until([.followSomeone(.theirs)]))

        // *Follow*: no way back to the question
        try start.model.open(opened(text))
        #expect(await start.until([.followSomeone(.theirs), page]))
        #expect(start.model.question(try #require(start.model.link.opened)) == .follow)
        #expect(await start.model.join(try #require(start.model.link.opened), whose: .theirs, as: "") == nil)
        #expect(await start.until([.silentLow]))
        #expect(start.model.asked == "ana" && start.model.question(ana) == .asked)
    }

    /// Whoever answered the source's questions already goes on where they were, with the request beside the source in use.
    @Test func anInviteHalfWayGoesBackToWhereThePersonWas() {
        let phone = PhoneFacts()
        var way = StartWay(path: [.whereFrom])
        let account = SourceFacts(person: .yours, kind: .libreLinkUp)
        var now = StartWay.Facts(isKnown: true, source: SourceFacts(), phone: phone)
        let isOver1 = way.take(now)
        #expect(!isOver1)
        #expect(way.path == [.whereFrom])
        now.source = account
        _ = way.take(now)
        way.chosen(account, phone)
        way.path.append(.permissions)
        let steps = way.path
        now.invite = .found(ana)
        _ = way.take(now)
        #expect(way.path == steps + [.follow(ana, .theirs)])
        (now.invite, now.asked, now.source.next) = (nil, "ana", .sukrara)
        let isOver2 = way.take(now)
        #expect(!isOver2)
        #expect(way.path == steps)
        // pasted: the first start goes on from its page
        way = StartWay(path: [.followSomeone(.theirs), .follow(ana, .theirs)])
        now = StartWay.Facts(isKnown: true, source: account, phone: phone)
        _ = way.take(now)
        (now.asked, now.source.next) = ("ana", .sukrara)
        _ = way.take(now)
        #expect(way.path.last == .silentLow)
    }

    /// iOS ended the first start after *Follow*: it goes on after it, not from the beginning.
    @Test func aFirstStartGoesOnWhereItEnded() {
        var facts = StartWay.Facts(
            isKnown: true, asked: "ana", source: SourceFacts(person: .theirs, kind: .sukrara), phone: PhoneFacts())
        var way = StartWay()
        let isOver3 = way.take(StartWay.Facts())
        #expect(!isOver3)
        let isOver4 = way.take(facts)
        #expect(!isOver4)
        #expect(way.path == [.silentLow])
        // nothing is left to ask: home shows the invite
        facts.phone = PhoneFacts(notifications: .allowed, alarms: .allowed)
        facts.invite = .found(ana)
        way = StartWay()
        let isOver5 = way.take(facts)
        #expect(isOver5)
        #expect(way.path.isEmpty)
    }

    @Test func whatAnInviteAsks() {
        let (follows, account) = (
            SourceFacts(person: .theirs, kind: .sukrara), SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        )
        let bo = Followed(whose: .theirs, name: "Bo")
        for state: LinkFacts.State in [.none, .declined, .revoked, .inviteUsed, .inviteExpired, .broken] {
            #expect(InviteQuestion.of(ana, LinkFacts(state: state, of: "ana", name: "Ana"), follows) == .follow)
        }
        for (state, same, isAsked) in [
            (LinkFacts.State.following, InviteQuestion.following, false), (.requested(code: nil), .asked, true),
        ] {
            #expect(InviteQuestion.of(ana, LinkFacts(state: state, of: "ana", name: "Ana"), follows) == same)
            #expect(
                InviteQuestion.of(ana, LinkFacts(state: state, of: "bo", name: "Bo"), follows)
                    == .instead(of: bo, isAsked: isAsked))
        }
        // a request that waits beside this iPhone's own sensor
        var waits = account
        (waits.next, waits.nextPerson) = (.sukrara, .theirs)
        #expect(
            InviteQuestion.of(ana, LinkFacts(state: .requested(code: nil), of: "bo", name: "Bo"), waits)
                == .instead(of: bo, isAsked: true))
        #expect(InviteQuestion.of(ana, LinkFacts(), account) == .follow)
    }

    private func until(_ model: AppModel, _ what: (AppModel) -> Bool) async -> Bool {
        for _ in 0..<100 where !what(model) { try? await Task.sleep(for: .milliseconds(50)) }
        return what(model)
    }

    @Test func itIsLookedUpAndFoundOrSaidToBeNone() async throws {
        let model = DebugScene.ordinary.model()
        #expect(model.openedInvite == nil)
        try model.open(opened("https://sukrara.mauri.app/features"))
        #expect(model.openedInvite == nil)

        let url = try opened(link)
        model.open(url)
        #expect(model.openedInvite == .lookingUp)
        #expect(await until(model) { $0.openedInvite == .found(ana) })
        // the source in use goes on
        #expect(model.source.kind == .sensor)
        await model.forgetInvite()
        #expect(model.openedInvite == nil)

        try model.open(opened("https://sukrara.mauri.app/join"))
        #expect(await until(model) { $0.openedInvite == .failed(Problem(doing: .invite, why: .notAnInvite)) })
        model.leaveOpenedInvite()
        #expect(await until(model) { $0.openedInvite == nil })
    }

    /// Left while it was looked up: it doesn't come after all.
    @Test func leftMeanwhileItNeverComes() async throws {
        let model = DebugScene.ordinary.model()
        try model.open(opened(link))
        await model.forgetInvite()
        #expect(model.openedInvite == nil)
        try await Task.sleep(for: .seconds(1))
        #expect(!{ if case .failed = model.openedInvite { true } else { false } }())
    }
}
