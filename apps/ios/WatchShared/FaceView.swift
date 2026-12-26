// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// The complications: the large one in three looks, the small shapes, and the last dose. Each says when its reading is from,
/// for the watch may leave it as it is for a while; it turns old by itself (`WidgetTimeline`).
struct FaceView: View {
    enum Look: String, CaseIterable, Sendable { case both, graph, value, dose }

    let look: Look
    let family: WidgetFamily
    let read: WatchMessage.Read?
    let now: Date
    var isTinted = false

    var body: some View {
        if case .message(let m) = read, let card = m.card {
            let data = card.said(at: now)
            shape(card, data)
                .privacySensitive()
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    look == .dose
                        ? [String(localized: "Log"), Dose(card, now: now)?.spoken].compactMap(\.self).joined(
                            separator: ". ") : card.spoken(data, .watchFace))
        } else {
            nothing
        }
    }

    /// Nothing came yet, or it is of another version: the app says what to do.
    @ViewBuilder private var nothing: some View {
        let words: LocalizedStringKey = if case .other = read { "Update Sukrara" } else { "Waiting for your iPhone" }
        switch family {
        case .accessoryRectangular:
            Label(words, systemImage: "iphone.slash").font(.headline).foregroundStyle(.secondary)
        case .accessoryInline: Text(words)
        case .accessoryCorner: Image(systemName: "iphone.slash").font(.title3).widgetLabel(words)
        default:
            ZStack {
                AccessoryWidgetBackground()
                Image(systemName: "iphone.slash").font(.title3)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(words)
        }
    }

    @ViewBuilder private func shape(_ card: WidgetSnapshot, _ data: CardData) -> some View {
        let text = FaceText(card, data)
        switch (look, family) {
        case (.dose, _): DoseRound(dose: Dose(card, now: now), isTinted: isTinted)
        case (.both, .accessoryRectangular): Both(card: card, data: data, text: text, isTinted: isTinted)
        case (.graph, .accessoryRectangular): Graph(card: card, data: data, text: text, isTinted: isTinted)
        case (_, .accessoryRectangular):
            Value(card: card, data: data, text: text, dose: Dose(card, now: now), isTinted: isTinted)
        case (_, .accessoryCorner):
            HStack(spacing: 2) {
                Text(verbatim: text.value).strikethrough(text.isOld)
                if let arrow = text.arrow { Text(verbatim: arrow) }
            }
            .font(.system(size: 22, weight: .semibold, design: .rounded))
            .foregroundStyle(text.colour(isTinted))
            .widgetCurvesContent()
            .widgetLabel { Text(verbatim: text.shortTime) }
        case (_, .accessoryInline):
            if text.isGone {
                Text("No reading since \(text.time)")
            } else if text.isOld {
                Text("\(Text(verbatim: text.value).strikethrough()) \(text.time)")
            } else {
                Text(verbatim: [text.value, text.arrow, text.time].compactMap(\.self).joined(separator: " "))
            }
        default: Round(text: text, isTinted: isTinted)
        }
    }
}

/// The value and its time as text, by the card's own decision.
struct FaceText {
    let value: String
    var arrow: String?
    /// Struck through, without a direction.
    var isOld = false
    /// 20 minutes and more: no number.
    var isGone = false
    /// "2:09 PM", and "2:09" where there is no room.
    var time = "", shortTime = ""
    private var ink: CGColor?

    init(_ card: WidgetSnapshot, _ data: CardData) {
        let look = GlucoseCard.face(data, unit: card.unit, surface: .watchFace)
        (isOld, isGone) = (look.shown && look.strike, !look.shown)
        value = look.shown ? look.text ?? GlucoseCard.noValueText : GlucoseCard.noValueText
        if look.shown, !look.strike { arrow = look.arrowText }
        if let t = data.latest?.t {
            let at = Date(timeIntervalSince1970: t)
            time = Clock.time(at)
            shortTime = time.filter { $0.isNumber || ":.h".contains($0) }
        }
        ink = GlucoseCard.valueColor(data, config: card.config, dark: true)
    }

    func colour(_ isTinted: Bool) -> Color {
        isTinted ? .primary : ink.map { Color(cgColor: $0) } ?? .secondary
    }
}

/// The number at a glance, three hours beside it.
private struct Both: View {
    let card: WidgetSnapshot
    let data: CardData
    let text: FaceText
    let isTinted: Bool

    var body: some View {
        if text.isGone {
            FacePicture(card: card, data: data, part: .value, isTinted: isTinted)
        } else {
            GeometryReader { place in
                HStack(spacing: 4) {
                    FacePicture(card: card, data: data, part: .value, isTinted: isTinted)
                        .frame(width: place.size.width * 0.45)
                    FacePicture(card: card, data: data, part: .graph, isTinted: isTinted).widgetAccentable()
                }
            }
        }
    }
}

/// The graph large: it still says something when the number is old.
private struct Graph: View {
    let card: WidgetSnapshot
    let data: CardData
    let text: FaceText
    let isTinted: Bool

