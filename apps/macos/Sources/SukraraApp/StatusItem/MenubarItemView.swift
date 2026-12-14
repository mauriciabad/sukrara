// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The status item's title and picture as the menu bar draws them (the same attributed string, arrow and picture, in
/// the button's order): the Settings previews and the snapshots.
struct MenubarItemView: View {
    let title: MenubarTitle

    var body: some View {
        let leading = MenubarPicture.leading(title)
        HStack(spacing: 3) {
            if leading { picture }
            let text = StatusItemController.attributed(title)
            if text.length > 0 {
                HStack(spacing: 2) {
                    Text(AttributedString(text))
                    if let arrow = MenubarPicture.arrowImage(title) { image(arrow) }
                    if let iob = StatusItemController.iobText(title) { Text(AttributedString(iob)) }
                }
            }
            if !leading { picture }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title.accessibilityLabel)
    }

    @ViewBuilder private var picture: some View {
        if let img = StatusItemController.image(title) { image(img) }
    }

    private func image(_ img: NSImage) -> some View {
        Image(nsImage: img).renderingMode(img.isTemplate ? .template : .original)
    }
}
