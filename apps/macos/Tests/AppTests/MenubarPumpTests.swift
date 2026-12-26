// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraGraph

/// Active insulin beside the glucose in the menu bar (`pump.iobBeside`, docs/50 "the Mac menu bar"): glucose alone by
/// default; with the setting "124 2.4u", after the value, its arrow and its sparkline, struck while the pump data is
/// old, gone once lost; VoiceOver hears it after the value's sentence.
@Suite struct MenubarPumpTests {
    let clock = FakeClock()

    func title(
        _ mgdl: Double = 124, pumpAge: Int64? = 60, iob: Double = 2.4, style: MenubarStyle = .init(pumpIob: true)
    ) -> MenubarTitle {
        let now = clock.now.timeIntervalSince1970
        let readings = stride(from: 180.0, through: 0, by: -5).map {
            GraphReading(t: now - (1 + $0) * 60, v: mgdl + $0 / 4, rate: 0.2)
        }
        let pump = pumpAge.map {
            PumpCard(t: Int64(now) - $0, iob: iob, rate: 0.85, stale: 600, lost: 3600)
        }
        let data = CardData(readings: readings, now: now, pump: pump)
        return MenubarTitle.of(
            look: GlucoseCard.face(data, unit: .mgdl, surface: .menubarTitle), data: data, config: GraphConfig(),
            style: style,
            spoken: GlucoseCard.accessibilityLabel(data, unit: .mgdl, surface: .menubarTitle, config: GraphConfig()),
            alerts: .idle, reason: nil)
    }

    @Test func glucoseAloneByDefault() {
        let t = title(style: MenubarStyle())
        #expect(t.iob == nil)
        #expect(!MenubarPicture.parts(t).contains(.iob))
        #expect(!t.text.contains("u"))
    }

    @Test func activeInsulinAfterTheValueWhenChosen() {
        let t = title()
        #expect(t.iob == "\(here("2.4"))u" && !t.iobStruck)
        #expect(t.text.hasSuffix(" \(here("2.4"))u"))
        #expect(t.accessibilityLabel.hasSuffix(". Active insulin \(here("2.4")) units"))
        // last in the picture, after the arrow and the sparkline (they are the glucose's)
        #expect(MenubarPicture.parts(t) == [.mark, .spark, .iob])
        #expect(MenubarPicture.size(t).width > MenubarPicture.size(title(style: MenubarStyle())).width)
    }

    @Test func oldIsStruckAndLostIsGone() {
        let old = title(pumpAge: 22 * 60)
        #expect(old.iob == "\(here("2.4"))u" && old.iobStruck)
        #expect(old.accessibilityLabel.contains("old pump data"))
        let lost = title(pumpAge: 2 * 3600)
        #expect(lost.iob == nil)
        #expect(title(pumpAge: nil).iob == nil, "no pump")
    }

    /// With the sparkline on the left the picture goes before the title: active insulin is written after the arrow.
    @Test func everyLayoutPutsItLast() {
        for trend in MenubarStyle.Trend.allCases {
            for value in MenubarStyle.Value.allCases {
                let t = title(value == .pill ? 50 : 124, style: MenubarStyle(value: value, trend: trend, pumpIob: true))
                if MenubarPicture.leading(t) {
                    #expect(!MenubarPicture.parts(t).contains(.iob), "\(trend) \(value)")
                    #expect(
                        StatusItemController.buttonTitle(t).string.hasSuffix(" \(here("2.4"))u"),
                        "\(trend) \(value)")
                } else {
                    #expect(MenubarPicture.parts(t).last == .iob, "\(trend) \(value)")
                    #expect(StatusItemController.iobText(t) == nil, "\(trend) \(value)")
                }
                for dark in [false, true] {
                    #expect(MenubarPicture.cgImage(t, dark: dark) != nil, "\(trend) \(value) \(dark)")
                }
            }
        }
    }

    @Test func styleReadsTheStoredSwitch() {
        let store = InMemorySettingsStore()
        #expect(!MenubarStyle(store: store).pumpIob)
        for shown in ["after", "first"] {
            store.set(shown, for: MacSettings.menubarPumpIob)
            #expect(MenubarStyle(store: store).pumpIob)
        }
    }

    @Test func glanceFollowsThePumpCard() {
        let p = PumpCard(t: 1000, iob: -0.3, rate: nil, stale: 600, lost: 3600)
        let g = GlucoseCard.pumpGlance(p, now: 1060, words: .en)!
        #expect(g.beside == "\u{2212}0.3u" && g.fresh == .live)
        #expect(g.spoken == "Active insulin -0.3 units")
        #expect(GlucoseCard.pumpGlance(p, now: 1700, words: .en)!.struck)
        #expect(GlucoseCard.pumpGlance(p, now: 4700, words: .en)!.beside == nil)
        #expect(GlucoseCard.pumpGlance(nil, now: 0) == nil)
    }
}
