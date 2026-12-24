// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Sukrara's own colours, from the asset catalog (light, dark, and stronger with Increase Contrast). Everything else is
/// the system's.
extension Color {
    static let rapid = Color("Rapid")
    static let longActing = Color("LongActing")
    static let carbs = Color("Carbs")
    static let noteMark = Color("Note")
    static let low = Color("Low")
    static let good = Color("Good")
    static let caution = Color("Caution")
    /// The fill of the one prominent button: dark enough for white in dark mode too, which the accent isn't.
    static let prominent = Color("Prominent")
    /// A group on a plain page (home): grey on white, as Health's.
    static let group = Color(uiColor: .secondarySystemBackground)
    static let page = Color(uiColor: .systemBackground)
}
