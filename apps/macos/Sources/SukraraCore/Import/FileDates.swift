// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The local times of a glucose file (`Device Timestamp`) in whatever layout LibreView wrote them; Android's
/// `FileDates.kt`, rule for rule (contracts/history/glucose-files.json). The account's language and country decide it,
/// or the spreadsheet app that saved the file again: the date's three numbers in any order a country uses, separated by
/// `-`, `/`, `.` or spaces, a year of two or four digits, an hour of one or two, a 24-hour clock or AM / PM as
/// languages write it, before or after the time.
///
/// Which number is the day isn't written in the cell: the file decides (`Vote`). The order every cell fits wins; of
/// several, the one that keeps the rows in order, then the one whose dates aren't in the future and end nearest now,
/// then day first.
enum FileDates {
    /// Which of a cell's three date numbers is the day, the month and the year.
    enum Order: Int, CaseIterable { case dayMonthYear, monthDayYear, yearMonthDay }

    /// One cell's numbers as written (`pm` nil: a 24-hour clock).
    struct Parts: Equatable {
        var a: Int, aDigits: Int, b: Int, c: Int, cDigits: Int
        var hour: Int, minute: Int, second: Int
        var pm: Bool?
    }

    /// What languages write for AM and PM, lower case, without dots and spaces (CLDR's day periods of LibreView's
    /// languages).
    private static let am: Set<String> = ["am", "a", "πμ", "午前", "上午", "오전", "ص", "vorm", "fm", "de"]
    private static let pm: Set<String> = ["pm", "p", "μμ", "午後", "下午", "오후", "م", "nachm", "em", "du"]

    /// Splits a cell into its numbers; nil when it isn't a date and a time.
    static func split(_ cell: String) -> Parts? {
        var text: [Unicode.Scalar] = []
        for c in cell.unicodeScalars {
            // a no-break, narrow or thin space is a space; one of them in a row
            if c.isASCII ? c == " " || (0x09...0x0D).contains(c.value) : c.properties.isWhitespace || c == "\u{200B}" {
                if !text.isEmpty, text.last != " " { text.append(" ") }
            } else {
                text.append(c)
            }
        }
        if text.last == " " { text.removeLast() }
        var i = 0
        func number(_ most: Int) -> (value: Int, digits: Int)? {
            let start = i
            var value = 0
            while i < text.count, i - start < most, let d = digit(text[i]) {
                value = value * 10 + d
                i += 1
            }
            return i > start ? (value, i - start) : nil
        }
        func separator() -> Bool {
            var j = i
            if j < text.count, text[j] == " " { j += 1 }
            guard j < text.count, ["-", "/", "."].contains(text[j]) else { return false }
            j += 1
            if j < text.count, text[j] == " " { j += 1 }
            i = j
            return true
        }
        guard let a = number(4), separator(), let b = number(2), separator(), let c = number(4) else { return nil }
        if i < text.count, text[i] == "." { i += 1 }
        let rest = Array(text[i...])
        guard let time = time(rest) else { return nil }
        var marker = ""
        for c in rest[..<time.from] + rest[time.to...] where c != " " && c != "." && c != "," {
            marker.unicodeScalars.append(c)
        }
        marker = marker.lowercased()
        if marker.hasPrefix("t") { marker.removeFirst() }  // ISO's date-time separator
        var isAfternoon: Bool?
        if !marker.isEmpty {
            if am.contains(marker) {
                isAfternoon = false
            } else if pm.contains(marker) {
                isAfternoon = true
            } else {
                return nil
            }
        }
        return Parts(
            a: a.value, aDigits: a.digits, b: b.value, c: c.value, cDigits: c.digits, hour: time.hour,
            minute: time.minute,
            second: time.second, pm: isAfternoon)
    }

    private static func digit(_ c: Unicode.Scalar) -> Int? {
        c.value >= 0x30 && c.value <= 0x39 ? Int(c.value) - 0x30 : nil
    }

