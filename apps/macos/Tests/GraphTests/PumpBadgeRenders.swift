// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// Pictures of the badge stack and the dent for a person to look at (not a test of pixels): with `PUMP_BADGE_OUT=<dir>`
/// set, the made-up day with 1 to 4 items, a late set, low insulin, a low battery, charging and a pod, on the menu bar
/// card and the 332×138 widget, light and dark.
@Suite struct PumpBadgeRenders {
    static let out = ProcessInfo.processInfo.environment["PUMP_BADGE_OUT"]

    typealias Part = PumpCard.Part
    static let cases: [(String, [Part])] = [
        (
            "4 items · 780G",
            [
                Part(kind: .site, look: .set, days: 3), Part(kind: .insulin, units: 112, leftS: 2 * 86_400 + 3600),
                Part(kind: .battery, pct: 80, leftS: 4 * 86_400 + 7200),
            ]
        ),
        (
            "late set, low insulin",
            [
                Part(kind: .site, look: .set, days: -1), Part(kind: .insulin, units: 18, leftS: 9 * 3600),
                Part(kind: .battery, pct: 80, leftS: 4 * 86_400),
            ]
        ),
        (
            "low battery, set due",
            [
                Part(kind: .site, look: .set, days: 0), Part(kind: .insulin, units: 112, leftS: 2 * 86_400),
                Part(kind: .battery, pct: 12, leftS: 10 * 3600, alarm: .warning),
            ]
        ),
        (
            "charging",
            [
                Part(kind: .site, look: .set, days: 2), Part(kind: .insulin, units: 112, leftS: 2 * 86_400),
                Part(kind: .battery, pct: 40, charging: true),
            ]
        ),
        ("pod (Omnipod)", [Part(kind: .site, look: .pod, days: 1), Part(kind: .insulin, atLeast: 50)]),
        ("2 items · insulin only", [Part(kind: .insulin, units: 112, leftS: 2 * 86_400)]),
        ("1 item · the sensor only", []),
    ]

    static func image(_ surface: CardSurface, _ size: CGSize, _ parts: [Part], dark: Bool) -> CGImage? {
        var card = PumpDayScene.card(["less"])
        card.parts = parts
        let now = TimeInterval(PumpDayScene.now)
        let data = CardData(
            readings: PumpDayScene.readings(), marks: PumpDayScene.marks(),
            sensor: SensorInfo(start: now - 3 * 86_400, end: now + 11 * 86_400 + 3600, warmupEnd: now - 3 * 86_400),
            now: now, pump: card)
        return GlucoseCard.image(
            surface: surface, size: size, config: GraphConfig(), data: data, unit: .mgdl, dark: dark, scale: 3,
            words: .en)
    }

    @Test(.enabled(if: out != nil)) func pictures() {
        for dark in [false, true] {
            let theme = dark ? "dark" : "light"
            let panel = CGSize(width: 380, height: 260), small = CGSize(width: 332, height: 138)
            let panels = Self.cases.compactMap { c in
                Self.image(.menubarCard, panel, c.1, dark: dark).map { ($0, panel, c.0) }
            }
            PumpChartRenders.paste(panels, vertical: true, dark: dark, name: "mac-badges-panel-\(theme)")
            let smalls = Self.cases.compactMap { c in
                Self.image(.widgetCombined, small, c.1, dark: dark).map { ($0, small, c.0) }
            }
            PumpChartRenders.paste(smalls, vertical: true, dark: dark, name: "mac-badges-widget-\(theme)")
        }
    }
}
