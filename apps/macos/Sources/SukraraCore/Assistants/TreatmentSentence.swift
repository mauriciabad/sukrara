// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What a person said (*18 de lenta y 4 de rápida*) → treatments, by the commands of contracts/assistants (README).
/// Android and Windows run the same in Kotlin.
public enum TreatmentSentence {
    /// The languages it reads: the one the recogniser listened in, not the app's.
    public static let languages: Set<String> = ["es", "ca", "en"]

    private static let maxLength = 400
    private static let grammars = [
        "es": SentenceGrammar(SentenceRules.es), "ca": SentenceGrammar(SentenceRules.ca),
        "en": SentenceGrammar(SentenceRules.en),
    ]

    /// `language`: one of `languages`, with a region or not (`es-ES`). `before`: what the form holds, which *no, 9
    /// unidades* corrects.
    public static func read(
        _ text: String, language: String, now: Date = .now, zone: TimeZone = .current,
        usual: UsualAmounts = UsualAmounts(), before: [SaidTreatment] = []
    ) -> Said {
        let code = String(language.lowercased().prefix { $0 != "-" && $0 != "_" })
        guard let grammar = grammars[code], text.utf16.count <= maxLength else {
            return Said(unclear: Unclear(why: .unknown))
        }
        let pieces = SentenceGrammar.pieces(
            text.replacingOccurrences(of: SentenceRules.spaces, with: " ", options: .regularExpression))
        // each word with the piece it was written in; commas only between words
        var words: [(word: String, piece: Int)] = []
        for (i, piece) in pieces.enumerated() {
            for word in SentenceGrammar.words(piece) where word != "," || (words.last?.word ?? ",") != "," {
                words.append((word, i))
            }
        }
        if words.last?.word == "," { words.removeLast() }
        if words.isEmpty { return Said(unclear: Unclear(why: .nothing)) }

        let (readings, stuck) = grammar.read(words.map(\.word))
        let reader = SentenceReader(now: now, zone: zone, usual: usual, before: before)
        let all = readings.map { reader.said(Command($0)) }
        // one that can't be what was meant leaves the other: *la lenta treinta y dos unidades* isn't 30 and two units
        let good = all.filter { $0.unclear == nil || $0.unclear?.why == .odd }
        if let said = good.first, good.allSatisfy({ $0 == said }) { return said }
        if good.isEmpty, let why = Why.allCases.first(where: { why in all.contains { $0.unclear?.why == why } }) {
            return Said(unclear: Unclear(why: why))
        }
        let from = all.isEmpty && stuck < words.count ? words[stuck].piece : 0
        return Said(unclear: Unclear(why: .unknown, words: pieces[from...].joined(separator: " ")))
    }
}

/// What the notes of a command add up to ({ } in contracts/assistants/sentences/common.json).
private struct Command {
    typealias Hours = Range<Double>

    /// `what`: a kind; `units` or `bare` when only the amount was said.
    var doses: [(what: String, amount: Double?, odd: OddAmount?)] = []
    /// None, one for all, or one for each dose. `hour`: of a clock time; nil = minutes ago. `within`: *de la tarde*.
    var times: [(minutes: Double, hour: Double?, within: Hours?)] = []
    /// *He cenado*: said without a time, it is only true at that time of the day.
    var meals: [Hours] = []
    var corrects = false
    /// A kind, `insulin`, `it` or `all`.
    var removes: String?
    /// *He comido 45 gramos y me he puesto 5 de rápida*: one time isn't for both.
    var hasTwoVerbs = false

    init(_ notes: [String]) {
        var sum: Double?, what = "", odd: OddAmount?, hour: Double?, within: Hours?
        for note in notes {
            let hours = note.components(separatedBy: "to").compactMap(Double.init)
            if hours.count == 2 {
                within = hours[0]..<hours[1]
            } else if let number = Double(note) {
                sum = (sum ?? 0) + number
            } else if note.first == "x", let times = Double(note.dropFirst()) {
                hour = sum
                sum = (sum ?? 0) * times
            } else if note == "dose" {
                doses.append((what, sum, odd))
                meals += [within].compactMap { $0 }
                (sum, what, odd, within) = (nil, "", nil, nil)
            } else if note == "ago" || note == "clock" {
                times.append((sum ?? 0, note == "ago" ? nil : hour, within))
                (sum, within) = (nil, nil)
            } else if note == "remove" {
                (removes, what) = (what, "")
            } else if note == "fix" {
                corrects = true
            } else if note == "verb" {
                hasTwoVerbs = hasTwoVerbs || !doses.isEmpty
            } else if let mark = OddAmount(rawValue: note) {
                odd = mark
            } else {
                what = note
            }
        }
        meals += [within].compactMap { $0 }
    }
}

