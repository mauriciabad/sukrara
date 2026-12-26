// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// A treatment in the watch's words.
enum WatchWords {
    /// "3.5u", "40g".
    static func amount(_ kind: Treatment.Kind, _ amount: Double) -> String {
        GlucoseCard.amount(GraphMark(t: 0, k: kind.rawValue, a: amount)) ?? ""
    }

    /// "3.5u rapid insulin".
    static func whole(_ entry: WatchAct.Entry) -> String {
        let amount = amount(entry.k, entry.a)
        return switch entry.k {
        case .rapid: String(localized: "\(amount) rapid insulin")
        case .long: String(localized: "\(amount) long-acting insulin")
        default: String(localized: "\(amount) carbs")
        }
    }

    static func kind(_ kind: Treatment.Kind) -> LocalizedStringKey {
        switch kind {
        case .rapid: "Rapid"
        case .long: "Long-Acting"
        default: "Carbs"
        }
    }

    /// "1h 6m ago", "now".
    static func ago(_ t: TimeInterval, now: TimeInterval) -> String {
        let minutes = Int(max(0, now - t) / 60)
        return minutes < 1 ? String(localized: "now") : String(localized: "\(Durations.compact(minutes, .current)) ago")
    }

    static func colour(_ kind: Treatment.Kind) -> Color {
        Color(cgColor: GlucoseCard.treatmentColor(kind.rawValue, dark: true))
    }

    /// Why nothing can be logged; nil = it can.
    static func whyNot(_ no: WatchLogging.No?) -> String? {
        switch no {
        case .notAllowed(let name?)?: String(localized: "\(name) doesn't let you add or change treatments")
        case .notAllowed(nil)?: String(localized: "You can't add or change treatments in this log")
        case .noSource?: String(localized: "Choose where your glucose comes from in Sukrara on your iPhone")
        case nil: nil
        }
    }

    static func why(_ refusal: WatchSaid.Refusal) -> String {
        switch refusal {
        case .otherLog: String(localized: "Your iPhone shows another person's log now")
        case .notAllowed(let name): whyNot(.notAllowed(name: name)) ?? ""
        case .noSource: whyNot(.noSource) ?? ""
        case .notPossible: String(localized: "This amount or time can't be logged")
        case .changed: String(localized: "It was changed or deleted since, and stays as it is now")
        case .tooLate: String(localized: "It reached your iPhone too late")
        case .failed: String(localized: "Your iPhone couldn't save it")
        }
    }
}

/// The badge of a kind, as on the card.
struct KindBadge: View {
    let kind: String
    @Environment(\.displayScale) private var scale
    @ScaledMetric(relativeTo: .body) private var size: CGFloat = 26

    var body: some View {
        if let image = GlucoseCard.treatmentBadge(kind: kind, size: size, scale: scale, dark: true) {
            Image(decorative: image, scale: scale)
        }
    }
}
