// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraApp

@Suite struct MenubarTitleTests {
    let clock = FakeClock()

    func title(
        minutesAgo: Double?, mgdl: Double = 112, rate: Double? = -1.2, alerts: AlertUIState = .idle,
        sensor: SensorInfo? = nil
    ) -> MenubarTitle {
        let now = clock.now.timeIntervalSince1970
        let readings = minutesAgo.map { [GraphReading(t: now - $0 * 60, v: mgdl, rate: rate)] } ?? []
        let data = CardData(readings: readings, sensor: sensor, now: now)
        return MenubarTitle.of(
            look: GlucoseCard.face(data, unit: .mgdl, surface: .menubarTitle), data: data, config: GraphConfig(),
            spoken: GlucoseCard.accessibilityLabel(data, unit: .mgdl, surface: .menubarTitle, config: GraphConfig()),
            alerts: alerts,
            reason: nil)
    }

    func engineState(_ input: AlertInput) -> AlertUIState {
        var engine = AlertEngine(context: AlertContext())
        _ = engine.handle(input, at: clock.now)
        return engine.uiState(at: clock.now)
    }

    @Test func freshValueWithArrow() {
        let t = title(minutesAgo: 1)
        #expect(t.text == "112 ↘" && !t.strike && !t.muted)
        #expect(t.accessibilityLabel.contains("112"))
    }

