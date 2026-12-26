// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("sending", …)] }`.

/// Sending to LibreView, Nightscout and Tidepool: on the screens.
enum SendingPlaces: Places {
    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        let isAlerting = !model.alerts.active.isEmpty
        let door = model.doors.sending
        guard let note = UploadNote.first(model.uploadNotes, hidden: door.hidden, isAlerting: isAlerting) else {
            return []
        }
        return [HomeCard("upload") { UploadOnHome(note: note, now: now) }]
    }

    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [.apps: [.sending("Upload to Nightscout"), .sending("Upload to Tidepool")]]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            func page(
                _ place: UploadPlace, _ example: UploadExample,
                _ source: SourceFacts = .init(person: .yours, kind: .sensor, pairing: .paired)
            ) -> AnyView { AnyView(UploadPicture(place: place, example: example, source: source)) }
            return [
                "nightscoutOff": page(.nightscout, .off),
                "nightscoutSent": page(.nightscout, .sent),
                "nightscoutBeside": page(.nightscout, .beside),
                "nightscoutRefused": page(.nightscout, .refused),
                "nightscoutSameSite": page(.nightscout, .sameSite, .init(person: .yours, kind: .nightscout)),
                "nightscoutOffline": page(.nightscout, .offline),
                "nightscoutTheirs": page(.nightscout, .off, .init(person: .theirs, kind: .sukrara)),
                "nightscoutConnect": AnyView(NavigationStack { NightscoutConnectPage(address: "") {} }),
                "tidepoolOff": page(.tidepool, .off),
                "tidepoolSent": page(.tidepool, .sent),
                "tidepoolSignedOut": page(.tidepool, .refused),
                "tidepoolFollowed": page(.tidepool, .waiting, .init(person: .theirs, kind: .sukrara)),
                "tidepoolBesideLibreView": page(.tidepool, .sent, .init(person: .yours, kind: .libreLinkUp)),
                "tidepoolSignIn": AnyView(NavigationStack { TidepoolSignInPage(email: "") {} }),
            ]
        }
    #endif
}
