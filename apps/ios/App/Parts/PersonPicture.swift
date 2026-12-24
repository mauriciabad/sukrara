// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// A person's picture: their initial on a colour, as Contacts does without a photo. Their own picture comes with the
/// logic.
struct PersonPicture: View {
    enum Look { case you, them }

    let name: String?
    var look = Look.them
    let side: CGFloat

    var body: some View {
        Group {
            if let initial = name?.first { Text(verbatim: String(initial)) } else { Image(systemName: "person.fill") }
        }
        .font(.system(size: side * 0.44, weight: .semibold))
        .foregroundStyle(.white)
        .frame(width: side, height: side)
        .background(
            LinearGradient(
                colors: look == .you ? [.tilePurple, .tileTeal] : [.tileOrange, .tileRed],
                startPoint: .topLeading, endPoint: .bottomTrailing),
            in: .circle
        )
        .accessibilityHidden(true)
    }
}