    /// The first time in `s`: `21:15`, `21.15` (Finnish, Danish), `21 h 15` (French Canada); seconds and a fraction
    /// optional.
    private static func time(_ s: [Unicode.Scalar]) -> (hour: Int, minute: Int, second: Int, from: Int, to: Int)? {
        func two(_ at: Int) -> Int? {
            guard at + 1 < s.count, let x = digit(s[at]), let y = digit(s[at + 1]) else { return nil }
            return x * 10 + y
        }
        func isDigit(_ at: Int) -> Bool { at < s.count && digit(s[at]) != nil }
        for from in s.indices where isDigit(from) && (from == 0 || !isDigit(from - 1)) {
            var hour = digit(s[from])!
            var i = from + 1
            if isDigit(i) {
                hour = hour * 10 + digit(s[i])!
                i += 1
            }
            if i < s.count, s[i] == ":" || s[i] == "." {
                i += 1
            } else {
                if i < s.count, s[i] == " " { i += 1 }
                guard i < s.count, s[i] == "h" else { continue }
                i += 1
                if i < s.count, s[i] == " " { i += 1 }
            }
            guard let minute = two(i) else { continue }
            i += 2
            guard !isDigit(i) else { continue }
            guard i < s.count, s[i] == ":" || s[i] == ".", let second = two(i + 1), !isDigit(i + 3) else {
                return (hour, minute, 0, from, i)
            }
            i += 3
            if i < s.count, s[i] == "." || s[i] == ",", isDigit(i + 1) {
                var end = i + 1
                while isDigit(end) { end += 1 }
                if end - i - 1 <= 9 { i = end }
            }
            return (hour, minute, second, from, i)
        }
        return nil
    }

    /// The cell's wall clock read in `order`, as seconds since 1970 as if it were UTC; nil when it doesn't fit (no such
    /// day, month or hour).
    static func local(_ p: Parts, _ order: Order) -> Int? {
        let isYearLast = p.aDigits <= 2 && (p.cDigits == 2 || p.cDigits == 4)
        // a two-digit year is this century's
        let last = p.cDigits == 2 ? 2000 + p.c : p.c
        let date: (year: Int, month: Int, day: Int)
        switch order {
        case .yearMonthDay:
            guard p.aDigits == 4, p.cDigits <= 2 else { return nil }
            date = (p.a, p.b, p.c)
        case .dayMonthYear:
            guard isYearLast else { return nil }
            date = (last, p.b, p.a)
        case .monthDayYear:
            guard isYearLast else { return nil }
            date = (last, p.a, p.b)
        }
        let hour: Int
        switch p.pm {
        case nil:
            guard p.hour <= 23 else { return nil }
            hour = p.hour
        case false?:
            guard p.hour <= 12 else { return nil }
            hour = p.hour == 12 ? 0 : p.hour
        case true?:
            guard (1...12).contains(p.hour) else { return nil }
            hour = p.hour == 12 ? 12 : p.hour + 12
        }
        guard p.minute <= 59, p.second <= 59 else { return nil }
        return seconds(date.year, date.month, date.day).map { $0 + hour * 3600 + p.minute * 60 + p.second }
    }

    /// The first second of a day, as if UTC; nil when there is no such day.
    static func seconds(_ year: Int, _ month: Int, _ day: Int) -> Int? {
        guard (1...12).contains(month), day >= 1 else { return nil }
        let first = ReadingsFileStore.Month.days(year, month)
        let next =
            month == 12 ? ReadingsFileStore.Month.days(year + 1, 1) : ReadingsFileStore.Month.days(year, month + 1)
        guard day <= next - first else { return nil }
        return (first + day - 1) * 86_400
    }

