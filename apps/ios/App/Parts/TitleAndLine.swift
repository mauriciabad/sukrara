// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The label of a row that is a link: its title, a line under it. A `Toggle`, a `Picker` or a `LabeledContent` puts two bare
/// texts so by itself; a `NavigationLink` or a `Link` puts them side by side.
struct TitleAndLine: View {
    let title: Text
    let line: Text

    init(_ title: LocalizedStringResource, _ line: LocalizedStringResource) {
        (self.title, self.line) = (Text(title), Text(line))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            title
            line.font(.subheadline).foregroundStyle(Color.secondary)
        }
        .multilineTextAlignment(.leading)
    }
}
