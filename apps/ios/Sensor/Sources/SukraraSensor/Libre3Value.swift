// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore

/// What one of the Libre 3's glucose words is: a number, LO, HI, or no measurement (Android `Libre3Value`, #132).
///
/// Bits 0–12 are the value in mg/dL, 13–14 the range (0 in, 1 below, 2 above, 3 none), bit 15 a data-quality error (0xA000
/// too hot, 0xC000 too cold). Safest first: an error is never a value, not even LO; a range flag counts only when the
/// numbers agree with it; a contradiction is no value.
enum Libre3Value: Equatable {
    case number(Int)
    case lo
    /// The sensor's own number, over the range that Sukrara shows.
    case hi(Int)
    /// Why, for the log: never with a glucose value in it.
    case none(String)

    /// What the sensor sends; anything else isn't a reading.
    static let valid = 39...501
    private static let mask = 0x1FFF

    init(capped: Int, uncapped: Int) {
        guard capped & 0x8000 == 0 else {
            let code = capped & Self.mask
            self = .none("data quality error, " + (code < GlucoseRange.floor ? "code \(code)" : "with a value"))
            return
        }
        let value = capped & Self.mask
        let free = Self.valid.contains(uncapped) ? uncapped : nil
        switch capped >> 13 & 3 {
        case 0: self = Self.unflagged(value, uncapped)
        case 1:
            let agrees = value <= GlucoseRange.floor && (free ?? 0) <= GlucoseRange.floor
            self = agrees ? .lo : .none("below-range flag with another value")
        case 2:
            let agrees =
                (value == 0 || value >= GlucoseRange.ceiling) && (free ?? GlucoseRange.hi) >= GlucoseRange.ceiling
            // the number as Android takes it: the uncapped one, else a capped one over the range
            let mgdl = free ?? (value > GlucoseRange.ceiling ? value : GlucoseRange.hi)
            self = agrees ? .hi(mgdl) : .none("above-range flag with another value")
        default: self = .none("no-range flag")
        }
    }

    /// A word that comes alone, as in the minutes the sensor keeps.
    init(word: Int) { self.init(capped: word, uncapped: word & Self.mask) }

    private static func unflagged(_ capped: Int, _ uncapped: Int) -> Libre3Value {
        let mgdl = valid.contains(uncapped) ? uncapped : capped
        guard valid.contains(mgdl) else {
            // LO only when both words say so: one odd word is none
            let below = (1..<GlucoseRange.floor).contains(uncapped) && (1...GlucoseRange.floor).contains(capped)
            return below ? .lo : .none("out-of-range glucose")
        }
        if GlucoseRange.isLo(mgdl) { return .lo }
        return GlucoseRange.isHi(mgdl) ? .hi(mgdl) : .number(mgdl)
    }

    /// The number that the sensor gave; nil for LO, which has none.
    var said: Int? {
        switch self {
        case .number(let mgdl), .hi(let mgdl): mgdl
        case .lo, .none: nil
        }
    }

    /// As Sukrara keeps it: LO and HI are flags, 39 and 401.
    var mgdl: Int? {
        switch self {
        case .number(let mgdl): mgdl
        case .lo: GlucoseRange.lo
        case .hi: GlucoseRange.hi
        case .none: nil
        }
    }
}
