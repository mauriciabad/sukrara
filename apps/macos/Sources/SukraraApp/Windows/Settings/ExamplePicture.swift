// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

// The iPhone's app is built from this file too.
#if canImport(AppKit)
    import AppKit
#else
    import UIKit
#endif

/// What the settings' pictures stand on.
enum PreviewGround {
    #if os(macOS)
        /// The preview's: the card's white in light, the window's dark grey in dark.
        static let color = Color(nsColor: .controlBackgroundColor)

        /// The same colour for the renderer, which erases around its marks with it.
        static func cg(dark: Bool) -> CGColor {
            var out = CGColor(gray: dark ? 0.12 : 1, alpha: 1)
            NSAppearance(named: dark ? .darkAqua : .aqua)?.performAsCurrentDrawingAppearance {
                if let c = NSColor.controlBackgroundColor.usingColorSpace(.sRGB)?.cgColor { out = c }
            }
            return out
        }

        /// A row's: the grouped form's box over the window's background.
        static func row(dark: Bool) -> CGColor { CGColor(gray: dark ? 0.165 : 0.965, alpha: 1) }
    #else
        /// The preview and its choices stand in rows of one list.
        static func cg(dark: Bool) -> CGColor {
            UIColor.secondarySystemGroupedBackground
                .resolvedColor(with: UITraitCollection(userInterfaceStyle: dark ? .dark : .light)).cgColor
        }

        static func row(dark: Bool) -> CGColor { cg(dark: dark) }
    #endif
}

/// `picture` by the renderer, `width` points wide, everything in proportion, with the person's settings (`config`) and, with
/// `own`, their data. `spoken`: VoiceOver reads the card (an example says so); else it's decoration: its row says it.
struct ExamplePicture: View {
    let picture: ExampleCard.Picture
    let config: GraphConfig
    let unit: GlucoseUnit
    var own: CardData? = nil
    let quiet: ExampleCard.Quiet
    let width: CGFloat
    /// On the preview's ground, else on a row's.
    var spoken = false
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale

    var body: some View {
        let dark = scheme == .dark
        let k = width / picture.size.width
        let drawn = ExampleCard.image(
            picture, surface: .settingsExample, config: config, own: own, unit: unit, dark: dark,
            contrast: contrast == .increased,
            ground: spoken ? PreviewGround.cg(dark: dark) : PreviewGround.row(dark: dark),
            scale: max(scale, 2) * k, quiet: quiet)
        Color.clear
            .frame(width: width, height: picture.size.height * k)
            .overlay {
                if let drawn {
                    Image(decorative: drawn.image, scale: max(scale, 2)).padding(-drawn.overflow * k)
                }
            }
            .accessibilityElement()
            .accessibilityLabel(label)
            .accessibilityHidden(!spoken)
    }

    private var label: String {
        guard spoken else { return "" }
        let card = ExampleCard.describe(
            picture, surface: .settingsExample, config: config, own: own, unit: unit, quiet: quiet)
        return own == nil ? L10n.t("Example: \(card)") : card
    }
}

/// A renderer's picture of `side` points in a row (`draw`: its ground and whether it's dark; nil = nothing to draw).
struct RowPicture: View {
    static let side: CGFloat = 30
    let draw: (_ scale: CGFloat, _ ground: CGColor, _ dark: Bool, _ contrast: Bool) -> CGImage?
    var side = Self.side
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale

    var body: some View {
        let dark = scheme == .dark, px = max(scale, 2)
        Group {
            if let cg = draw(px, PreviewGround.row(dark: dark), dark, contrast == .increased) {
                Image(decorative: cg, scale: px)
            } else {
                Color.clear
            }
        }
        .frame(width: side, height: side)
    }

    /// A status's picture on the pump status line (`PumpPreview.tile`).
    static func status(_ kind: FloorKind, shaded: Bool) -> RowPicture {
        RowPicture { scale, ground, dark, contrast in
            PumpPreview.tile(
                kind, shade: shaded, side: side, scale: scale, ground: ground, dark: dark, contrast: contrast)
        }
    }

    /// The icon beside the graph of `part`'s time left; nil = the sensor's.
    static func timeLeft(_ part: PartKind?) -> RowPicture {
        RowPicture { scale, ground, dark, _ in
            PumpPartLine.icon(part, size: side, scale: scale, dark: dark, ground: ground)
        }
    }

    /// The active insulin's shape, as the card draws it with the example's numbers.
    static func shape(_ look: PumpLook) -> RowPicture {
        RowPicture { scale, ground, dark, _ in
            PumpPreview.image(
                PumpPreview.card(now: 0, iob: ExampleCard.iob, rate: ExampleCard.rate, usual: ExampleCard.rate),
                kind: look.shape, look: look.scale, now: 0, words: .current, side: side, scale: scale, ground: ground,
                dark: dark)
        }
    }
}
