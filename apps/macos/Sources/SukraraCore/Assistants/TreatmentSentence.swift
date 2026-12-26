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
        // *la lenta treinta y dos unidades* isn't 30 and two units. Any other second way to read it may be what was meant, so it
        // asks: *lantus twenty five minutes ago* has no amount
        let commands = readings.map(Command.init), whole = commands.filter(\.isWhole)
        let all = (whole.isEmpty ? commands : whole).map(reader.said)
        if let why = Why.allCases.first(where: { why in why != .odd && all.contains { $0.unclear?.why == why } }) {
            return Said(unclear: Unclear(why: why))
        }
        if let said = all.first, all.allSatisfy({ $0 == said }) { return said }
        let from = all.isEmpty && stuck < words.count ? words[stuck].piece : 0
        return Said(unclear: Unclear(why: .unknown, words: pieces[from...].joined(separator: " ")))
    }
}

/// What the notes of a command add up to ({ } in contracts/assistants/sentences/common.json).
private struct Command {
    typealias Hours = Range<Double>

    /// `what`: a kind; `units` or `bare` when only the amount was said. `meal`: *he cenado*, it was at that time of the day.
    var doses: [(what: String, amount: Double?, odd: OddAmount?, meal: Hours?)] = []
    /// None, one for all, or one for each dose. `hour`: of a clock time (-1: it has none); nil = minutes ago. `within`: *de la tarde*.
    var times: [(minutes: Double, hour: Double?, within: Hours?)] = []
    /// *Acabo de*: now, unless a time is said.
    var isNow = false
    var corrects = false
    /// *Cambia la lenta a 6* is about the long-acting, *no, 6 de lenta* about whatever was heard.
    var changes = false
    /// A kind, `insulin`, `it` or `all`.
    var removes: String?
    /// *He comido 45 gramos y me he puesto 5 de rápida*: one time isn't for both.
    var hasTwoVerbs = false