private struct SentenceReader {
    let now: Date
    let zone: TimeZone
    let usual: UsualAmounts
    let before: [SaidTreatment]

    func said(_ command: Command) -> Said {
        func not(_ why: Why) -> Said { Said(unclear: Unclear(why: why)) }
        var form = before, out = Said(corrects: command.corrects || command.removes != nil)
        if let what = command.removes {
            let gone = form.map(\.kind).filter {
                [$0.rawValue, "it", "all"].contains(what) || what == "insulin" && $0 != .carbs
            }
            guard gone.count == 1 || what == "all" && !gone.isEmpty else { return not(.correction) }
            out.removes = Set(gone)
            form.removeAll { gone.contains($0.kind) }
        }
        if command.corrects && form.isEmpty { return not(.correction) }

        let count = command.doses.count, insulin = form.filter { $0.kind != .carbs }
        for dose in command.doses {
            // *no, 9 unidades* is of the insulin that is there; *9 unidades*, and nothing else, is rapid
            let there = dose.what == "bare" ? form : insulin
            let old = command.corrects && there.count == 1 ? there[0] : nil
            let named = Treatment.Kind(rawValue: dose.what)
            let isAlone = dose.what == "units" && !command.corrects && count == 1
            guard let kind = named ?? old?.kind ?? (isAlone ? .rapid : nil) else {
                return not(command.corrects ? .correction : .kind)
            }
            guard let amount = dose.amount ?? old?.amount, amount > 0 else {
                return not(command.corrects ? .correction : .noAmount)
            }
            guard var said = treatment(kind, amount, dose.odd) else { return not(.limit) }
            if named == nil, kind != .carbs, !isSure(&said, form, command.corrects) { return not(.kind) }

            let isThere = form.contains { $0.kind == kind }
            if out.treatments.contains(where: { $0.kind == kind }) || isThere && !command.corrects {
                return not(.twice)
            }
            if command.corrects && !isThere {
                // the kind was heard wrong: it is the amount of the other one. Else all that is there is said again
                if count == 1, kind != .carbs, let old, old.amount == said.amount {
                    out.removes.insert(old.kind)
                } else if !form.allSatisfy({ f in command.doses.contains { $0.what == f.kind.rawValue } }) {
                    return not(.correction)
                }
            }
            out.treatments.append(said)
        }
        // *no 9 de rápida* over that very amount denies it; the same amount elsewhere may be the one that is meant
        let kinds = Set(out.treatments.map(\.kind))
        let same = form.filter { f in
            !out.removes.contains(f.kind)
                && out.treatments.contains { $0.amount == f.amount && ($0.kind == f.kind || !kinds.contains(f.kind)) }
        }
        if !same.isEmpty { return not(command.corrects ? .correction : .sameAmount) }

        let times = command.times.map(pick), isEach = times.count == count
        guard !times.contains(nil), isEach || times.isEmpty || times.count == 1 && !command.hasTwoVerbs,
            !times.isEmpty || command.meals.allSatisfy({ isWithin($0, minuteNow) })
        else { return not(.time) }
        if command.corrects && count == 0 {
            // *no, hace una hora* over two that each have their own time: which?
            guard form.allSatisfy({ $0.time == form[0].time }) else { return not(.correction) }
            out.treatments = form.map { SaidTreatment(kind: $0.kind, amount: $0.amount) }
        }
        for i in out.treatments.indices where !times.isEmpty {
            let time = times[isEach ? i : 0]
            out.treatments[i].time = time == .ago(0) ? nil : time
        }
        if out.treatments.contains(where: { $0.odd != nil }) { out.unclear = Unclear(why: .odd) }
        return out
    }

    // MARK: Amounts

