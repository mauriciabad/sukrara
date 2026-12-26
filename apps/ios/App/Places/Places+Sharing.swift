// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("sharing", …)] }`.

/// Sharing, the rest: on the screens.
enum SharingPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "howYouAppear", .at(.profile), title: "How You Appear", line: "Your name and picture for the others",
                mark: .symbol("person.crop.circle.fill"), colour: .tileTeal,
                inside: ["Your Name", .sharing("Shape"), .sharing("Colours")]
            ) { HowYouAppearView() },
            SettingsRow(
                "backup", .at(.backup), title: "Backup", line: "\(Words.backup(model.sharing))",
                mark: .symbol("rectangle.stack.fill"), colour: .tileNavy,
                inside: [
                    .sharing("iCloud Keychain"), .sharing("Make a Recovery Code"), .sharing("Bring Followers Here"),
                    .sharing("List of Followers"),
                ]
            ) { BackupView() },
        ]
    }

    static let finds: [SettingsPage: [LocalizedStringResource]] = [
        .alerts: [.sharing("Tell My Followers")], .sharing: [.sharing("Past Followers"), .sharing("Upload Interval")],
    ]

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "unanswered": AnyView(
                    NavigationStack(path: .constant([AlertsPage.noAnswer])) { AlertsView() }),
                "recoveryCode": AnyView(
                    NavigationStack { BackupView() }.sheet(isPresented: .constant(true)) { RecoveryCodeSheet() }),
                "bring": AnyView(NavigationStack { BringFollowersView() }),
                "pastFollowers": AnyView(NavigationStack { PastFollowersView() }),
                "uploadInterval": AnyView(NavigationStack { UploadIntervalView() }),
            ]
        }
    #endif
}
