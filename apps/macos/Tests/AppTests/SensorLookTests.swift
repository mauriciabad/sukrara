// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import Testing

@testable import SukraraApp

/// Every sensor has its drawing in the resource bundle, drawn on a clear ground.
@MainActor @Suite struct SensorLookTests {
    @Test func everyLookIsDrawn() throws {
        for look in SensorLook.allCases {
            let image = try #require(look.image, "\(look): no \(look.rawValue).svg")
            let side = 64
            let bitmap = try #require(
                NSBitmapImageRep(
                    bitmapDataPlanes: nil, pixelsWide: side, pixelsHigh: side, bitsPerSample: 8, samplesPerPixel: 4,
                    hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0))
            NSGraphicsContext.saveGraphicsState()
            NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: bitmap)
            image.draw(in: NSRect(x: 0, y: 0, width: side, height: side))
            NSGraphicsContext.restoreGraphicsState()
            #expect(bitmap.colorAt(x: side / 2, y: side / 2)?.alphaComponent == 1, "\(look): the middle is empty")
            #expect(bitmap.colorAt(x: 0, y: 0)?.alphaComponent == 0, "\(look): a corner isn't clear")
        }
    }
}