    /// Which order a file's cells are in, counted a cell at a time in the file's order, so that a file of years is
    /// never held.
    struct Vote {
        private struct Tally {
            let order: Order
            var fits = 0
            var misfit: String?
            var previous: Int?
            var back = 0
            var forward = 0
            var steps = 0
            var future = 0
            var newest: Int?
        }

        private var tallies = Order.allCases.map { Tally(order: $0) }
        /// The phone's wall clock (`local`'s seconds): the file was just downloaded.
        private let now: Int?

        init(now: Int?) { self.now = now }

        /// Counts `p` (`cell` as written: the example shown when it is the first one an order can't read).
        mutating func add(_ p: Parts, _ cell: String) {
            for i in tallies.indices {
                guard let at = local(p, tallies[i].order) else {
                    if tallies[i].misfit == nil { tallies[i].misfit = cell }
                    continue
                }
                tallies[i].fits += 1
                if let before = tallies[i].previous {
                    tallies[i].steps += 1
                    if at < before { tallies[i].back += 1 } else if at > before { tallies[i].forward += 1 }
                }
                tallies[i].previous = at
                if let now, at > now + 86_400 { tallies[i].future += 1 }
                tallies[i].newest = max(tallies[i].newest ?? at, at)
            }
        }

        /// The order every cell counted fits; nil when none does.
        var order: Order? {
            tallies.filter { $0.misfit == nil }.min { key($0) < key($1) }?.order
        }

        private func key(_ t: Tally) -> (Int, Int, Int, Int) {
            let away = now.map { abs(($0 - (t.newest ?? $0)) / 60) } ?? 0
            return (min(t.back, t.forward), t.future, away, t.order.rawValue)
        }

        /// Whether `order`'s times run oldest first (most steps forward).
        func isOldestFirst(_ order: Order) -> Bool {
            let t = tallies[order.rawValue]
            return t.steps - t.back >= t.back
        }

        /// The first cell the best order can't read; nil when one reads them all.
        var misfit: String? {
            guard order == nil else { return nil }
            var best = tallies[0]
            for t in tallies where t.fits > best.fits { best = t }
            return best.misfit
        }
    }

    /// A time zone's wall clocks as instants; keeps the last day's offset, for a file's rows are near each other.
    struct Zone {
        private let zone: TimeZone
        private var steady: (day: Int, offset: Int)?

        init(_ zone: TimeZone) { self.zone = zone }

        private func offset(_ t: Int) -> Int { zone.secondsFromGMT(for: Date(timeIntervalSince1970: TimeInterval(t))) }

        /// The instants (epoch s) `local` may be: two in the hour a clock change repeats, else the same twice. A wall
        /// clock that a change skipped counts from before it.
        private mutating func instants(_ local: Int) -> (earlier: Int, later: Int) {
            let day = local.quotientAndRemainder(dividingBy: 86_400).quotient
            if let steady, steady.day == day { return (local - steady.offset, local - steady.offset) }
            let before = offset(day * 86_400 - 86_400), after = offset(day * 86_400 + 2 * 86_400)
            if before == after {
                steady = (day, before)
                return (local - before, local - before)
            }
            let first = local - before, second = local - after
            switch (offset(first) == before, offset(second) == after) {
            case (true, true): return (min(first, second), max(first, second))
            case (false, true): return (second, second)
            default: return (first, first)
            }
        }

        /// The instant of `local`. In the hour a clock change repeats it goes by the file's direction from the device's
        /// `previous` one: that hour isn't folded onto the first.
        mutating func instant(_ local: Int, previous: Int?, isOldestFirst: Bool) -> Int {
            let (earlier, later) = instants(local)
            guard earlier != later, let previous else { return isOldestFirst ? earlier : later }
            if isOldestFirst { return earlier >= previous ? earlier : later }
            return later <= previous ? later : earlier
        }

        /// The wall clock of `t`, as `local`'s seconds.
        func local(_ t: Date) -> Int { Int(t.timeIntervalSince1970) + zone.secondsFromGMT(for: t) }
    }
}
