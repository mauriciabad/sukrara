// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// What the pages of Nightscout and Tidepool show in which state, and that every state says how it is left.
struct UploadPageTests {
    private let own = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
    private let theirs = SourceFacts(person: .theirs, kind: .sukrara)
    private let otherPhone = SourceFacts(person: .yours, kind: .sukrara)

    @Test func onlyOnesOwnGlucoseReadHereCanGoToASite() {
        #expect(own.sendLock == nil)
        #expect(SourceFacts(person: .yours, kind: .libreLinkUp).sendLock == nil)
        #expect(theirs.sendLock == .theirs)
        #expect(SourceFacts(person: .theirs, kind: .libreLinkUp).sendLock == .theirs)
        #expect(otherPhone.sendLock == .otherPhone)
        #expect(SourceFacts().sendLock == .noSource)
    }

    @Test func whatOnlyThePersonCanDoIsSaidFirst() {
        #expect(SendState.signIn.need == .connect)
        #expect(SendState.signInAgain.need == .connectAgain)
        #expect(SendState.beside("xDrip").need == .beside("xDrip"))
        #expect(SendState.beside("?").need == .beside(nil), "a site doesn't always say who")
        for state in [SendState.off, .sameAsSource, .waiting, .sent, .failing] { #expect(state.need == nil) }
        // nothing is asked for a place that is off, or that could get nothing now
        #expect(PlaceFacts(NightscoutUploadFacts(state: .signIn), own).need == nil)
        #expect(PlaceFacts(NightscoutUploadFacts(state: .signIn, isOn: true), own).need == .connect)
        #expect(PlaceFacts(NightscoutUploadFacts(state: .signIn, isOn: true), theirs).need == nil)
    }

    @Test func aFollowedPersonGoesToTidepoolOnlyByAChoiceOfItsOwn() {
        var facts = TidepoolFacts(isOn: true, isSignedIn: true)
        #expect(!facts.sends.followed, "never on by itself")
        #expect(facts.waitsForChoice(theirs) && facts.waitsForChoice(otherPhone))
        #expect(!facts.waitsForChoice(own))
        #expect(Words.sending(PlaceFacts(facts, theirs), now: .now) == "waits for your choice")
        facts.sends.followed = true
        #expect(!facts.waitsForChoice(theirs))
    }

    @Test func whatAServiceMaySendItselfHasItsSwitch() {
        var facts = TidepoolFacts()
        #expect(facts.service(own) == nil)
        let services: [(SourceKind, TidepoolFacts.Service, Bool)] = [
            (.libreLinkUp, .libreLinkUp, true), (.dexcomShare, .dexcom, true), (.nightscout, .nightscout, false),
            (.careLink, .careLink, false),
        ]
        for (kind, service, isOn) in services {
            #expect(facts.service(SourceFacts(person: .yours, kind: kind)) == service)
            #expect(facts.sends(service) == isOn, "as on Android (contracts/sources/outputs.json)")
            facts.sends.set(service, !isOn)
            #expect(facts.sends(service) == !isOn)
            facts.sends.set(service, isOn)
        }
        // turned on once, it can be turned off without that source too
        facts.sends.set(.nightscout, true)
        #expect(facts.service(own) == .nightscout)
    }

    @Test func aSiteWithoutEncryptionIsntAsked() {
        #expect(SiteTrouble("https://ns.example.org") == nil)
        #expect(SiteTrouble("ns.example.org/") == nil)
        #expect(SiteTrouble("http://ns.example.org") == .notSecure)
        #expect(SiteTrouble("http://192.168.1.20:1337") == .notSecure)
        #expect(SiteTrouble("not an address") == .notAnAddress)
        #expect(SiteTrouble("") == .notAnAddress)
    }

    @Test func everyStateHasItsWords() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        for example in UploadExample.allCases {
            let facts = example.facts(now: now)
            for source in [own, theirs, otherPhone, SourceFacts()] {
                for place in [
                    facts.nightscout.map { PlaceFacts($0, source) }, facts.tidepool.map { PlaceFacts($0, source) },
                ] {
                    guard let place else { continue }
                    #expect(!Words.sendingLine(place, now: now).isEmpty)
                    // what isn't done by itself is said, above the switch or under it
                    let isSaid = place.need != nil || place.waitsForChoice || Words.note(place, source) != nil
                    #expect(isSaid, "\(example) \(place.place) \(source)")
                    if let need = place.need {
                        #expect(!Words.title(need, place.place).isEmpty && !Words.text(need, place.place).isEmpty)
                    }
                }
            }
        }
    }

    @Test func settingsNamesWhereItGoes() {
        let now = Date.now
        let sent = UploadExample.sent.facts(now: now), off = UploadExample.off.facts(now: now)
        func others(_ facts: UploadsFacts, tidepool: Bool = true) -> [PlaceFacts] {
            [facts.nightscout.map { PlaceFacts($0, own) }, tidepool ? facts.tidepool.map { PlaceFacts($0, own) } : nil]
                .compactMap(\.self)
        }
        let libreView = LibreViewFacts()
        #expect(Words.apps(libreView, others(off), now: now) == Words.row(libreView, now: now))
        #expect(Words.apps(libreView, others(sent, tidepool: false), now: now).hasPrefix("Nightscout · "))
        let all = Words.apps(libreView, others(sent), now: now)
        #expect(all.contains("Nightscout") && all.contains("Tidepool") && !all.contains("LibreView"))
    }
}
