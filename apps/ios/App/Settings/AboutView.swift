// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Settings › About: which version this is, where it comes from, what it does with your data, and the licences of what is in it.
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
                NavigationLink {
                    WriteReportPage(kind: .problem)
                } label: {
                    TitleAndLine(
                        .settings("Report a Problem"), .settings("Something doesn't work, or you have a question"))
                }
            }
            Section {
                Link(destination: URL(string: "https://sukrara.mauri.app")!) { Text("Website") }
                Link(destination: URL(string: "https://sukrara.mauri.app/privacy")!) {
                    TitleAndLine(
                        .settings("Privacy Policy"), .settings("What stays on this iPhone, and what is sent where"))
                }
                Link(destination: URL(string: "https://github.com/mauriciabad/sukrara")!) { Text("Source Code") }
                NavigationLink("Licenses") { LicencesPage() }
            } footer: {
                Text(
                    "Sukrara isn't a medical device: values can be wrong, late or missing, and alerts may not ring. Check your sensor's app or a meter, and ask your doctor, before you decide on a treatment."
                )
            }
        }
        .navigationTitle("About")
        .navigationBarTitleDisplayMode(.inline)
    }
}
