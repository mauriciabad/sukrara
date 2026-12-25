// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// Each place that writes or counts an amount from outside, given one that can't be: it takes the largest there is. A place of
/// its own each: one that ends the app would hide the ones after it.
@Suite(.serialized) struct WrittenAmountsTests {
    let absurd = [1e300, -1e300, .infinity, .nan]

    @Test func aDose() { for x in absurd { _ = AmountText.exact(x) } }
    @Test func carbs() {
        for x in absurd { _ = AmountText.grams(x) }
        #expect(AmountText.grams(12.5) == "13")
    }
    @Test func activeInsulin() { for x in absurd { _ = PumpAmount.number(x) } }
    @Test func carbsInTheExport() {
        for x in absurd {
            let carbs = Treatment(id: "a", k: .carbs, a: x, t: 1_792_000_000, n: "", u: 1, o: .phone)
            _ = GlucoseCsv.write(
                readings: [], treatments: [carbs], from: .min, to: .max, zone: .gmt, generatedAt: 1_792_000_000)
        }
    }
    @Test func theTimeInsulinLasts() {
        for x in absurd {
            _ = PumpTimeLeft.insulin(units: x, dailyUnits: 30, ownEnd: nil, now: 1_792_000_000)
            _ = PumpTimeLeft.insulin(units: 100, dailyUnits: x, ownEnd: nil, now: 1_792_000_000)
        }
        #expect(PumpTimeLeft.insulin(units: 60, dailyUnits: 30, ownEnd: nil, now: 0) == 172_800)
    }
    @Test func theTimeABatteryLasts() {
        let now: Int64 = 1_792_000_000
        for x in absurd {
            for last in [now, now - 600] {
                _ = PumpTimeLeft.battery([(last, x)], now: now, charging: false, typicalH: 48)
                _ = PumpTimeLeft.battery(
                    [(now - 40_000, 1e300), (last, x)], now: now, charging: false, typicalH: 48)
            }
        }
        #expect(PumpTimeLeft.battery([(now - 600, 50)], now: now, charging: false, typicalH: 48) == 85_800)
    }
}
