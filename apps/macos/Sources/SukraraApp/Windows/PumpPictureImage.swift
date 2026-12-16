// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore

/// An insulin pump's drawing (Android's `PumpPicture.drawable`; tools/looks): Resources/PumpLooks/<rawValue>.svg, or the
/// infusion sets' for one worn on the skin.
extension PumpPicture {
    /// The drawing, sharp at any size (nil only if the resource is missing: the place stays empty, never a crash).
    @MainActor var image: NSImage? {
        if let cached = Self.cache[self] { return cached }
        guard
            let url = Bundle.module.url(
                forResource: rawValue, withExtension: "svg", subdirectory: fromSet ? "SetLooks" : "PumpLooks"),
            let image = NSImage(contentsOf: url)
        else { return nil }
        Self.cache[self] = image
        return image
    }

    @MainActor private static var cache: [PumpPicture: NSImage] = [:]
}
