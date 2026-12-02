// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The status item's title and picture as the menu bar draws them (the same attributed string and picture): the
/// Settings previews and the snapshots.
struct MenubarItemView: View {
    let title: MenubarTitle

    var body: some View {
        HStack(spacing: 3) {
            let text = StatusItemController.attributed(title)
            if text.length > 0 { Text(AttributedString(text)) }
            if let image = StatusItemController.image(title) {
                Image(nsImage: image).renderingMode(image.isTemplate ? .template : .original)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title.accessibilityLabel)
    }
}
