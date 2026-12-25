// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// A link that was opened, up to *Follow Ana?*.
struct OpenedInviteTests {
    private let link = "https://sukrara.mauri.app/join#0123456789abcdefghijklmnopqrstuv"
    private var ana: InviteFacts { InviteFacts(link: link, by: "Ana") }

    /// A link as iOS hands it over: an `NSURL`, and with one of those `path()` of a link without "//" is empty.
    private func opened(_ text: String) throws -> URL { try #require(NSURL(string: text)) as URL }

    @Test func onlyAnInviteIsTaken() throws {
        for (text, isInvite) in [
            (link, true), ("sukrara:join#0123456789abcdefghijklmnopqrstuv", true),
            // whoever cut it off is told that it isn't one
            ("https://sukrara.mauri.app/join", true),
            ("https://sukrara.mauri.app/features", false), ("https://example.org/join#x", false),
            ("http://sukrara.mauri.app/join#x", false), ("sukrara://open", false),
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
        #expect(StartStep.path(before + [.follow(ana, .theirs)], with: nil) == before + [.follow(ana, .theirs)])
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
