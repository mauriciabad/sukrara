// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AuthenticationServices
import SukraraCore
import SwiftUI

/// CareLink's sign-in: the country, who should use which account, and Medtronic's own page in the browser's sheet, which takes the
/// password. Sukrara gets only its answer.
struct CareLinkForm: View {
    let whose: Whose
    let isWorking: Bool
    let signIn: (SourceLogin) -> Void
    @Environment(\.webAuthenticationSession) private var browser
    @State private var isUS = CareLink.isUS(CareLinkForm.here)

    private static var here: String { Locale.current.region?.identifier ?? "ES" }

    var body: some View {
        StartPage(
            title: Text(.careLink("Sign in to MiniMed CareLink")),
            line: Text(
                .careLink(
                    "On Medtronic's own page: Sukrara never sees the password. MiniMed Mobile sends the pump's glucose there, and Sukrara reads it about 2 minutes late, with the boluses and meals given on the pump."
                ))
        ) {
            Section {
                Picker(selection: $isUS) {
                    Text(.careLink("Outside the US")).tag(false)
                    Text(.careLink("United States")).tag(true)
                } label: {
                    Text(.careLink("Account From"))
                }
            }
            Section {
                note(
                    "person.badge.key",
                    String(
                        localized: .careLink(
                            "Use a login that no other device or app uses: CareLink keeps one sign-in per login, and a new one ends the one before."
                        )))
                if whose == .theirs {
                    note(
                        "person.2",
                        String(
                            localized: .careLink(
                                "Use a care partner account just for Sukrara. They add it in MiniMed Mobile: Sync to CareLink › Manage Care Partners."
                            )))
                } else {
                    note(
                        "iphone",
                        String(
                            localized: .careLink(
                                "Sukrara already runs on your other phone with this pump? Follow that phone instead: it needs no second sign-in."
                            )))
                }
            } footer: {
                Text(verbatim: Words.careLinkNote)
            }
            LateNote()
        } buttons: {
            Button {
                signIn(.careLink(country: country) { await open($0) })
            } label: {
                MainLabel(title: "\(String(localized: .careLink("Go to CareLink")))", isWorking: isWorking)
            }
            .mainButton()
        }
    }

    /// CareLink has two clouds, and any country of the right one finds it: this iPhone's own if it is there.
    private var country: String {
        if isUS { return CareLink.isUS(Self.here) ? Self.here : "US" }
        return CareLink.isUS(Self.here) ? "ES" : Self.here
    }

    private func note(_ symbol: String, _ text: String) -> some View {
        Label {
            Text(verbatim: text)
        } icon: {
            Image(systemName: symbol).foregroundStyle(.secondary)
        }
    }

    /// nil: closed. A session of its own each time: another account's page isn't signed in already.
    private func open(_ page: URL) async -> URL? {
        try? await browser.authenticate(
            using: page, callback: .customScheme(CareLink.scheme), preferredBrowserSession: .ephemeral,
            additionalHeaderFields: [:])
    }
}
