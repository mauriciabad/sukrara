// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The settings panes' example (surface `settings-example`, #315): every picture draws, and the day shows what each
/// setting changes.
@Suite struct ExampleCardTests {
    private static let pictures: [ExampleCard.Picture] =
        [
            .card(pump: true), .card(pump: false), .card(pump: true, .suspended), .card(pump: false, .treated),
            .card(pump: true, .marks), .header(pump: true), .header(pump: true, .suspended),
            .header(pump: false, .treated), .header(pump: true, all: false), .metric(.insulin),
            .metric(RingSpec(window: 7 * 86_400)), .metric(RingSpec(window: 14 * 86_400, kind: .gmi), rank: 2),
            .lastLogged(pump: true), .lastLogged(pump: false), .status(.stopped),
        ] + PumpLook.statuses.map { .status($0) }

    private static let quiet = ExampleCard.Quiet(rapid: 3600, carbs: 900)

    private func layout(_ p: ExampleCard.Picture, _ config: GraphConfig = GraphConfig()) throws -> CardLayout {
        let ctx = try #require(
            CGContext(
                data: nil, width: Int(p.size.width), height: Int(p.size.height), bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        return ExampleCard.draw(ctx, p, surface: .settingsExample, config: config, quiet: Self.quiet)
    }

    @Test func everyPictureDraws() throws {
        for p in Self.pictures {
            #expect(try layout(p).elements.contains { $0.name.hasPrefix("slot") }, "\(p)")
            for dark in [false, true] {
                let drawn = ExampleCard.image(
                    p, surface: .settingsExample, config: GraphConfig(), unit: .mgdl, dark: dark, scale: 1,
                    quiet: Self.quiet, words: .es)
                #expect(drawn != nil, "\(p)")
            }
        }
    }

    /// The day Android draws too: 108 now, 6.2u active, and time in range over 7 days at 88 %.
    @Test func theDayIsAndroids() throws {
        let card = try layout(.card(pump: true))
        #expect(card.elements.contains { $0.info.contains("108") })
        #expect(card.elements.contains { $0.info.contains("6.2") })
        #expect(card.elements.contains { $0.info.contains("88") })
    }

    /// Each treatment mutes as long as the person's rules say (#342: rapid insulin always said 2 h), and not at all with
    /// its rule off (Android `ExampleQuietTest`).
    @Test func theExampleMutesAsLongAsTheirRules() {
        func ends(_ q: ExampleCard.Quiet) -> [String: TimeInterval] {
            let d = ExampleCard.data(.card(pump: false, .marks), quiet: q, words: .en)
            return Dictionary(
                uniqueKeysWithValues: d.marks.compactMap { m in d.alerts.muteEnds[m.id].map { (m.k, $0 - m.t) } })
        }
        #expect(ends(.init(rapid: 5400, carbs: 1200)) == ["rapid": 5400, "carbs": 1200])
        #expect(ends(.init(carbs: 900)) == ["carbs": 900])
        #expect(ends(.init()).isEmpty)
    }

    /// The panel has room for two of the three, whatever *Metrics Shown* says.
    @Test func thePanelFitsTwo() {
        var one = GraphConfig()
        one.metricsShown = 1
        for pump in [true, false] {
            #expect(ExampleCard.fits(GraphConfig(), pump: pump, surface: .settingsExample) == 2)
            #expect(ExampleCard.fits(one, pump: pump, surface: .settingsExample) == 2)
        }
    }

    /// The pictures about order show every metric and the temporary one.
    @Test func theOrderShowsThemAll() throws {
        #expect(try layout(.header(pump: true, .suspended)).all("slot").count == 4)
        #expect(try layout(.header(pump: false, .treated)).all("slot").count == 4)
        #expect(try layout(.header(pump: true)).all("slot").count == 3)
    }
}