    /// Each amount has a kind of its own, else a number was cut in two; *9 unidades* are rapid when nothing but carbs is beside them.
    /// And one time isn't for two verbs.
    var isWhole: Bool {
        let kinds = Set(doses.map(\.what))
        return kinds.count == doses.count && !(hasTwoVerbs && times.count == 1 && times[0].minutes > 0)
            && (doses.count < 2
                || !kinds.contains("bare") && (!kinds.contains("units") || kinds == ["units", "carbs"]))
    }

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
                // *it was 3* may have been *it was at 3*
                doses.append((what, sum, odd == .kind && what != "bare" ? nil : odd, within))
                (sum, what, odd, within) = (nil, "", nil, nil)
            } else if note == "meal" {
                doses[doses.count - 1].meal = within ?? doses[doses.count - 1].meal
                within = nil
            } else if note == "ago" || note == "clock" {
                times.append((sum ?? 0, note == "ago" ? nil : hour ?? -1, within))
                (sum, within) = (nil, nil)
            } else if note == "remove" {
                (removes, what) = (what, "")
            } else if note == "fix" || note == "change" {
                (corrects, changes) = (true, note == "change")
            } else if note == "now" {
                isNow = true
            } else if note == "verb" {
                hasTwoVerbs = hasTwoVerbs || !doses.isEmpty
            } else if let mark = OddAmount(rawValue: note) {
                odd = mark
            } else {
                what = note
            }
        }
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
        // *no, de lenta* corrects what was heard; anywhere else a kind alone lacks its amount
        let isKindOnly = command.corrects && count == 1 && command.doses[0].amount == nil
        if !isKindOnly && command.isWhole && command.doses.contains(where: { $0.amount == nil }) {
            return not(.noAmount)
        }
        for dose in command.doses {
            // *no, 9 unidades* is of the insulin that is there
            let there = dose.what == "bare" ? form : insulin
            let old = command.corrects && there.count == 1 ? there[0] : nil
            let named = Treatment.Kind(rawValue: dose.what)
            let isRapid = dose.what == "units" && !command.corrects && command.isWhole
            guard let kind = named ?? old?.kind ?? (isRapid ? .rapid : nil) else {
                return not(command.corrects ? .correction : .kind)
            }
            guard let amount = dose.amount ?? old?.amount, amount > 0 else {
                return not(command.corrects ? .correction : .noAmount)
            }
            let odd = isKindOnly ? .amount : kind == .carbs && dose.what == "bare" ? dose.odd ?? .few : dose.odd
            guard var said = treatment(kind, amount, odd) else { return not(.limit) }
            if named == nil, kind != .carbs, !isSure(&said, form, command.corrects) { return not(.kind) }
            if isRapid && count > 1 && said.odd == nil { said.odd = .kind }

            let isThere = form.contains { $0.kind == kind }
            if out.treatments.contains(where: { $0.kind == kind }) || isThere && !command.corrects {
                return not(.twice)
            }
            if command.corrects && !isThere {
                // the kind was heard wrong: it is the amount of the other one. Else all that is there is said again
                if count == 1, kind != .carbs, !command.changes, let old, old.amount == said.amount {
                    out.removes.insert(old.kind)
                    said.time = old.time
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

        let meals = command.doses.map(\.meal), isEach = command.times.count == count
        var times = command.times.indices.map { i in
            pick(command.times[i], (isEach ? [meals[i]] : meals).compactMap { $0 })
        }
        guard !times.contains(nil),
            isEach || times.isEmpty || times == [.now] || times.count == 1 && !command.hasTwoVerbs,
            !times.isEmpty || meals.allSatisfy({ $0.map { isWithin($0, minuteNow) } ?? true }),
            // *acabo de comer 45 gramos y 6 de rápida hace media hora*: now, or half an hour ago?
            !command.isNow || count < 2 || times.count != 1 || times == [.now], !isHalfOpen(command, times)
        else { return not(.time) }
        if times.isEmpty && command.isNow { times = [.now] }
        if command.corrects && count == 0 {
            // *no, hace una hora* over two that each have their own time: which?
            guard form.allSatisfy({ ($0.time ?? .now) == (form[0].time ?? .now) }) else { return not(.correction) }
            out.treatments = form.map { SaidTreatment(kind: $0.kind, amount: $0.amount) }
        }
        for i in out.treatments.indices where !times.isEmpty {
            out.treatments[i].time = times[times.count > 1 ? i : 0]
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
        return SaidTreatment(kind: kind, amount: amount, odd: self.odd(kind, amount) ?? (isEnough ? nil : odd))
    }

    private func known(_ kind: Treatment.Kind) -> [Double] {
        kind == .rapid ? usual.rapid : kind == .long ? usual.long : usual.carbs
    }

    /// Unlike what they usually take, or a lot while that isn't known.
    private func odd(_ kind: Treatment.Kind, _ amount: Double) -> OddAmount? {
        typealias R = SentenceRules
        // while only the other insulin is known, that one says how much is a lot
        let most =
            kind == .carbs
            ? R.oddCarbs
            : kind == .rapid
                ? min(R.oddRapid, usual.long.max() ?? R.oddRapid)
                : min(R.oddLong, (usual.rapid.max() ?? 99) * R.oddLongTimes)
        let isTheirs = known(kind).contains {
            let more =
                kind == .carbs ? R.oddUsualCarbsMore : $0 < R.oddUsualSmall ? R.oddUsualSmallMore : R.oddUsualMore
            return kind == .long ? isNear($0, amount, more) : amount <= max($0 * R.oddUsualTimes, $0 + more)
        }
        if isTheirs { return nil }
        if isOthers(kind, amount) { return .otherInsulin }
        return isKnown(kind) || amount > most ? .far : nil
    }

    /// The long-acting is about the same every day, so one is enough.
    private func isKnown(_ kind: Treatment.Kind) -> Bool {
        Double(known(kind).count) >= (kind == .long ? SentenceRules.oddUsualNeedsLong : SentenceRules.oddUsualNeeds)
    }

    /// About what they take of the other insulin.
    private func isOthers(_ kind: Treatment.Kind, _ amount: Double) -> Bool {
        kind == .rapid && usual.long.contains { isNear($0, amount) }
            || kind == .long && usual.rapid.contains { abs($0 - amount) <= max(1, $0 * SentenceRules.oddUsualSame) }
    }

    /// About this dose of the long-acting.
    private func isNear(_ long: Double, _ amount: Double, _ more: Double = SentenceRules.oddUsualMore) -> Bool {
        abs(long - amount) <= max(more, long * SentenceRules.oddUsualLongShare)
    }

    /// An amount without its kind may be what was heard of *9 unidades de Toujeo*, so it has to fit. While nobody knows what
    /// this person takes of both, it is to be looked at.
    private func isSure(_ t: inout SaidTreatment, _ form: [SaidTreatment], _ corrects: Bool) -> Bool {
        let isKnown = isKnown(t.kind), kind = corrects ? t.kind : .long
        let isNearForm = form.contains { $0.kind == kind && isNear($0.amount, t.amount) }
        // a correction is near what it corrects, anything else isn't near the long-acting that is there
        if isOthers(t.kind, t.amount) || t.odd == .far && (isKnown || !corrects || !isNearForm) { return false }
        if !corrects && isNearForm { return false }
        let isBothKnown = isKnown && (corrects || !usual.takesLong || !usual.long.isEmpty)
        if !isBothKnown && t.odd == nil { t.odd = .kind }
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

    /// *He cenado a las 9 y 18 de lenta a las 8*, said at 8:30 am: two hours of the clock far apart, and one may be of the other half
    /// of the day.
    private func isHalfOpen(_ command: Command, _ times: [TreatmentForm.When.Pick?]) -> Bool {
        let agos = times.compactMap { if case .at(_, let minute)? = $0 { from(minute, to: minuteNow) } else { nil } }
        let isOpen = zip(command.times, command.doses).contains { time, dose in
            time.within == nil && dose.meal == nil && 1...12 ~= time.hour ?? 0
        }
        return isOpen && Double((agos.max() ?? 0) - (agos.min() ?? 0)) > 60 * SentenceRules.clockHours
    }

    /// The last time a clock showed it, in the part of the day that was said or that is the meal's; nil = too long ago to be sure.
    private func pick(
        _ time: (minutes: Double, hour: Double?, within: Command.Hours?), _ meals: [Command.Hours]
    ) -> TreatmentForm.When.Pick? {
        let minutes = Int(time.minutes.rounded())
        guard let hour = time.hour else {
            return !(0...SentenceRules.minutesAgo ~= time.minutes) ? nil : minutes == 0 ? .now : .ago(minutes)
        }
        guard 0..<1440 ~= minutes, hour >= 0, hour == hour.rounded() else { return nil }
        // both halves of the day, unless it says which one
        let isOne = hour == 0 || hour > 12, within = time.within.map { [$0] } ?? (isOne ? [] : meals)
        let ways = (isOne ? [minutes] : [minutes % 720, minutes % 720 + 720])
            .filter { minute in within.allSatisfy { isWithin($0, minute) } }
        let most = ways.count > 1 ? SentenceRules.clockHours : SentenceRules.clockHoursNamed
        guard let ago = ways.map({ from($0, to: minuteNow) }).min(), Double(ago) <= 60 * most else { return nil }
        let today = TreatmentForm.Day(now, zone: zone)
        return .at(ago > minuteNow ? today.adding(-1, zone: zone) : today, minute: from(ago, to: minuteNow))
    }
}
