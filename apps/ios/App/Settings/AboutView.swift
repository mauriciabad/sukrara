// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › About: which version this is, where it comes from, and the licences of what is in it.
struct AboutView: View {
    private func info(_ key: String) -> String { Bundle.main.object(forInfoDictionaryKey: key) as? String ?? "" }

    var body: some View {
        List {
            Section {
                LabeledContent("Version") {
                    Text(verbatim: "\(info("CFBundleShortVersionString")) (\(info("CFBundleVersion")))")
                        .textSelection(.enabled)
                }
            }
            Section {
                Link(destination: URL(string: "https://sukrara.mauri.app")!) { Text("Website") }
                Link(destination: URL(string: "https://github.com/mauriciabad/sukrara")!) { Text("Source Code") }
                NavigationLink("Licenses") { LicencesPage() }
            }
        }
        .navigationTitle("About")
        .navigationBarTitleDisplayMode(.inline)
    }
}
