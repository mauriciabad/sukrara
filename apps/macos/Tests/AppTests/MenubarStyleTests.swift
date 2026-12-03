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

    @Test func sparklineAloneHasItsRay() throws {
        let t = title(112, style: MenubarStyle(trend: .sparkRight))
        #expect(t.mark == .none)
        let s = try #require(t.spark)
        #expect(s.rate == -1.2 && s.ray && !t.sparkLeft)
        #expect(s.readings.count == 37)
        // without a rate: the line with a hollow dot and no ray
        #expect(try #require(title(112, rate: nil, style: MenubarStyle(trend: .sparkRight)).spark).rate == nil)
        #expect(title(112, style: MenubarStyle(trend: .arrow)).spark == nil)
    }

    /// Every layout puts the value's arrow right after it: in the picture after a pill, or in the title right after
    /// the text when the sparkline is on the left (the picture then goes before the title).
    @Test func everyLayoutKeepsTheArrowBesideTheValue() {
        let parts: [MenubarStyle.Trend: [MenubarPicture.Part]] = [
            .arrowSparkRight: [.pill, .mark, .spark], .arrowSparkLeft: [.spark, .pill, .mark], .arrow: [.pill, .mark],
            .sparkRight: [.pill, .spark], .sparkLeft: [.spark, .pill],
        ]
        for (trend, want) in parts {
            let pill = title(50, style: MenubarStyle(trend: trend))
            #expect(MenubarPicture.parts(pill) == want, "\(trend) pill")
            #expect(!MenubarPicture.leading(pill) && MenubarPicture.arrowImage(pill) == nil, "\(trend) pill")
            let text = title(112, style: MenubarStyle(trend: trend))
            let left = trend.spark == .left
            #expect(MenubarPicture.leading(text) == left, "\(trend) text")
            #expect((MenubarPicture.arrowImage(text) != nil) == (left && trend.arrow), "\(trend) text")
            #expect(StatusItemController.imagePosition(text) == (left ? .imageLeading : .imageTrailing), "\(trend)")
            let picture = MenubarPicture.parts(text)
            #expect(picture == (left ? [.spark] : want.filter { $0 != .pill }), "\(trend) text")
        }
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
        let pillW = MenubarPicture.pillWidth(t.value, t.corners)
        let size = MenubarPicture.size(t)
        // the fill near the pill's left edge, mid height: the very low ink
        let fill = px.at(x: 2.5, y: size.height / 2)
        let ink = try #require(MenubarInk.rgb(.range(.veryLow), dark: false))
        #expect(abs(fill.a - 1) < 0.01 && abs(fill.r - ink.r) < 0.02 && abs(fill.g - ink.g) < 0.02)
        // some pixels inside the pill are clear: the cut-out digits
        var clear = 0
        let pad = MenubarPicture.pillPadding(t.corners)
        for x in stride(from: pad, to: pillW - pad, by: 0.5) {
            if px.at(x: x, y: size.height / 2).a < 0.1 { clear += 1 }
        }
        #expect(clear > 4)
    }

    /// The owner: square, rounded or round (the default). A capsule's round ends take only the room their curve needs
    /// at the digits' height, so the item grows by a few points at most, and its digits never touch the curve.
    @Test func pillCornersKeepTheDigitsClearOfTheEnds() throws {
        #expect(MenubarStyle().corners == .round)
        #expect(MenubarPicture.pillRadius(.square) == 0)
        #expect(MenubarPicture.pillRadius(.round) == MenubarPicture.pillHeight / 2)
        let cap = CTFontGetCapHeight(MenubarPicture.pillFont)
        for text in ["51", "276", "2.8", "13.9", "LO"] {
            let square = MenubarPicture.pillWidth(text, .square)
            let round = MenubarPicture.pillWidth(text, .round)
            #expect(round > square && round - square <= 4, "\(text)")
            #expect(MenubarPicture.pillWidth(text, .rounded) - square <= 1, "\(text)")
            // where a digit's top corner sits (cap height), the capsule's edge is at least the straight sides' room away
            let r = MenubarPicture.pillRadius(.round)
            let edge = r - (r * r - cap * cap / 4).squareRoot()
            #expect(MenubarPicture.pillPadding(.round) - edge >= MenubarPicture.pillInset - 0.01, "\(text)")
        }
    }

    /// The owner: "arrow and trendline by default", in the order value, arrow, sparkline (a value and its arrow always
    /// side by side); the line without its ray (the arrow says it); VoiceOver says the same.
    @Test func bothDrawTheArrowBesideTheValueThenTheSparkline() throws {
        #expect(MenubarStyle().trend == .arrowSparkRight)
        let t = title(112, style: MenubarStyle(trend: .arrowSparkRight))
        guard case .arrow = t.mark else {
            Issue.record("no arrow: \(t.mark)")
            return
        }
        let s = try #require(t.spark)
        #expect(!s.ray && s.rate == -1.2)
        #expect(t.accessibilityLabel == title(112).accessibilityLabel)
        let w = MenubarPicture.size(t).width
        #expect(
            w == GlucoseCard.sparkSize.width - MenubarPicture.rayRoom + MenubarPicture.gap + MenubarPicture.arrowSize)
        // with a pill: the arrow right after it, the line after the arrow
        let p = title(276, rate: 1.2, style: MenubarStyle(value: .pill, trend: .arrowSparkRight))
        let img = try #require(MenubarPicture.cgImage(p, dark: false, scale: 2))
        let px = try #require(Pixels(img))
        let pill = MenubarPicture.pillWidth(p.value, p.corners)
        let h = MenubarPicture.size(p).height
        func inked(_ from: CGFloat, _ to: CGFloat) -> Int {
            var n = 0
            for x in stride(from: from, to: to, by: 0.5) {
                for y in stride(from: 0, to: h, by: 0.5) where px.at(x: x, y: y).a > 0.5 { n += 1 }
            }
            return n
        }
        let arrowEnd = pill + MenubarPicture.gap + MenubarPicture.arrowSize
        #expect(inked(pill + MenubarPicture.gap, arrowEnd) > 10)
        #expect(inked(arrowEnd + MenubarPicture.gap, MenubarPicture.size(p).width) > 10)
    }

    /// The owner: the line's tip (the ray) is in the end dot's colour.
    @Test func theRayIsInTheDotsColour() throws {
        let t = title(276, rate: 0, style: MenubarStyle(value: .text, trend: .sparkRight))
        let s = try #require(t.spark)
        let img = try #require(MenubarPicture.cgImage(t, dark: false, scale: 2))
        let px = try #require(Pixels(img))
        // a flat ray: right of the end dot, on the newest reading's height
        let end = Spark.x(1)
        let size = MenubarPicture.size(t)
        let mid = try #require(Spark.mid(Spark.series(s.readings, now: s.now), low: 70, high: 180))
        let y = size.height - Spark.y0(276, mid: mid)
        let tip = px.at(x: end + Spark.dot + 1.2, y: y)
        let ink = try #require(MenubarInk.rgb(.range(.veryHigh), dark: false))
        #expect(tip.a > 0.5 && abs(tip.r - ink.r) < 0.05 && abs(tip.g - ink.g) < 0.05, "\(tip)")
    }

    @Test func styleReadsTheStoredChoices() {
        let store = InMemorySettingsStore()
        #expect(MenubarStyle(store: store) == MenubarStyle())
        store.set("pill", for: MacSettings.menubarValue)
        store.set(false, for: MacSettings.menubarColor)
        store.set("sparkLeft", for: MacSettings.menubarTrend)
        store.set("square", for: MacSettings.menubarPillCorners)
        #expect(
            MenubarStyle(store: store) == MenubarStyle(value: .pill, corners: .square, color: false, trend: .sparkLeft))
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
