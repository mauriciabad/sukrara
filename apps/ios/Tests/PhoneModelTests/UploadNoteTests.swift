// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// Home's quiet word about an upload: said when a doctor would miss something, and once.
@Suite struct UploadNoteTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)

    init() { AppLanguage.forced = .en }

    private func notes(_ scene: LibreViewScene) -> [UploadNote] { scene.facts(reads: true, now: now).notes }

    @Test func onlyWhatADoctorWouldMissIsSaid() {
        for scene in LibreViewScene.allCases {
            switch scene {
            case .behind: #expect(notes(scene).map(\.what) == [.behind(since: now.addingTimeInterval(-5 * 3600))])
            case .earlier: #expect(notes(scene).map(\.what) == [.waits(until: now.addingTimeInterval(-600))])
            // LibreLinkUp has nothing new either: the person's own glucose stands still
            case .stopped: #expect(notes(scene).map(\.what) == [.stopped(since: now.addingTimeInterval(-900))])
            default: #expect(notes(scene).isEmpty, "\(scene)")
            }
        }
        // the internet missing mends itself: Android's uploader gives no `behind` for it, whatever the page says
        var offline = LibreViewScene.behind.facts(reads: true, now: now)
        (offline.behind, offline.trouble) = (nil, .offline)
        #expect(offline.notes.isEmpty)
        // somebody else uploads, or the password is refused: the doctor misses it all the same
        var other = LibreViewScene.other.facts(reads: true, now: now)
        other.behind = now.addingTimeInterval(-3 * 3600)
        #expect(other.notes.count == 1)
    }

    @Test func hiddenItStaysAwayUntilThereIsNews() {
        var hidden = UploadNote.Hidden()
        let stall = UploadNote(place: .libreView, what: .behind(since: now))
        let waits = UploadNote(place: .libreView, what: .waits(until: now))
        #expect(UploadNote.first([stall, waits], hidden: hidden, isAlerting: false) == stall)
        hidden.hide(stall)
        #expect(UploadNote.first([stall, waits], hidden: hidden, isAlerting: false) == waits)
        hidden.hide(waits)
        // as it is kept over a restart
        hidden = UploadNote.Hidden(rawValue: hidden.rawValue)
        #expect(UploadNote.first([stall, waits], hidden: hidden, isAlerting: false) == nil)
        let another = UploadNote(place: .libreView, what: .behind(since: now.addingTimeInterval(86_400)))
        let sooner = UploadNote(place: .libreView, what: .waits(until: now.addingTimeInterval(-60)))
        let later = UploadNote(place: .libreView, what: .waits(until: now.addingTimeInterval(60)))
        #expect(UploadNote.first([another], hidden: hidden, isAlerting: false) == another)
        #expect(UploadNote.first([sooner], hidden: hidden, isAlerting: false) == nil)
        #expect(UploadNote.first([later], hidden: hidden, isAlerting: false) == later)
        #expect(!hidden.has(UploadNote(place: .tidepool, what: .behind(since: now))), "each place has its own")
        #expect(UploadNote.Hidden(rawValue: "odd;a=b=c;=;x=") == UploadNote.Hidden())
    }

    @Test func noQuestionWhileAnAlertRings() {
        let waits = UploadNote(place: .libreView, what: .waits(until: now))
        let stall = UploadNote(place: .libreView, what: .behind(since: now))
        #expect(UploadNote.first([waits], hidden: .init(), isAlerting: true) == nil)
        #expect(UploadNote.first([waits, stall], hidden: .init(), isAlerting: true) == stall)
    }

    @Test func itIsWordedAsOnAndroid() {
        let stall = UploadNote(place: .libreView, what: .behind(since: now.addingTimeInterval(-86_400)))
        #expect(Words.title(stall) == "LibreView isn't getting your glucose")
        #expect(Words.line(stall, now: now).hasPrefix("Nothing since yesterday at "))
        let waits = UploadNote(place: .libreView, what: .waits(until: now))
        #expect(Words.title(waits) == "Earlier glucose not sent to LibreView")
    }
}