    var body: some View {
        if text.isGone {
            FacePicture(card: card, data: data, part: .value, isTinted: isTinted)
        } else {
            VStack(spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text(verbatim: text.value).strikethrough(text.isOld)
                    if let arrow = text.arrow { Text(verbatim: arrow).font(.system(size: 14, weight: .bold)) }
                    Spacer(minLength: 4)
                    Text(verbatim: text.time).font(.system(size: 14)).foregroundStyle(Color.secondary)
                }
                .font(.system(size: 18, weight: .bold, design: .rounded))
                .foregroundStyle(text.colour(isTinted))
                .lineLimit(1)
                FacePicture(card: card, data: data, part: .graph, isTinted: isTinted).widgetAccentable()
            }
        }
    }
}

/// The largest number, with the last dose.
private struct Value: View {
    let card: WidgetSnapshot
    let data: CardData
    let text: FaceText
    let dose: Dose?
    let isTinted: Bool

    var body: some View {
        HStack(alignment: .top, spacing: 6) {
            FacePicture(card: card, data: data, part: .value, isTinted: isTinted)
            if let dose {
                VStack(alignment: .trailing, spacing: 0) {
                    HStack(spacing: 3) {
                        Image(systemName: "arrowtriangle.down.fill").imageScale(.small)
                        Text(verbatim: dose.amount).fontWeight(.semibold)
                    }
                    .foregroundStyle(isTinted ? .primary : dose.colour)
                    .widgetAccentable()
                    Text(verbatim: dose.ago).font(.system(size: 13)).foregroundStyle(.secondary)
                }
                .font(.system(size: 16))
                .fixedSize()
                .padding(.top, 4)
            }
        }
    }
}

private struct Round: View {
    let text: FaceText
    let isTinted: Bool

    var body: some View {
        GeometryReader { place in
            let size = min(place.size.width, place.size.height)
            ZStack {
                AccessoryWidgetBackground()
                VStack(spacing: -size * 0.03) {
                    if let arrow = text.arrow {
                        Text(verbatim: arrow).font(.system(size: size * 0.19, weight: .bold)).widgetAccentable()
                    }
                    Text(verbatim: text.value)
                        .font(.system(size: size * 0.38, weight: .semibold, design: .rounded))
                        .strikethrough(text.isOld)
                        .padding(.horizontal, size * 0.06)
                    Text(verbatim: text.shortTime)
                        .font(.system(size: size * 0.21, weight: .medium))
                        .foregroundStyle(Color.primary)
                        .padding(.horizontal, size * 0.16)
                }
                .foregroundStyle(text.colour(isTinted))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            }
            .clipShape(.circle)
        }
    }
}

/// The last rapid insulin: how much, and how long ago.
struct Dose {
    let amount: String
    let time: String
    /// "6h 4m", and with the word around it.
    let since: String
    let ago: String
    let spoken: String
    var colour: Color { Color(cgColor: GlucoseCard.treatmentColor("rapid", dark: true)) }

    init?(_ card: WidgetSnapshot, now: Date) {
        let t = now.timeIntervalSince1970
        // a newer one may be on the iPhone by now: none is better than one that isn't the last
        guard !WatchForm.isOld(written: card.writtenAt, now: t),
            let last = card.data.marks.filter({ $0.k == "rapid" && $0.t <= t }).max(by: { $0.t < $1.t }),
            t - last.t < 86_400, let amount = GlucoseCard.amount(last)
        else { return nil }
        let minutes = Int64((t - last.t) / 60)
        self.amount = amount
        time = Clock.time(Date(timeIntervalSince1970: last.t))
        since = Durations.compact(Int(minutes), .current)
        ago = minutes < 1 ? String(localized: "now") : String(localized: "\(since) ago")
        spoken = String(localized: "Last rapid insulin \(amount), \(Durations.spoken(Int(minutes))) ago")
    }
}

private struct DoseRound: View {
    let dose: Dose?
    let isTinted: Bool

    var body: some View {
        GeometryReader { place in
            let size = min(place.size.width, place.size.height)
            ZStack {
                AccessoryWidgetBackground()
                VStack(spacing: 0) {
                    Image(systemName: "arrowtriangle.down.fill")
                        .font(.system(size: size * 0.2))
                        .foregroundStyle(
                            isTinted ? .primary : Color(cgColor: GlucoseCard.treatmentColor("rapid", dark: true))
                        )
                        .widgetAccentable()
                    Group {
                        if let dose { Text(verbatim: dose.amount) } else { Text("Log") }
                    }
                    .font(.system(size: size * 0.31, weight: .semibold))
                    .padding(.horizontal, size * 0.06)
                    if let dose {
                        Text(verbatim: dose.since).font(.system(size: size * 0.21)).padding(.horizontal, size * 0.12)
                    }
                }
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            }
            .clipShape(.circle)
        }
    }
}
