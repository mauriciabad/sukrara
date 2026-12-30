// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension WidgetSnapshot {
    /// The card at `date`, always with its reading's time (the step after a minute and a half): iOS may stop drawing
    /// outside the app at any moment, and a value without its time would then look new.
    func timed(at date: Date) -> CardData {
        guard let latest = data.latest else { return data(at: date) }
        return data(at: max(date, Date(timeIntervalSince1970: latest.t + 91)))
    }

    /// What VoiceOver says; for the person followed with their name first, as home does.
    func spoken(_ data: CardData, _ surface: CardSurface) -> String {
        let card = GlucoseCard.accessibilityLabel(data, unit: unit, surface: surface, config: config)
        return name.map { "\($0): \(card)" } ?? card
    }
}

/// The renderer's card, or one part of it, on what is behind it. It is drawn past its frame, as the renderer asks.
struct CardPicture: View {
    let snapshot: WidgetSnapshot
    let data: CardData
    let surface: CardSurface
    var part = CardPart.all
    /// nil = as the place around it is.
    var dark: Bool?
    @Environment(\.colorScheme) private var scheme

    /// A Live Activity's own limit is small: at three times the size it stays sharp and light.
    private static let scale: CGFloat = 3

    var body: some View {
        GeometryReader { geo in
            if let image = image(geo.size) {
                Image(decorative: image, scale: Self.scale)
                    .offset(x: -GlucoseCard.overflowRoom, y: -GlucoseCard.overflowRoom)
            }
        }
    }

    private func image(_ size: CGSize) -> CGImage? {
        let room = GlucoseCard.overflowRoom
        let w = Int(((size.width + 2 * room) * Self.scale).rounded(.up))
        let h = Int(((size.height + 2 * room) * Self.scale).rounded(.up))
        guard size.width > 0, size.height > 0,
            let ctx = CGContext(
                data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        // the renderer's y goes down
        ctx.translateBy(x: 0, y: CGFloat(h))
        ctx.scaleBy(x: Self.scale, y: -Self.scale)
        ctx.translateBy(x: room, y: room)
        GlucoseCard.draw(
            surface: surface, in: ctx, size: size, part: part, config: snapshot.config, data: data,
            unit: snapshot.unit, dark: dark ?? (scheme == .dark))
        return ctx.makeImage()
    }
}
