// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// Settings › Share with Apps › LibreView: what it says and offers in each state, and what its buttons ask for. In English: the
/// package has no String Catalog, so a text is its key.
@Suite struct LibreViewPageTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)
    private let mine = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)

    init() { AppLanguage.forced = .en }

    private func facts(_ scene: LibreViewScene, reads: Bool = true) -> LibreViewFacts {
        scene.facts(reads: reads, now: now)
    }

    /// A state that is on always says how it does; two that need another thing of the person never say the same.
    @Test func everyStateIsNamed() {
        let on = LibreViewScene.allCases.filter { facts($0).isOn }
        for scene in on { #expect(Words.upload(facts(scene), now: now)?.isEmpty == false, "\(scene)") }
        for scene in LibreViewScene.allCases where !facts(scene).isOn {
            #expect(Words.upload(facts(scene), now: now) == nil, "\(scene)")
        }
        let different: [LibreViewScene] = [
            .noAccount, .refused, .other, .waiting, .sent, .yesterday, .behind, .offline,
        ]
        #expect(Set(different.map { Words.upload(facts($0), now: now) }).count == different.count)
        #expect(Words.row(facts(.sent), now: now).hasPrefix("LibreView · last sent at "))
        #expect(Words.uploadLine(facts(.yesterday), now: now).hasPrefix("Last sent yesterday at "))
    }

    /// What only the person can put right stands above the switch, and isn't said again under it.
    @Test func whatNeedsThePerson() {
        let needs: [LibreViewScene: UploadNeed] = [
            .noAccount: .signIn, .refused: .signInAgain, .other: .takeOver, .besideOther: .takeOver,
            .stopped: .sendAgain,
        ]
        for scene in LibreViewScene.allCases {
            let facts = facts(scene)
            #expect(facts.need == needs[scene], "\(scene)")
            guard facts.need != nil else { continue }
            #expect(Words.underSwitch(facts, now: now) == "Nothing is sent now")
            #expect(Words.uploadNote(facts, mine, now: now) == nil)
        }
    }

    /// Whatever keeps it from going up is named, each its own way, with the word that nobody has to do anything.
    @Test func whatKeepsIt() {
        let notes = [LibreViewScene.offline, .maintenance, .busy, .odd, .behind].map {
            Words.uploadNote(facts($0), mine, now: now) ?? ""
        }
        #expect(Set(notes).count == notes.count)
        for note in notes { #expect(note.contains("by itself")) }
        #expect(Words.uploadNote(facts(.sent), mine, now: now)?.contains("is sent by itself") == true)
        // off, it says what goes, and from when
        #expect(Words.uploadNote(facts(.off), mine, now: now)?.contains("from the moment you turn this on") == true)
    }

    /// Only offered once this iPhone uploads: before, it would do nothing.
    @Test func earlierGlucoseIsOffered() {
        for scene in LibreViewScene.allCases {
            var facts = facts(scene)
            facts.earlier = now.addingTimeInterval(-7200)
            let uploads = facts.isOn && facts.need == nil && scene != .unknownApp
            #expect((facts.offer != nil) == uploads, "\(scene)")
        }
        #expect(Words.earlier(now.addingTimeInterval(-86_400), now: now).contains("yesterday at "))
    }

    /// Without a sensor of one's own nothing can go up: greyed with the reason, and one that was on can still be turned off.
    @Test func withoutASensorOfOnesOwn() {
        let locks: [(SourceFacts, UploadLock)] = [
            (SourceFacts(person: .yours, kind: .sensor), .noSensor), (SourceFacts(), .otherSource),
            (SourceFacts(person: .yours, kind: .libreLinkUp), .libreApp),
            (SourceFacts(person: .yours, kind: .nightscout), .otherSource),
            (SourceFacts(person: .yours, kind: .sukrara), .otherSource),
            (SourceFacts(person: .theirs, kind: .sukrara), .theirs),
            (SourceFacts(person: .theirs, kind: .sensor, pairing: .paired), .theirs),
            (SourceFacts(person: .theirs, kind: .libreLinkUp), .theirs),
        ]
        for (source, lock) in locks {
            for scene in [LibreViewScene.off, .sent] {
                let facts = facts(scene, reads: false)
                #expect(facts.lock(source) == lock)
                #expect(
                    Words.uploadNote(facts, source, now: now)?.hasPrefix(String(localized: Words.lock(lock))) == true)
                #expect(facts.need == nil && facts.offer == nil)
            }
            #expect(Words.underSwitch(facts(.sent, reads: false), now: now) == "Nothing is sent now")
        }
        #expect(facts(.off).lock(mine) == nil)
    }

    private let theirApp = SourceFacts(person: .yours, kind: .libreLinkUp)

    /// Beside the Libre app: only the treatments go, and the page says as which device; the glucose's switch says who sends it.
    @Test func besideTheLibreApp() {
        let beside = facts(.beside, reads: false)
        #expect(beside.lock(theirApp) == nil && beside.need == nil && beside.offer == nil)
        #expect(Words.uploadLine(beside, now: now).hasPrefix("Last sent at "))
        #expect(Words.choiceNote(beside).contains("FreeStyle LibreLink") && Words.choiceNote(beside).contains("twice"))
        #expect(Words.uploadNote(beside, theirApp, now: now) == nil)
        #expect(Words.title(.takeOver, beside: beside.beside) == "Another device sends as FreeStyle LibreLink")
        #expect(Words.takesOver(beside: beside.beside).contains("goes on"))
        var none = beside
        none.sends.treatments = false
        #expect(Words.upload(none, now: now) == "nothing is sent now", "glucose alone isn't sent from here")
        // off, it says what would go
        var off = beside
        (off.isOn, off.state) = (false, .off)
        #expect(Words.uploadNote(off, theirApp, now: now)?.contains("Beside it") == true)
    }

    /// An app that LibreLinkUp doesn't name could be ended by a sign-in: nothing is offered, and it says why.
    @Test func aLibreAppNobodyKnows() {
        let unknown = facts(.unknownApp, reads: false)
        #expect(unknown.lock(theirApp) == .libreApp && unknown.need == nil)
        #expect(
            Words.uploadNote(unknown, theirApp, now: now)
                == "LibreLinkUp doesn't say which Libre app you use. Sukrara can send once it does, or once this iPhone reads your sensor."
        )
        #expect(Words.upload(unknown, now: now) == "nothing is sent now")
    }

    @Test func refusedTreatmentsAreSaid() {
        #expect(Words.treatmentsLine(facts(.notTaken))?.contains("once you add or change one") == true)
        #expect(Words.treatmentsLine(facts(.sent)) == nil)
        #expect(
            Words.upload(facts(.notTaken), now: now)
                == "LibreView refused the latest treatments. Don't log the dose again.")
        #expect(Words.upload(facts(.sent), now: now)?.hasPrefix("last sent at ") == true)
    }

    // MARK: What it asks for

    private func model(_ scene: LibreViewScene) -> AppModel {
        AppModel(logic: ScriptedLogic(.ordinary, upload: scene), phone: ScriptedPhone(.ordinary))
    }

    /// Off → an account → the other device → *Take Over* → earlier glucose → sent → off, each step seen on the page.
    @Test func theWholeWay() async {
        let model = model(.off)
        #expect(model.libreView?.isOn == false && model.libreView?.email == nil)
        let wrong = await model.signInToUpload(email: "alex", password: "x")
        #expect(wrong == Problem(doing: .signIn, why: .refused))
        #expect(model.libreView?.isOn == false, "a wrong password turns nothing on")
        #expect(await model.signInToUpload(email: "alex@example.org", password: "x") == nil)
        #expect(model.libreView?.isOn == true && model.libreView?.need == .takeOver)
        #expect(await model.takeOverUpload() == nil)
        #expect(model.libreView?.need == nil && model.libreView?.offer != nil)
        #expect(await model.sendEarlier() == nil)
        #expect(model.libreView?.offer == nil && model.libreView?.isOn == true)
        #expect(await model.set(uploadMinutes: 15) == nil)
        #expect(model.libreView?.minutes == 15)
        #expect(await model.set(uploading: false) == nil)
        #expect(model.libreView?.state == .off && model.libreView?.email == "alex@example.org")
    }

    /// The Libre app stopped → signed in to it again → *Send Again*; and each part is chosen by itself.
    @Test func theWayOutOfAStop() async {
        let model = model(.stopped)
        #expect(model.libreView?.need == .sendAgain)
        #expect(await model.sendAgain() == nil)
        #expect(model.libreView?.need == nil && model.libreView?.isOn == true)
        #expect(await model.set(sends: .init(glucose: true, treatments: false)) == nil)
        #expect(model.libreView?.sends == .init(glucose: true, treatments: false))
        #expect(model.libreView?.sendsSomething == false)
    }

    /// Signing out leaves it off, not on without an account.
    @Test func signedOutItIsOff() async {
        let model = model(.sent)
        #expect(await model.signOutOfUpload() == nil)
        #expect(model.libreView?.isOn == false && model.libreView?.email == nil && model.libreView?.need == nil)
    }

    /// A build that can't send never tells of it: the row in Settings stays greyed.
    @Test func aBuildThatCant() async {
        let model = model(.later)
        #expect(model.isReady && model.libreView == nil)
        #expect(await model.set(uploading: true) == Problem(doing: .uploading, why: .noLogic))
        #expect(Words.row(nil, now: now) == "Apple Health, Nightscout, your clinic")
    }

    @Test func whatDidntWork() {
        func text(_ doing: Doing, _ why: Refusal) -> String { Words.text(Problem(doing: doing, why: why)) }
        #expect(text(.takeOver, .refused).contains("no longer takes the password"))
        #expect(text(.takeOver, .offline) == "No internet. Connect and try again.")
        #expect(text(.takeOver, .maintenance) == text(.signIn, .maintenance))
        #expect(Words.title(Problem(doing: .takeOver, why: .noAnswer)) == "Not Taken Over")
    }
}
