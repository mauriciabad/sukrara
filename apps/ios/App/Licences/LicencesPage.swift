// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The licences of others' code in the app, as they ask to be shown.
struct LicencesPage: View {
    /// One each, for a text this long isn't drawn at once.
    @State private var parts: [String] = []

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 24) {
                ForEach(Array(parts.enumerated()), id: \.offset) { i, part in
                    if i > 0 { Divider() }
                    Text(verbatim: part).font(.footnote).textSelection(.enabled)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding()
        }
        .navigationTitle("Licenses")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            let text = Bundle.main.url(forResource: "Licences", withExtension: "txt")
                .flatMap { try? String(contentsOf: $0, encoding: .utf8) }
            // between the libraries, and within what one licence covers
            parts = (text ?? "").components(separatedBy: "\n----------------------------------------\n")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        }
    }
}
