// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// A glucose sensor's drawing (Android's `SensorLook.drawable`; tools/looks): Resources/SensorLooks/<rawValue>.svg.
extension SensorLook {
    /// The drawing, sharp at any size (nil only if the resource is missing: the place stays empty, never a crash).
    @MainActor var image: NSImage? {
        if let cached = Self.cache[self] { return cached }
        guard let url = Bundle.module.url(forResource: rawValue, withExtension: "svg", subdirectory: "SensorLooks"),
            let image = NSImage(contentsOf: url)
        else { return nil }
        Self.cache[self] = image
        return image
    }

    @MainActor private static var cache: [SensorLook: NSImage] = [:]
}

/// The drawing beside a sensor's name (decorative: the name says which), 64 pt on top of its rows, 40 in a list. A sensor
/// the source doesn't name and the person hasn't chosen is `.other`, never a guess.
struct SensorLookImage: View {
    let look: SensorLook
    var size: CGFloat = 64
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    var body: some View {
        ZStack {
            if let image = look.image { Image(nsImage: image).resizable().interpolation(.high) }
        }
        .frame(width: size * scale, height: size * scale)
        .accessibilityHidden(true)
    }
}
