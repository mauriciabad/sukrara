// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the pens' pages say, where a sentence depends on something.
enum PenWords {
    static func units(_ amount: Double) -> String { "\(Words.units(amount))u" }

    /// "1:12 PM · 2m", of another day "Yesterday, 1:12 PM".
    static func when(_ t: Int64, now: Date, calendar: Calendar = .current) -> String {
        let date = Date(timeIntervalSince1970: TimeInterval(t))
        guard !calendar.isDate(date, inSameDayAs: now) else { return Words.timeAndAge(t, now: now) }
        return "\(Words.day(date, now: now)), \(Words.time(t))"
    }

    static func kind(_ kind: Treatment.Kind) -> LocalizedStringResource {
        kind == .long ? .pens("Long-acting insulin") : .pens("Rapid insulin")
    }

    /// Read out: "8.5 units, rapid insulin".
    static func spoken(_ injection: PenInjection) -> String {
        "\(String(localized: .pens("\(Words.units(injection.units)) units"))), \(String(localized: kind(injection.kind)))"
    }

    /// "2 doses, 7 min apart, are one injection".
    static func together(_ doses: [PenDose]) -> LocalizedStringResource {
        let minutes = Int((doses.map(\.t).max() ?? 0) - (doses.map(\.t).min() ?? 0)) / 60
        return .pens("\(doses.count) doses within \(Durations.text(max(minutes, 1))): one injection")
    }

    /// "1u and 1.5u".
    static func amounts(_ doses: [PenDose]) -> String {
        doses.map { units($0.units) }.formatted(.list(type: .and).locale(AppLanguage.current.locale))
    }

    static func question(_ question: PenQuestion, now: Date) -> String {
        guard question.same else { return "\(amounts(question.doses)) · \(when(question.t, now: now))" }
        let pen = String(localized: .pens("From the pen: \(units(question.units)), \(Words.time(question.t))"))
        guard let typed = question.candidates.first, question.candidates.count == 1 else {
            return pen + "\n" + String(localized: .pens("\(question.candidates.count) doses you logged are near it"))
        }
        return pen + "\n" + String(localized: .pens("Logged by hand: \(units(typed.units)), \(Words.time(typed.t))"))
    }

    /// Under a treatment that a pen brought.
    static func from(_ entry: Treatment) -> LocalizedStringResource {
        entry.pr.flatMap { $0 > 0 ? .pens("From the pen · \(units($0)) primed") : nil } ?? .pens("From the pen")
    }

    static func title(_ question: PenQuestion) -> LocalizedStringResource {
        question.same ? .pens("Same Injection?") : .pens("Priming or Injected?")
    }

    static func by(_ typed: PenTyped) -> LocalizedStringResource {
        switch typed.by {
        case .phone: .pens("Logged on this iPhone")
        case .mac: .pens("Logged on a Mac")
        case .follower: .pens("Logged by someone who follows you")
        }
    }

    /// Why no pen can be read; nil = one can. `hasNfc`: this iPhone's.
    static func why(_ block: PenBlock?, hasNfc: Bool) -> LocalizedStringResource? {
        switch block {
        case .noLogic: .pens("This build of Sukrara can't read pens")
        case .notYours: .pens("Only with your own glucose: this insulin would go into someone else's log")
        case .otherPhone: .pens("Your other phone keeps your log: read the pen with it")
        case .site: .pens("Not while your log is on Nightscout")
        case .noSource: .pens("Needs your own glucose first, in Settings › Source")
        case .noNfc: .pens("This iPhone can't scan pens")
        case nil: hasNfc ? nil : .pens("This iPhone can't scan pens")
        }
    }

    static func status(_ session: PenSession) -> LocalizedStringResource {
        switch session.status {
        case .logged: session.primed > 0 ? .pens("Logged · \(units(session.primed)) primed") : .pens("Logged")
        case .merged:
            session.mergedFrom.map { .pens("Logged · replaced the \(units($0)) you logged by hand") } ?? .pens("Logged")
        case .corrected: .pens("Logged · changed by you")
        case .priming: .pens("Only priming")
        case .waiting:
            session.question == nil ? .pens("Waiting: an injection may follow") : .pens("Priming or injected?")
        case .review: .pens("Not logged: the pen's clock changed")
        case .notLogged: .pens("Not logged")
        case .before: .pens("Not logged: before the pen was added")
        case .ignored: .pens("Not used: its time is later than now")
        }
    }

    static func title(_ end: PenScanEnd) -> LocalizedStringResource {
        switch end {
        case .timedOut: .pens("No Pen Found")
        case .notAPen: .pens("Not a Pen Sukrara Can Read")
        case .brokeOff: .pens("Couldn't Read the Pen")
        case .closed, .noNfc, .notAllowed, .other: .pens("Couldn't Scan")
        }
    }

    static func text(_ end: PenScanEnd) -> LocalizedStringResource {
        switch end {
        case .timedOut:
            .pens(
                "Hold the end of the pen, where the dose shows, to the top of the iPhone, beside the camera. A thick case can be in the way."
            )
        case .notAPen: .pens("Sukrara reads the NovoPen 6 and the NovoPen Echo Plus.")
        case .brokeOff:
            .pens(
                "Nothing was logged, and the pen keeps its doses. Turn its dial to 0 and hold it still until iPhone shows a check mark."
            )
        case .closed, .noNfc, .notAllowed, .other: .pens("iPhone didn't open the scan. Try again in a moment.")
        }
    }

    static func text(_ trouble: PenTrouble) -> LocalizedStringResource {
        switch trouble {
        case .changed:
            .pens("Your log changed meanwhile, so nothing was written. Read the pen again: it keeps its doses.")
        case .notStored: .pens("iPhone couldn't store it. Nothing was logged, and the pen keeps its doses.")
        case .notAllowed: .pens("Where your glucose comes from changed meanwhile. Nothing was logged.")
        }
    }
}
