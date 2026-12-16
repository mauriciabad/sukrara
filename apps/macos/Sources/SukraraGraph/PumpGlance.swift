// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The pump in the places that can only write text (docs/50 "Live Update, the chip, Android 16, the Mac menu bar";
/// Android's `PumpGlance`, which also writes the Live Update's metrics): active insulin beside the glucose in the menu
/// bar, from the card's pump input (`PumpCard`) with the card's own freshness (`GlucoseCard.pumpGlance`). `iob` =
/// "2.4u" ("--" with no data; nil = the source sends no active insulin, iLet); `spoken` = active insulin as VoiceOver
/// says it.
public struct PumpGlance: Equatable, Sendable {
    public enum Fresh: Equatable, Sendable { case live, old, none }

    public var fresh: Fresh
    public var iob: String?
    public var spoken: String

    /// Active insulin beside the glucose: none with no data or none sent.
    public var beside: String? { fresh == .none ? nil : iob }

    /// Beside the glucose but old: struck.
    public var struck: Bool { fresh == .old }

    /// The pump data's age at `now`, as the shape judges it (`PumpFace.of`).
    public static func fresh(_ p: PumpCard, now: Int64) -> Fresh {
        let age = now - p.numberT
        if p.iob == nil || age >= p.lost { return .none }
        return age >= p.stale ? .old : .live
    }

    static func of(_ p: PumpCard, now: Int64, words w: CardWords) -> PumpGlance {
        let fresh = fresh(p, now: now)
        let iob: String? =
            !p.sendsIob ? nil : fresh == .none ? "--" : PumpAmount.units(p.iob ?? 0, locale: w.locale)
        let spoken: String
        switch fresh {
        case .none:
            spoken = w.pump.noData
        case .live, .old:
            // "−0.3" as the source sends it: a screen reader says "minus" for the plain sign
            let n = PumpAmount.of(p.iob ?? 0, locale: w.locale).replacingOccurrences(of: "\u{2212}", with: "-")
            let head = w.floor.active(w.units(n, n == "1"))
            spoken = fresh == .old ? head + ", " + w.pump.old : head
        }
        return PumpGlance(fresh: fresh, iob: iob, spoken: spoken)
    }
}

extension GlucoseCard {
    /// The pump as the text places write it (`PumpGlance`: active insulin beside the glucose in the menu bar), from
    /// the card's pump input `p` at `now` with the card's freshness. Nil = no pump.
    public static func pumpGlance(_ p: PumpCard?, now: Int64, words: CardWords = .current) -> PumpGlance? {
        p.map { PumpGlance.of($0, now: now, words: words) }
    }
}