    /// Same trend, same arrow on every text place: the menu bar title and the alert title write the arrow of
    /// contracts/trend/bands.json for each band (the card draws it from the same `TrendAngle`).
    @Test func everyTextPlaceWritesTheFixtureArrow() throws {
        let url = Contracts.url("trend/bands.json")
        let root = try #require(try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let cases = try #require(root["arrows"] as? [[String: Any]])
        #expect(cases.count == 8)
        let now = clock.now.timeIntervalSince1970
        for c in cases {
            let band = (c["band"] as? NSNumber)?.intValue
            let rate = band.map { Double($0) * 0.5 }
            let want = try #require(c["text"] as? String)
            let data = CardData(
                readings: [GraphReading(t: now - 30, v: 64, rate: rate, band: band)], sensor: nil, now: now)
            let menubar = MenubarTitle.of(
                look: GlucoseCard.face(data, unit: .mgdl, surface: .menubarTitle), spoken: "", alerts: .idle,
                reason: nil)
            #expect(menubar.text == "64 \(want)", "menu bar, band \(String(describing: band))")
            let firing = AlertFiring(
                id: "a", kind: .low, at: clock.now,
                reading: GlucoseSample(at: clock.now, mgdl: 64, rate: rate, band: band),
                threshold: 70, n: 1, treated: 0)
            #expect(
                AlertText(language: .en).body(firing, now: clock.now) == "64 mg/dL \(want)",
                "alert, band \(String(describing: band))")
        }
    }

    /// Every ink the title can have: each range's and the grey.
    static let inks: [MenubarTitle.Tint] = RangeState.allCases.map { .range($0) } + [.grey]

    /// #8: the title keeps its colour but every ink passes 4.5:1 on every bar it can be drawn on, light or dark, plain or
    /// over a wallpaper (the system orange was about 2.2:1 and the red 3.6:1 on a light bar).
    @Test func inksAreReadableOnLightAndDarkBars() throws {
        for tint in Self.inks {
            for dark in [false, true] {
                let ink = try #require(MenubarInk.rgb(tint, dark: dark))
                for g in dark ? MenubarInk.darkBars : MenubarInk.lightBars {
                    let ratio = MenubarInk.contrast(ink, (g, g, g))
                    #expect(ratio >= MenubarInk.minContrast, "\(tint) on \(dark ? "dark" : "light") \(g): \(ratio)")
                }
            }
        }
        #expect(MenubarInk.contrast((1, 0.584, 0), (1, 1, 1)) < MenubarInk.minContrast, "systemOrange on white")
        #expect(MenubarInk.rgb(.plain, dark: false) == nil && MenubarInk.rgb(.plain, dark: true) == nil)
    }

    /// #257: a value's ink is its range's colour on the card: the very colour where that reads on the bar (276, very
    /// high, on a dark bar: the card's #FF7A45, not the old system orange), else the nearest deeper / paler shade of it.
    @Test func inksAreTheCardsRangeColours() throws {
        func near(_ a: MenubarInk.RGB, _ b: MenubarInk.RGB) -> Bool {
            abs(a.r - b.r) < 0.002 && abs(a.g - b.g) < 0.002 && abs(a.b - b.b) < 0.002
        }
        for dark in [false, true] {
            for r in RangeState.allCases {
                let card = MenubarInk.card(r, dark: dark)
                let ink = try #require(MenubarInk.rgb(.range(r), dark: dark))
                let bars = dark ? MenubarInk.darkBars : MenubarInk.lightBars
                let readsAsIs = bars.allSatisfy { MenubarInk.contrast(card, ($0, $0, $0)) >= MenubarInk.minContrast }
                if readsAsIs {
                    #expect(near(ink, card), "\(r) \(dark ? "dark" : "light"): the card's colour as it is")
                } else {
                    // the same hue: every channel moved the same share of the way to black / white
                    let t = dark ? (ink.r - card.r) / (1 - card.r) : 1 - ink.r / card.r
                    let back: MenubarInk.RGB =
                        dark
                        ? (card.r + (1 - card.r) * t, card.g + (1 - card.g) * t, card.b + (1 - card.b) * t)
                        : (card.r * (1 - t), card.g * (1 - t), card.b * (1 - t))
                    #expect(t > 0 && t < 0.5 && near(ink, back), "\(r) \(dark ? "dark" : "light"): \(t)")
                }
            }
        }
        #expect(near(try #require(MenubarInk.rgb(.range(.veryHigh), dark: true)), (1, 0x7A / 255.0, 0x45 / 255.0)))
    }

    /// The status item resolves the ink from the appearance the bar draws in (the button's), never one for both.
    @Test func theInkFollowsTheBarsAppearance() throws {
        for tint in Self.inks {
            let color = try #require(StatusItemController.color(tint))
            for (name, dark) in [(NSAppearance.Name.aqua, false), (.darkAqua, true)] {
                var got: NSColor?
                try #require(NSAppearance(named: name)).performAsCurrentDrawingAppearance {
                    got = color.usingColorSpace(.sRGB)
                }
                let want = try #require(MenubarInk.rgb(tint, dark: dark))
                let c = try #require(got)
                #expect(abs(c.redComponent - want.r) < 0.01 && abs(c.greenComponent - want.g) < 0.01)
                #expect(abs(c.blueComponent - want.b) < 0.01, "\(tint) \(name.rawValue)")
            }
        }
        #expect(StatusItemController.color(.plain) == nil)
    }

    @Test func staleValueIsStruck() {
        let t = title(minutesAgo: 10)
        #expect(t.strike && t.text.hasPrefix("112"))
    }

    @Test func oldValueIsHidden() {
        let t = title(minutesAgo: 30)
        #expect(t.text == GlucoseCard.noValueText)
    }

    @Test func muteAllShowsTheBellAndSaysSo() {
        let t = title(minutesAgo: 1, alerts: engineState(.muteAll(until: clock.now.addingTimeInterval(600))))
        #expect(t.muted && t.accessibilityLabel.contains("Alerts muted"))
        #expect(t.tooltip.contains("Alerts muted · 10 min left"))
    }

    /// *Arrow style › Stacked arrows* (#295): the mark carries the style, the text arrow and the words stay the band's,
    /// and the title keeps its width when steady draws nothing (the menu bar doesn't shift).
    @Test func stackedArrowsKeepTheTextAndTheWidth() {
        let now = clock.now.timeIntervalSince1970
        var config = GraphConfig()
        config.arrows = .stacked
        func stacked(_ rate: Double) -> MenubarTitle {
            let data = CardData(readings: [GraphReading(t: now - 60, v: 112, rate: rate)], now: now)
            return MenubarTitle.of(
                look: GlucoseCard.face(data, unit: .mgdl, surface: .menubarTitle), data: data, config: config,
                spoken: "", alerts: .idle, reason: nil)
        }
        let falling = stacked(-2.4)
        #expect(falling.mark == .arrow(rate: -2.4, band: -2, arrows: .stacked))
        #expect(falling.text == "112 ↓")
        let steady = stacked(0.2)
        #expect(steady.text == "112 →")
        #expect(MenubarPicture.size(steady) == MenubarPicture.size(falling))
        #expect(MenubarPicture.size(steady) == MenubarPicture.size(title(minutesAgo: 1)))
    }

    /// The title-state matrix: every state the status item can be in, its value, mark, ink and tooltip.
    @Test func titleStateMatrix() {
        let now = clock.now.timeIntervalSince1970
        let fresh = title(minutesAgo: 1)
        #expect(
            fresh.value == "112" && fresh.mark == .arrow(rate: -1.2, band: -1) && fresh.tint == .plain && !fresh.strike)
        #expect(fresh.tooltip.hasPrefix("Sukrara · reading at "))
        #expect(title(minutesAgo: 1, rate: nil).mark == .ring)
        let late = title(minutesAgo: 3)
        #expect(late.value == "112" && !late.strike && late.tint == .plain)
        let stale = title(minutesAgo: 10, mgdl: 60)
        #expect(stale.strike && stale.tint == .grey, "a stale value is grey even when low")
        #expect(title(minutesAgo: 1, mgdl: 60).tint == .range(.low))
        #expect(title(minutesAgo: 1, mgdl: 240).tint == .range(.high))
        #expect(title(minutesAgo: 1, mgdl: 276).tint == .range(.veryHigh))
        #expect(title(minutesAgo: 1, mgdl: 320).tint == .range(.extremelyHigh))
        // the range in words too, never by colour alone (#26)
        let low = title(minutesAgo: 1, mgdl: 60)
        #expect(low.tooltip.hasPrefix("Sukrara · Low · reading at "))
        #expect(low.accessibilityLabel.contains(", low,"), "\(low.accessibilityLabel)")
        #expect(title(minutesAgo: 1, mgdl: 262).tooltip.hasPrefix("Sukrara · Very high · reading at "))
        #expect(fresh.tooltip.hasPrefix("Sukrara · reading at "), "in range: no word")
        let none = title(minutesAgo: 30)
        #expect(none.value.isEmpty && none.mark == .symbol(GlucoseCard.noReadingsSymbol))
        #expect(none.tooltip.hasPrefix("Sukrara · no reading since "))
        #expect(none.accessibilityLabel.hasPrefix("Glucose: no reading since "))
        let warm = title(
            minutesAgo: nil, sensor: SensorInfo(start: now - 600, end: now + 14 * 86400, warmupEnd: now + 42 * 60))
        #expect(warm.value == "42m" && warm.tint == .grey && warm.mark == .symbol(MenubarTitle.warmupSymbol))
        #expect(warm.tooltip.hasPrefix("Sukrara · ready at "))
        let past = SensorInfo(start: now - 15 * 86400, end: now - 60, warmupEnd: now)
        let ended = title(minutesAgo: 16, sensor: past)
        #expect(ended.value.isEmpty && ended.mark == .symbol(MenubarTitle.endedSymbol))
        #expect(ended.tooltip == "Sensor ended — replace sensor")
        // past its end but still sending (#343): the value, and never that it ended
        let sending = title(minutesAgo: 1, sensor: past)
        #expect(sending.value == "112" && !sending.tooltip.contains("ended"))
        #expect(sending.tooltip.hasSuffix("\nSensor 1 min past its end. Readings can stop at any moment."))
        #expect(sending.tooltip.hasPrefix("Sukrara · "))
        #expect(sending.accessibilityLabel.hasSuffix("Sensor 1 min past its end. Replace sensor"))
        let muted = title(minutesAgo: 1, alerts: engineState(.muteAll(until: muteAllForever)))
        #expect(muted.muted && muted.tooltip.hasSuffix("Alerts muted until you turn it off"))
    }

    /// The title wakes by itself at each freshness step, at the sensor's end and at each warm-up minute.
    @Test func titleWakesAtTheSensorEndAndEachWarmupMinute() {
        let now = clock.now.timeIntervalSince1970
        let ending = SensorInfo(start: now - 14 * 86400, end: now + 30, warmupEnd: now - 13 * 86400)
        #expect(AppModel.nextWake(latest: now - 10, sensor: ending, now: now) == now + 30.5)
        // past its end (#343): each minute of the badge, then 15 min after the last reading
        let past = SensorInfo(start: now - 15 * 86400, end: now - 80, warmupEnd: now - 14 * 86400)
        #expect(AppModel.nextWake(latest: now - 310, sensor: past, now: now) == now + 40.5)
        #expect(AppModel.nextWake(latest: now - 890, sensor: past, now: now) == now + 11)
        var started = past  // its source started a while ago and brought nothing: 15 min after that start
        started.sourceStart = now - 895
        #expect(AppModel.nextWake(latest: now - 5000, sensor: started, now: now) == now + 6)
        let warming = SensorInfo(start: now - 600, end: now + 14 * 86400, warmupEnd: now + 42 * 60 + 20)
        #expect(AppModel.nextWake(latest: nil, sensor: warming, now: now) == now + 20.5)
        #expect(AppModel.nextWake(latest: nil, sensor: nil, now: now) == nil)
        // Mute all for 20 min 10 s: the tooltip's "muted for 21 min" turns 20 in 10 s, then every minute
        #expect(AppModel.nextWake(latest: nil, sensor: nil, muteAllUntil: now + 1210, now: now) == now + 10.5)
        #expect(AppModel.nextWake(latest: nil, sensor: nil, muteAllUntil: now + 1200, now: now) == now + 60.5)
        let forever = muteAllForever.timeIntervalSince1970
        #expect(AppModel.nextWake(latest: nil, sensor: nil, muteAllUntil: forever, now: now) == nil)
        // a 5-minute source (#216): struck only once its next reading is overdue
        #expect(AppModel.nextWake(latest: now - 200, sensor: nil, now: now) == now + 101)
        #expect(AppModel.nextWake(latest: now - 200, stale: 450, sensor: nil, now: now) == now + 251)
        // a trend's minutes (#388) end 151 s after the last reading, before it is struck
        #expect(AppModel.nextWake(latest: now - 100, sensor: nil, byTrend: true, now: now) == now + 51)
        #expect(AppModel.nextWake(latest: now - 151, sensor: nil, byTrend: true, now: now) == now + 150)
    }

    /// The card's readings carry when they turn old (#216): a minute source at 5 min, a 5-minute one after its delay.
    @Test func readingsTurnOldAfterTheirSourcesCadenceAndDelay() {
        let now = clock.now
        let minute = (0..<10).map { Reading(t: now.addingTimeInterval(Double(-60 * $0)), mgdl: 120) }
        #expect(AppModel.graph(minute.reversed(), delay: 90).last?.stale == 300)
        let fiveMin = (0..<10).map { Reading(t: now.addingTimeInterval(Double(-300 * $0)), mgdl: 120) }
        #expect(AppModel.graph(fiveMin.reversed(), delay: 90).last?.stale == 450)
        #expect(SourceKind.miniMed.delaySeconds == 90)
    }

    @Test func warmingUpSaysSo() {
        let now = clock.now.timeIntervalSince1970
        let t = title(
            minutesAgo: nil, sensor: SensorInfo(start: now - 600, end: now + 14 * 86400, warmupEnd: now + 1800))
        #expect(t.text.hasPrefix("Warming up"))
    }

    @Test func offlinePlanStartsNoService() {
        let plan = LaunchPlan(mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp/x")))
        let services = AppServices(plan: plan)
        plan.services.start(using: services)
        #expect(services.alerts == nil && services.center == nil && services.updates == nil)
        #expect(services.loginItem == nil && services.sounds == nil)
    }

    @Test func cardBadgeFollowsTheAlertState() {
        let low = engineState(.reading(GlucoseSample(at: clock.now, mgdl: 60, rate: 0)))
        #expect(CardAlertsMapping.of(low, now: clock.now).status == .needed(.low))
        let muted = engineState(.muteAll(until: muteAllForever))
        #expect(CardAlertsMapping.of(muted, now: clock.now).status == .muted(until: AlertStatus.never))
    }
}
