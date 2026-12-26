// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension WidgetSnapshot {
    /// The card at `date`, always with its reading's time (the step after a minute and a half): what stands outside the open app
    /// may be drawn late, and a value without its time would then look new.
    func said(at date: Date) -> CardData {
        guard let latest = data.latest else { return data(at: date) }
        return data(at: max(date, Date(timeIntervalSince1970: latest.t + 91)))
    }

    #if os(watchOS)
        /// What VoiceOver says; for the person followed with their name first. The iPhone, which draws the watch's first page too,
        /// has its own (`CardPictures`).
        func spoken(_ data: CardData, _ surface: CardSurface) -> String {
            let card = GlucoseCard.accessibilityLabel(data, unit: unit, surface: surface, config: config)
            return name.map { "\($0): \(card)" } ?? card
        }
    #endif
}

/// One part of the renderer's card in a box of its own, for black. `isTinted`: the face has one colour, which it takes.
struct FacePicture: View {
    let card: WidgetSnapshot
    let data: CardData
    let part: CardPart
    var surface = CardSurface.watchFace
    var isTinted = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { place in
            let room = GlucoseCard.overflowRoom
            if place.size.width > 0, place.size.height > 0,
                let image = GlucoseCard.image(
                    surface: surface, size: place.size, config: card.config, data: data, unit: card.unit, dark: true,
                    tinted: isTinted, scale: scale, overflow: room, part: part)
            {
                Image(decorative: image, scale: scale)
                    .renderingMode(isTinted ? .template : .original)
                    .offset(x: -room, y: -room)
            }
        }
    }
}
