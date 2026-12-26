// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// A settings row's icon: a white mark on a coloured tile, as iOS's Settings has them. Only there and in the first start's
/// lists; everywhere else a mark stands bare.
struct IconTile: View {
    enum Mark: Hashable {
        case symbol(String)
        /// Sukrara's own icon of a thing on the card (sensor, pump, pen, an alert level).
        case own(String)
        /// A service of someone else's: its first letter. Its logo is its maker's, and an app in the App Store shows none
        /// (docs/20-publishing.md "iPhone: the App Store").
        case letter(String)
    }

    let mark: Mark
    let colour: Color
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 30

    var body: some View {
        Group {
            switch mark {
            case .symbol(let name): Image(systemName: name).font(.system(size: side * 0.52, weight: .medium))
            case .own(let name): Image(name).resizable().scaledToFit().frame(width: side * 0.7, height: side * 0.7)
            case .letter(let letter):
                Text(verbatim: letter).font(.system(size: side * 0.56, weight: .bold, design: .rounded))
            }
        }
        .foregroundStyle(.white)
        .frame(width: side, height: side)
        .background(colour, in: .rect(cornerRadius: side * 0.26))
        .accessibilityHidden(true)
    }
}

/// The tiles' colours: white on each has at least 4.5:1, in light and dark.
extension ShapeStyle where Self == Color {
    static var tileRed: Color { Color(red: 0.788, green: 0.145, blue: 0.169) }
    static var tileGreen: Color { Color(red: 0.086, green: 0.478, blue: 0.204) }
    static var tileTeal: Color { Color(red: 0, green: 0.439, blue: 0.541) }
    static var tileNavy: Color { Color(red: 0.043, green: 0.18, blue: 0.369) }
    static var tileBlue: Color { Color(red: 0.102, green: 0.384, blue: 0.839) }
    static var tilePurple: Color { Color(red: 0.427, green: 0.271, blue: 0.769) }
    static var tileOrange: Color { Color(red: 0.651, green: 0.353, blue: 0) }
    static var tileGrey: Color { Color(red: 0.42, green: 0.42, blue: 0.447) }
    static var tileMagenta: Color { Color(red: 0.561, green: 0.169, blue: 0.69) }
    static var tileRust: Color { Color(red: 0.702, green: 0.251, blue: 0.039) }
    static var tileDarkRed: Color { Color(red: 0.549, green: 0.082, blue: 0.094) }
}
