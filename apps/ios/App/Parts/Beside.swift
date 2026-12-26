// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// A row's picture beside its words. At the largest text sizes above them, as in iOS's own lists: beside a picture the
/// words had so little room that a time broke inside its "AM".
struct Beside<Content: View>: View {
    var spacing: CGFloat = 14
    @ViewBuilder let content: Content
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout =
            size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: spacing))
        layout { content }
    }
}
