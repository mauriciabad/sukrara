// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Sukrara's own colours, from the asset catalog (light, dark, and stronger with Increase Contrast). Everything else is
/// the system's.
extension ShapeStyle where Self == Color {
    static var rapid: Color { Color("Rapid") }
    static var longActing: Color { Color("LongActing") }
    static var carbs: Color { Color("Carbs") }
    /// The words on a button tinted with it: 4.5:1 there.
    static var carbsText: Color { Color("CarbsText") }
    static var noteMark: Color { Color("Note") }
    static var low: Color { Color("Low") }
    static var good: Color { Color("Good") }
    static var caution: Color { Color("Caution") }
    /// The fill of the one prominent button: dark enough for white in dark mode too, which the accent isn't.
    static var prominent: Color { Color("Prominent") }
    /// A group on a plain page (home): grey on white, as Health's.
    static var group: Color { Color(uiColor: .secondarySystemBackground) }
    static var page: Color { Color(uiColor: .systemBackground) }
}
