// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore

extension SetTypeLook {
    /// The set's drawing (`Resources/SetLooks`, drawn by tools/looks); nil for an unknown id.
    static func picture(_ id: String?, mine: [MySet]) -> NSImage? {
        picture(look: PumpSets.set(id)?.look ?? mine.first { $0.id == id }?.look)
    }

    static func picture(look: String?) -> NSImage? {
        guard let look,
            let url = Bundle.module.url(forResource: look, withExtension: "svg", subdirectory: "SetLooks")
        else { return nil }
        return NSImage(contentsOf: url)
    }
}
