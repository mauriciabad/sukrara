// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import SwiftUI

/// THE preview of a settings pane or page (#315, docs/SETTINGS.md "Previews are real"): what it changes, by the renderer,
/// on the card's ground, with made-up data (`example`, with the person's settings) or their own, one click apart.
/// `config`: the settings to draw with when they aren't the ones in use. `yoursGreyed`: why there is nothing of theirs to
/// show. It keeps its height whatever the page below changes. Goes in a `PreviewSection`.
struct SettingsPreview: View {
    let model: SettingsModel
    let example: ExampleCard.Picture
    var config: GraphConfig? = nil
    var yoursGreyed: Greyed? = nil

    var body: some View {
        let yours = model.previewsYours && yoursGreyed == nil
        PreviewFrame(model: model, yoursGreyed: yoursGreyed) {
            ExamplePicture(
                picture: example, config: model.drawn(config), unit: model.unit, own: yours ? model.cardData() : nil,
                quiet: model.exampleQuiet, width: example.previewWidth, spoken: true)
        }
    }
}

extension ExampleCard.Picture {
    /// The preview's width: the panel's card a third larger than in the menu bar, every metric across the pane.
    fileprivate var previewWidth: CGFloat {
        if case .header(_, _, true) = self { 500 } else { 452 }
    }
}

extension SettingsModel {
    /// The card's settings in use (or `config`) as the previews draw them: with the pump's own arrow, when it sends one.
    func drawn(_ config: GraphConfig? = nil) -> GraphConfig {
        var c = config ?? graph
        c.pumpArrows = pumpArrows()
        return c
    }

    /// How long the example's treatments quiet the alerts: as the person's card draws theirs, by the rules in use.
    var exampleQuiet: ExampleCard.Quiet {
        let rules = shownAlerts
        func length(_ k: String) -> TimeInterval? {
            CardAlertsMapping.muteEnd(GraphMark(t: 0, k: k, a: 0), rules)
        }
        return ExampleCard.Quiet(rapid: length("rapid"), carbs: length("carbs"))
    }
}

/// What `SettingsPreview` is made of, for a picture of another kind (the shape's grid): the ground and, under it, the two
/// choices. `SettingsModel.previewsYours` has the choice.
struct PreviewFrame<Picture: View>: View {
    let model: SettingsModel
    var yoursGreyed: Greyed? = nil
    @ViewBuilder var picture: () -> Picture

    var body: some View {
        VStack(spacing: 10) {
            picture()
                .padding(.vertical, 16)
                .frame(maxWidth: .infinity)
                .background(PreviewGround.color, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .overlay { PreviewEdge() }
            ExampleOrYours(yours: Bindable(model).previewsYours, yoursGreyed: yoursGreyed)
        }
        .frame(maxWidth: .infinity)
    }
}

/// The preview's ground: the card's white in light, the window's dark grey in dark.
enum PreviewGround {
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
}

/// The ground's hairline (white on the light window is told apart by little); stronger with *Increase contrast*.
struct PreviewEdge: View {
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        RoundedRectangle(cornerRadius: 10, style: .continuous)
            .strokeBorder(contrast == .increased ? AnyShapeStyle(.primary) : AnyShapeStyle(.separator), lineWidth: 1)
    }
}

/// *Example · Your Data*. A choice that can't be used is greyed with the reason, the other stays.
private struct ExampleOrYours: View {
    @Binding var yours: Bool
    let yoursGreyed: Greyed?

    var body: some View {
        Picker(L10n.t("Preview"), selection: yoursGreyed == nil ? $yours : .constant(false)) {
            Text(L10n.t("Example")).tag(false)
            Text(L10n.t("Your Data")).tag(true)
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .fixedSize()
        .greyed(yoursGreyed)
    }
}

/// The form's first section: what stands above it (a page's header), the preview with its choice, one line about it
/// (`note`). A page with nothing to preview (`EmptyView`) has its header alone.
struct PreviewSection<Header: View, Preview: View>: View {
    var note: String? = nil
    @ViewBuilder var header: () -> Header
    @ViewBuilder var preview: () -> Preview

    var body: some View {
        Section {
            if Preview.self != EmptyView.self {
                VStack(spacing: 10) {
                    preview()
                    if let note { Text(note).formFooter().padding(.horizontal, 10) }
                }
            }
        } header: {
            header()
        }
    }
}

extension PreviewSection where Header == EmptyView {
    init(note: String? = nil, @ViewBuilder preview: @escaping () -> Preview) {
        self.init(note: note, header: { EmptyView() }, preview: preview)
    }
}

// MARK: pictures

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
