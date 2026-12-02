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

/// The menu bar's styles (#258 the pill, #219 the sparkline): which values are a pill, the colour switch, the trend as
/// a sparkline, the picture each draws, and that VoiceOver says the same in every style.
@Suite struct MenubarStyleTests {
    let clock = FakeClock()

    func title(_ mgdl: Double, minutesAgo: Double = 1, rate: Double? = -1.2, style: MenubarStyle = .init())
        -> MenubarTitle
    {
        let now = clock.now.timeIntervalSince1970
        let readings = stride(from: 180.0, through: 0, by: -5).map {
            GraphReading(t: now - (minutesAgo + $0) * 60, v: mgdl + $0 / 4, rate: rate)
        }
        let data = CardData(readings: readings, now: now)
        return MenubarTitle.of(
            look: GlucoseCard.face(data, unit: .mgdl, surface: .menubarTitle), data: data, config: GraphConfig(),
            style: style,
            spoken: GlucoseCard.accessibilityLabel(data, unit: .mgdl, surface: .menubarTitle, config: GraphConfig()),
            alerts: .idle, reason: nil)
    }

    /// The owner (2026-12-02): in the mixed style the pill is for urgent low and very high (extremely high too);
    /// low and high stay text.
    @Test func mixedIsAPillOnlyWhenVeryLowOrVeryHigh() {
        #expect(title(50).pill)
        #expect(!title(62).pill)
        #expect(!title(112).pill)
        #expect(!title(210).pill)
        #expect(title(276).pill)
        #expect(title(320).pill)
    }

    @Test func textIsNeverAPillAndPillAlwaysIs() {
        for v in [50.0, 62, 112, 210, 276, 320] {
            #expect(!title(v, style: MenubarStyle(value: .text)).pill)
            #expect(title(v, style: MenubarStyle(value: .pill)).pill)
        }
    }

    /// A pill is a current reading: a stale one is struck-through text in every style.
    @Test func aStaleValueIsNeverAPill() {
        for value in MenubarStyle.Value.allCases {
            let t = title(50, minutesAgo: 12, style: MenubarStyle(value: value))
            #expect(t.strike && !t.pill && t.tint == .grey)
        }
    }

    /// Off: the bar's own ink, like every other icon (the picture is a template); the tooltip still names the range.
    @Test func colourOffUsesTheBarsInk() {
        let t = title(276, style: MenubarStyle(color: false))
        #expect(t.tint == .plain)
        #expect(t.tooltip.contains("Very high"))
        #expect(MenubarPicture.template(t))
        #expect(!MenubarPicture.template(title(276)))
    }

    @Test func sparklineReplacesTheArrow() {
        let t = title(112, style: MenubarStyle(trend: .sparkline))
        guard case .spark(let s) = t.mark else {
            Issue.record("no sparkline: \(t.mark)")
            return
        }
        #expect(s.rate == -1.2)
        #expect(s.readings.count == 37)
        // without a rate: the line with a hollow dot and no ray
        guard case .spark(let none) = title(112, rate: nil, style: MenubarStyle(trend: .sparkline)).mark else {
            Issue.record("no sparkline without a rate")
            return
        }
        #expect(none.rate == nil)
    }

    /// VoiceOver reads the same sentence in every style: the pill, the colour and the line add nothing to it.
    @Test func voiceOverSaysTheSameInEveryStyle() {
        for v in [50.0, 112, 276] {
            let plain = title(v).accessibilityLabel
            for value in MenubarStyle.Value.allCases {
                for color in [true, false] {
                    for trend in MenubarStyle.Trend.allCases {
                        let style = MenubarStyle(value: value, color: color, trend: trend)
                        #expect(title(v, style: style).accessibilityLabel == plain, "\(style)")
                    }
                }
            }
        }
    }

    /// The pill's value is in the picture, not the title text; the bell stays in the text.
    @Test func aPillsValueIsInThePicture() {
        let t = title(50)
        #expect(StatusItemController.attributed(t).string.isEmpty)
        #expect(StatusItemController.attributed(title(62)).string == "62")
    }

    /// Every style draws, on a light and a dark bar; a pill's digits are cut out (the bar shows through them, the
    /// battery's way) and its fill is the range's ink.
    @Test func everyStyleDrawsOnLightAndDarkBars() throws {
        for value in MenubarStyle.Value.allCases {
            for color in [true, false] {
                for trend in MenubarStyle.Trend.allCases {
                    for dark in [false, true] {
                        let style = MenubarStyle(value: value, color: color, trend: trend)
                        for v in [50.0, 112, 276] {
                            let t = title(v, style: style)
                            #expect(MenubarPicture.cgImage(t, dark: dark) != nil, "\(style) \(v) dark \(dark)")
                        }
                    }
                }
            }
        }
        let t = title(50, style: MenubarStyle(value: .pill, color: true, trend: .arrow))
        let img = try #require(MenubarPicture.cgImage(t, dark: false, scale: 2))
        let px = try #require(Pixels(img))
        let pillW = MenubarPicture.pillWidth(t.value)
        let size = MenubarPicture.size(t)
        // the fill near the pill's left edge, mid height: the very low ink
        let fill = px.at(x: 2.5, y: size.height / 2)
        let ink = try #require(MenubarInk.rgb(.range(.veryLow), dark: false))
        #expect(abs(fill.a - 1) < 0.01 && abs(fill.r - ink.r) < 0.02 && abs(fill.g - ink.g) < 0.02)
        // some pixels inside the pill are clear: the cut-out digits
        var clear = 0
        for x in stride(from: MenubarPicture.pillPadding, to: pillW - MenubarPicture.pillPadding, by: 0.5) {
            if px.at(x: x, y: size.height / 2).a < 0.1 { clear += 1 }
        }
        #expect(clear > 4)
    }

    @Test func styleReadsTheStoredChoices() {
        let store = InMemorySettingsStore()
        #expect(MenubarStyle(store: store) == MenubarStyle())
        store.set("pill", for: MacSettings.menubarValue)
        store.set(false, for: MacSettings.menubarColor)
        store.set("sparkline", for: MacSettings.menubarTrend)
        #expect(MenubarStyle(store: store) == MenubarStyle(value: .pill, color: false, trend: .sparkline))
        store.set("nonsense", for: MacSettings.menubarValue)
        #expect(MenubarStyle(store: store).value == .mixed)
    }
}

/// An image's pixels in points (y up from the bottom, as drawn), un-premultiplied.
struct Pixels {
    let w: Int, h: Int, scale: CGFloat
    let data: [UInt8]

    init?(_ img: CGImage, scale: CGFloat = 2) {
        w = img.width
        h = img.height
        self.scale = scale
        var buf = [UInt8](repeating: 0, count: w * h * 4)
        guard
            let ctx = CGContext(
                data: &buf, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
        data = buf
    }

    func at(x: CGFloat, y: CGFloat) -> (r: Double, g: Double, b: Double, a: Double) {
        let px = min(w - 1, max(0, Int(x * scale))), row = min(h - 1, max(0, h - 1 - Int(y * scale)))
        let i = (row * w + px) * 4
        let a = Double(data[i + 3]) / 255
        guard a > 0 else { return (0, 0, 0, 0) }
        return (Double(data[i]) / 255 / a, Double(data[i + 1]) / 255 / a, Double(data[i + 2]) / 255 / a, a)
    }
}