    /// As the form rounds and limits it; nil = too much.
    private func treatment(_ kind: Treatment.Kind, _ value: Double, _ odd: OddAmount?) -> SaidTreatment? {
        let amount = kind == .carbs ? (value + 0.5).rounded(.down) : (value * 10 + 0.5).rounded(.down) / 10
        guard value <= (kind == .carbs ? SentenceRules.carbs : SentenceRules.insulin) else { return nil }
        let isEnough = odd == .few && amount >= SentenceRules.oddFew
        return SaidTreatment(kind: kind, amount: amount, odd: (isEnough ? nil : odd) ?? self.odd(kind, amount))
    }

    private func known(_ kind: Treatment.Kind) -> [Double] {
        kind == .rapid ? usual.rapid : kind == .long ? usual.long : usual.carbs
    }

    /// Unlike what they usually take, or a lot while that isn't known.
    private func odd(_ kind: Treatment.Kind, _ amount: Double) -> OddAmount? {
        typealias R = SentenceRules
        let more = kind == .carbs ? R.oddUsualCarbsMore : R.oddUsualRapidMore
        let most = kind == .rapid ? R.oddRapid : kind == .long ? R.oddLong : R.oddCarbs
        let isTheirs = known(kind).contains {
            kind == .long ? isNear($0, amount) : amount <= max($0 * R.oddUsualTimes, $0 + more)
        }
        if isTheirs { return nil }
        if isOthers(kind, amount) { return .otherInsulin }
        return isKnown(kind) || amount > most ? .far : nil
    }

    private func isKnown(_ kind: Treatment.Kind) -> Bool { Double(known(kind).count) >= SentenceRules.oddUsualNeeds }

    /// About what they take of the other insulin.
    private func isOthers(_ kind: Treatment.Kind, _ amount: Double) -> Bool {
        kind == .rapid && usual.long.contains { isNear($0, amount) }
            || kind == .long && usual.rapid.contains { abs($0 - amount) <= max(1, $0 * SentenceRules.oddUsualSame) }
    }

    /// About this dose of the long-acting.
    private func isNear(_ long: Double, _ amount: Double) -> Bool {
        abs(long - amount) <= max(SentenceRules.oddUsualLongMore, long * SentenceRules.oddUsualLongShare)
    }

    /// An amount without its kind may be what was heard of *9 unidades de Toujeo*, so it has to fit. While nobody knows what
    /// this person takes, it is to be looked at.
    private func isSure(_ t: inout SaidTreatment, _ form: [SaidTreatment], _ corrects: Bool) -> Bool {
        let isKnown = isKnown(t.kind)
        if isOthers(t.kind, t.amount) || t.odd == .far { return false }
        if !corrects && !isKnown && t.amount > SentenceRules.oddUnitsOnly { return false }
        if !corrects && form.contains(where: { $0.kind == .long && isNear($0.amount, t.amount) }) { return false }
        if !isKnown && t.odd == nil { t.odd = .kind }
        return true
    }

    // MARK: Times

    private var minuteNow: Int {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let c = calendar.dateComponents([.hour, .minute], from: now)
        return c.hour! * 60 + c.minute!
    }

    /// Minutes from one time of the day to the next that is the other.
    private func from(_ a: Int, to b: Int) -> Int { ((b - a) % 1440 + 1440) % 1440 }

    private func isWithin(_ hours: Command.Hours, _ minute: Int) -> Bool {
        Double(from(Int(hours.lowerBound) * 60, to: minute)) < (hours.upperBound - hours.lowerBound) * 60
    }

    /// The last time a clock showed it, in the part of the day that was said; nil = too long ago to be sure.
    private func pick(_ time: (minutes: Double, hour: Double?, within: Command.Hours?)) -> TreatmentForm.When.Pick? {
        let minutes = Int(time.minutes.rounded())
        guard let hour = time.hour else { return time.minutes <= SentenceRules.minutesAgo ? .ago(minutes) : nil }
        guard 0..<1440 ~= minutes, hour == hour.rounded() else { return nil }
        // both halves of the day, unless it says which one
        let ways = (hour == 0 || hour > 12 ? [minutes] : [minutes % 720, minutes % 720 + 720])
            .filter { minute in time.within.map { isWithin($0, minute) } ?? true }
        let most = ways.count > 1 ? SentenceRules.clockHours : SentenceRules.clockHoursNamed
        guard let ago = ways.map({ from($0, to: minuteNow) }).min(), Double(ago) <= 60 * most else { return nil }
        let today = TreatmentForm.Day(now, zone: zone)
        return .at(ago > minuteNow ? today.adding(-1, zone: zone) : today, minute: from(ago, to: minuteNow))
    }
}
