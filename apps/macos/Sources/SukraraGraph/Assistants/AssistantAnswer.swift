// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What an answer is made from: the same data the card, the Glucose Report and the Treatments window show.
public struct AssistantFacts: Sendable {
    /// Whose glucose it is, as its source says it.
    public enum Whose: Equatable, Sendable {
        case person(String)
        /// The source names nobody, and it says enough by itself that it is another's.
        case source(String)
        /// Another person's, whose name isn't known or isn't to be said.
        case unnamed
    }

    /// Where `treatments` come from, so that *not known* is never told as *none*.
    public enum Log: Equatable, Sendable {
        /// This device keeps the log of who wears the sensor it reads: it is all there is, readings or not.
        case own
        /// The source brings none (LibreLinkUp, Dexcom Share, Juggluco): they are only what was logged on this device.
        case here
        /// They come as the readings do (a followed Sukrara, MiniMed): with no reading, none either. `from`: since when, where
        /// nothing from before comes (MiniMed); nil = all of them. `upTo`: until when its answers spoke for them, where the glucose
        /// may be newer (MiniMed); nil = as the readings. `read`: what is stored there was read to its end since this connection
        /// (`FollowerSnapshot.treatmentsRead`); until then the newest may still be on their way, however new the glucose is.
        case arrives(from: TimeInterval? = nil, upTo: TimeInterval? = nil, read: Bool)
        /// Part of the log could not be read.
        case unread
        /// A Nightscout site's: from when to when they were read; nil = not yet.
        case site(ClosedRange<TimeInterval>?)
    }

    public var whose: Whose?
    /// A source answered and its history was read. Until then "nothing was logged" would only mean "not known".
    public var ready: Bool
    /// The card now (`CardData`), with its unit and settings.
    public var card: CardData
    /// Everything stored, oldest first, for the periods.
    public var readings: [Reading]
    public var treatments: [Treatment]
    public var log: Log
    /// When this source took another's place: what was logged before is in that one's log, which nobody reads here. nil = there was
    /// none.
    public var began: TimeInterval?
    /// All that followers who may add logged is here, or there are none of them.
    public var added: Bool
    public var config: GraphConfig
    public var unit: GlucoseUnit
    /// THE night (`NightSettings`), in minutes of the day.
    public var night: (from: Int, to: Int)
    /// A linked pump gives insulin by itself, which isn't in `treatments`.
    public var automaticInsulin: Bool
    /// Why Sukrara shows no value, where it knows better than the card (nobody followed, signed out). Never an address (a
    /// Nightscout site, Juggluco's phone): one that looks like it has one isn't told.
    public var reason: String?
    /// The source says that this device's clock is behind (`SourceClock`), so it drops the new readings: the last one it took
    /// looks newer than it is. The card can't know it: `Freshness` only has the age.
    public var clockBehind: Bool
    /// Some of the stored readings can't be read now, so a period may lack them.
    public var readingsUnread: Bool
    public var zone: TimeZone
    public var words: CardWords

    public init(
        whose: Whose?, ready: Bool = true, card: CardData, readings: [Reading], treatments: [Treatment],
        log: Log, began: TimeInterval? = nil, added: Bool = true, config: GraphConfig, unit: GlucoseUnit,
        night: (from: Int, to: Int),
        automaticInsulin: Bool = false, reason: String? = nil, clockBehind: Bool = false,
        readingsUnread: Bool = false, zone: TimeZone = .current,
        words: CardWords = .current
    ) {
        self.whose = whose
        self.ready = ready
        self.card = card
        self.readings = readings
        self.treatments = treatments
        self.log = log
        self.began = began
        self.added = added
        self.config = config
        self.unit = unit
        self.night = night
        self.automaticInsulin = automaticInsulin
        self.reason = reason
        self.clockBehind = clockBehind
        self.readingsUnread = readingsUnread
        self.zone = zone
        self.words = words
    }
}

/// THE answers to an assistant (contracts/assistants/answers.json, English and Spanish): finished sentences and numbers
/// that are worked out here, by the code that draws them elsewhere (`A11y.value`, `GlucoseReport`), so a model has
/// nothing left to calculate. Every one says whose glucose it is. Never *Take insulin* nor any other thing to do (the
/// card's pill stays out), never a note: that is someone's free text.
public enum AssistantAnswer {
    public static func of(_ question: AssistantQuestion, _ facts: AssistantFacts) -> AssistantReply {
        let a = Answers(f: facts, w: facts.words, own: AssistantWords.of(facts.words))
        return switch question {
        case _ where a.clockIsBehind: a.clock()
        case .now: a.current()
        case _ where !facts.ready: a.notReady()
        case .period(let period): a.period(period)
        case .treatments(let hours, let kind): a.treatments(hours: hours, kind: kind)
        }
    }

    /// Anything like the address of a site, a phone or a mailbox: whoever has a Nightscout site's may read it, so none is told.
    public static func hasAddress(_ s: String) -> Bool { s.contains(/\w\.\p{L}{2,}|\d\.\d+\.\d|\/\/|@|:\d{4}/) }

    /// Whose glucose it is, as a sentence's own beginning: "Ana", "The person you follow"; nil = one's own.
    public static func who(_ whose: AssistantFacts.Whose?, _ words: CardWords) -> String? {
        switch whose {
        case .person(let name), .source(let name): name
        case .unnamed: words.sentence(AssistantWords.of(words).unnamed)
        case nil: nil
        }
    }

    /// A low of the summary lasts at least this and ends with as long back in range (the international consensus of
    /// 2017 and 2019 on CGM metrics).
    static let lowLasts: TimeInterval = 15 * 60

    /// How many lows `readings` between two times have.
    static func lows(_ readings: [GraphReading], from: TimeInterval, to: TimeInterval, below low: Int) -> Int {
        let rs = GlucoseStats.window(readings, from: from, to: to)
        let lasts = GlucoseStats.weights(rs, to: to)
        var count = 0
        var spell: (start: TimeInterval, end: TimeInterval, readings: Int)?
        // 30 s less: three readings of 5 min are 15 min, give or take a sensor's seconds
        func close() { if let s = spell, s.readings > 1, s.end - s.start >= lowLasts - 30 { count += 1 } }
        for (r, last) in zip(rs, lasts) where r.sgv < low {
            if let s = spell, r.t - s.end < lowLasts {
                spell = (s.start, r.t + last, s.readings + 1)
            } else {
                close()
                spell = (r.t, r.t + last, 1)
            }
        }
        close()
        return count
    }

    /// When a period starts and ends at `now` (epoch s). The night is the last one that has begun, or before midnight the
    /// one that has ended: at 23:30 *last night* is yesterday's, at 3:00 it is this one so far.
    static func span(_ period: AssistantQuestion.Period, now: TimeInterval, night: (from: Int, to: Int), zone: TimeZone)
        -> (
            from: TimeInterval, to: TimeInterval
        )
    {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let at = Date(timeIntervalSince1970: now)
        let today = cal.startOfDay(for: at)
        func day(_ n: Int) -> Date { cal.date(byAdding: .day, value: n, to: today) ?? today }
        func time(_ minutes: Int, on day: Date) -> TimeInterval {
            (cal.date(bySettingHour: minutes / 60, minute: minutes % 60, second: 0, of: day) ?? day)
                .timeIntervalSince1970
        }
        switch period {
        case .today: return (today.timeIntervalSince1970, now)
        case .yesterday: return (day(-1).timeIntervalSince1970, today.timeIntervalSince1970)
        case .lastNight:
            let evening = night.from >= night.to
            var back = 0
            while back < 2, time(night.from, on: day(evening ? -1 - back : -back)) >= now { back += 1 }
            let from = time(night.from, on: day(evening ? -1 - back : -back))
            return (from, min(now, time(night.to, on: day(-back))))
        case .days7, .days14, .days30, .days90:
            let to = GlucoseReport.end(now)
            return (to - TimeInterval(period.days ?? 7) * 86400, to)
        }
    }
}

private struct Answers {
    let f: AssistantFacts
    let w: CardWords
    let own: AssistantWords

    private var now: TimeInterval { f.card.now }

    /// The newest reading there is, also one the card is past showing.
    private var newest: TimeInterval? {
        [f.card.latest?.t, f.readings.last?.t.timeIntervalSince1970].compactMap { $0 }.max()
    }

    /// Every answer counts from now. A reading from after now says the same as the source would.
    var clockIsBehind: Bool { f.clockBehind || newest.map { $0 - now > SourceClock.tolerance } ?? false }

    func clock() -> AssistantReply { failed(own.clock) }

    func current() -> AssistantReply {
        var style = CardSurface.menubarTitle.style(
            f.config, sensor: f.card.sensor, pause: f.card.pause, pump: f.card.pump, words: w)
        style.badge = false  // *Take insulin*, *Muted*: what to do and what is quiet aren't asked
        var card = f.card
        if hasValue { card.sensor = nil }  // nor is *Replace sensor*, after a value
        var said = A11y.value(card, unit: f.unit, surface: .menubarTitle, style: style, words: w)
        guard hasValue, let r = f.card.latest
        else {
            if look.state == .ended { said = w.drawn.sensorEnded }  // without *Replace it in …*
            return failed(own.noValue, reason ?? said)
        }
        return AssistantReply("\(title(own.glucose)): \(said). \(own.measured(time(r.t))).")
    }

    private var look: GlucoseLook { GlucoseCard.face(f.card, unit: f.unit, surface: .menubarTitle) }
    private var hasValue: Bool { look.state == .value }
    /// A value, and not an old one: what else came, came till now.
    private var isCurrent: Bool { hasValue && !look.strike }

    func notReady() -> AssistantReply { failed(own.notReady, reason ?? own.askAgain) }

    /// The app's reason goes to the company behind an assistant: with anything like an address in it, it stays here.
    private var reason: String? {
        f.reason.flatMap { AssistantAnswer.hasAddress($0) ? nil : $0 }
    }

    func period(_ period: AssistantQuestion.Period) -> AssistantReply {
        let (from, to) = AssistantAnswer.span(period, now: now, night: f.night, zone: f.zone)
        // only the period's of up to 90 days, and here: the app hands them over on its main thread
        let rs = GlucoseStats.window(
            f.readings.filter { $0.t.timeIntervalSince1970 >= from && $0.t.timeIntervalSince1970 < to + 30 }
                .map(GraphReading.init), from: from, to: to)
        let report = GlucoseReport.of(
            rs, from: from, to: to, days: period.days ?? 1, config: f.config, unit: f.unit, words: w)
        let when = "\(own.periods[period] ?? "") (\(own.fromTo(moment(from), moment(to))))"
        // its last part has no readings because none has come since: *no lows* is of those before
        let silence = !isCurrent && newest.map { $0 < to } ?? false ? "\(silent)." : nil
        // a file with some of them can't be read now: neither *no readings* nor *no lows* is known
        let first = [silence, f.readingsUnread ? own.readingsUnread : nil].compactMap { $0 }
        guard !report.empty else {
            return failed((first + (f.readingsUnread ? [] : [own.noReadings])).joined(separator: " "), when)
        }
        func share(_ kind: GlucoseReport.Row.Kind) -> String { report.rows.first { $0.kind == kind }?.share ?? "" }
        let target = report.rows.first { $0.kind == .target }?.range ?? ""
        let low = rs.min { $0.sgv < $1.sgv }, high = rs.max { $0.sgv < $1.sgv }
        func extreme(_ r: GraphReading?) -> String {
            guard let r else { return "" }
            return own.at(value(r.sgv), to - from > 86_400 ? moment(r.t) : time(r.t))
        }
        var parts = [
            "\(title(own.glucose)), \(when): \(own.average(report.average.value))",
            own.shares("\(target) \(f.unit.symbol)", share(.target), share(.below), share(.above)),
            own.extremes(extreme(low), extreme(high)),
            own.lows(AssistantAnswer.lows(rs, from: from, to: to, below: f.config.bands.sane().low)),
            own.coverage(report.coverage),
        ]
        if report.lowCoverage { parts.append(own.little) }
        return AssistantReply((first + parts.map { "\($0)." }).joined(separator: " "))
    }

    func treatments(hours: Int, kind: Treatment.Kind?) -> AssistantReply {
        let from = Int64(now) - Int64(hours) * 3600
        let given = f.treatments
            // also one from after now (the clock that stamped it is ahead of this one): left out, it would be told as not logged
            .filter { !$0.del && $0.t >= from }
            .filter { kind == nil ? AssistantQuestion.kinds.contains($0.k) : $0.k == kind }
            .sorted { ($0.t, $0.id) > ($1.t, $1.id) }
        let gap = self.gap(from: TimeInterval(from))
        let head = "\(gap.said.map { "\($0) " } ?? "")\(title(own.treatments)), \(own.last(hours))"
        let asOf = gap.asOf.map { ", \(own.asOf(time($0)))" } ?? ""
        let after = f.automaticInsulin && kind != .carbs && kind != .long ? " \(own.automatic)." : ""
        guard !given.isEmpty else {
            guard let known = gap.known else {
                return failed(gap.said ?? "", isOnItsWay ? own.askAgain : own.notKnown, title: own.treatments)
            }
            return AssistantReply("\(head)\(known)\(asOf): \(kind.flatMap { own.none[$0] } ?? own.nothing).\(after)")
        }
        let rows = given.map { A11y.logged($0.k.rawValue, amount: $0.a, at: dayTime($0.t), words: w) }
        let totals = AssistantQuestion.kinds.compactMap { k -> String? in
            let sum = given.filter { $0.k == k }.reduce(0) { $0 + $1.a }
            // tenths, as they are logged: 0.1 + 0.2 is 0.3
            guard sum > 0 else { return nil }
            // its words without the time they begin with
            return String(
                A11y.logged(k.rawValue, amount: (sum * 10).rounded() / 10, at: "", words: w).drop { ", ".contains($0) })
        }
        return AssistantReply(
            "\(head)\(asOf)\(gap.said == nil ? "" : ", \(own.asFar)"), \(own.newestFirst): \(rows.joined(separator: "; ")). \(gap.said == nil ? own.total : own.totalOfThese): \(totals.joined(separator: ", ")).\(after)"
        )
    }

    /// More of the log may come at any moment.
    private var isOnItsWay: Bool {
        switch f.log {
        case .here, .unread: false
        case .arrives(_, _, read: false): true
        case .own, .arrives, .site: !f.added
        }
    }

    /// What isn't known of the treatments since `from`: `said` before anything else in the answer, `known` the part of that
    /// time an empty list speaks of. `known` nil: none of it, so an empty list is no answer. `asOf`: up to when all is known while
    /// nothing is missing for longer than usual: what was given in the last minutes may still be on its way.
    private func gap(from: TimeInterval) -> (said: String?, known: String?, asOf: TimeInterval?) {
        var (start, end) = (max(from, f.began ?? from), now)
        var asOf: TimeInterval?
        var said: [String] = []
        switch f.log {
        case .own: break
        case .unread: return (own.logUnread, nil, nil)
        case .here: return (own.elsewhere, nil, nil)
        case .site(nil): return (own.siteUnread, nil, nil)
        case .arrives(_, _, read: false): if !isCurrent { said.append("\(silent).") }
        case .arrives(let first, let last, read: true):
            start = max(start, first ?? start)
            asOf = min(newest ?? now, last ?? now)
            if !isCurrent {
                end = newest ?? 0
                said.append(noReading)
            } else if let last, isLate(last) {
                end = last
                said.append(own.after(moment(last)))
            }
        case .site(let read?):
            start = max(start, read.lowerBound)
            asOf = read.upperBound
            let readings = isCurrent ? now : newest ?? 0
            end = min(readings, isLate(read.upperBound) ? read.upperBound : now)
            if end < now { said.append(end < readings ? own.siteSince(moment(end)) : noReading) }
        }
        // the one missing may be older than the last reading: then this speaks for no part of the time
        if isOnItsWay { said.append(own.onTheirWay) }
        if start > from { said.append(own.before(moment(start))) }
        if end < now || isOnItsWay { asOf = nil }
        guard !said.isEmpty else { return (nil, "", asOf) }
        let known = [start > from ? own.from(moment(start)) : nil, end < now ? own.upTo(moment(end)) : nil]
            .compactMap { $0 }.joined(separator: " ")
        return (
            said.joined(separator: " "), !isOnItsWay && end > start ? (known.isEmpty ? "" : ", \(known)") : nil, asOf
        )
    }

    /// Treatments are read again with every reading: so as late as one may be.
    private func isLate(_ read: TimeInterval) -> Bool { now - read > f.card.latest?.staleAge ?? Freshness.staleS }

    /// "No reading has come from Anna since Dec 26 12:34, so …".
    private var noReading: String { silent + (newest == nil ? "" : own.soMissing) + "." }

    /// "No reading has come from Anna since Dec 26 12:34".
    private var silent: String {
        let who: String? =
            switch f.whose {
            case .person(let name), .source(let name): line(name).isEmpty ? nil : line(name)
            case .unnamed: own.unnamed
            case nil: nil
            }
        return own.silent(who, newest.map { moment($0) })
    }

    /// An error: what is missing and why, and still whose it is; never a glucose.
    private func failed(_ what: String, _ why: String? = nil, title of: AssistantWords.Title? = nil) -> AssistantReply {
        var text = "\(title(of ?? own.glucose)): \(what)"
        if let why { text += " " + w.sentence(line(why, 200)) + (why.hasSuffix(".") ? "" : ".") }
        return AssistantReply(text, error: true)
    }

    /// "Anna's glucose", "Glucose from Dexcom Share", "Glucose". A name is someone else's text: one short line of it.
    private func title(_ what: AssistantWords.Title) -> String {
        switch f.whose {
        case .person(let name) where !line(name).isEmpty: return what.of(line(name))
        case .source(let name) where !line(name).isEmpty: return what.from(line(name))
        case .unnamed: return what.unnamed
        default: return what.plain
        }
    }

    /// The first line of someone else's text, without what isn't seen, and short.
    private func line(_ s: String, _ longest: Int = 40) -> String {
        let first = s.split(whereSeparator: \.isNewline).first ?? ""
        let seen = first.unicodeScalars.filter { !CharacterSet.controlCharacters.contains($0) }
        return String(String(String.UnicodeScalarView(seen)).prefix(longest)).trimmingCharacters(in: .whitespaces)
    }

    private func value(_ sgv: Int) -> String {
        switch sgv {
        case ..<GlucoseRange.floor: w.below(f.unit.format(GlucoseRange.floor, locale: w.locale))
        case GlucoseRange.hi...: w.above(f.unit.format(GlucoseRange.ceiling, locale: w.locale))
        default: f.unit.format(sgv, locale: w.locale)
        }
    }

    private func date(_ t: TimeInterval) -> Date { Date(timeIntervalSince1970: t) }

    private func time(_ t: TimeInterval) -> String {
        Clock.time(date(t), locale: w.locale, zone: f.zone)
    }

    /// "25 Dec 22:00".
    private func moment(_ t: TimeInterval) -> String {
        let day = DateFormatter()
        day.locale = w.locale
        day.timeZone = f.zone
        day.setLocalizedDateFormatFromTemplate("dMMM")
        return "\(day.string(from: date(t))) \(time(t))"
    }

    /// "today 14:02", "yesterday 21:00", "24 Dec 9:10".
    private func dayTime(_ t: Int64) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = f.zone
        let at = date(TimeInterval(t))
        let days = cal.dateComponents([.day], from: cal.startOfDay(for: at), to: cal.startOfDay(for: date(now))).day
        return switch days {
        case 0: "\(w.drawn.today.lowercased()) \(time(TimeInterval(t)))"
        case 1: "\(w.drawn.yesterday.lowercased()) \(time(TimeInterval(t)))"
        default: moment(TimeInterval(t))
        }
    }
}

/// The answers' own words, English and Spanish; the glucose and the treatments are said with the card's (`CardWords`).
/// The errors are contracts/assistants/actions.json's.
struct AssistantWords: Sendable {
    struct Title: Sendable {
        let plain, unnamed: String
        let of, from: @Sendable (String) -> String
    }
    let glucose, treatments: Title
    /// Another person whose name isn't said, inside a sentence.
    let unnamed: String
    let noValue, noReadings, notReady, askAgain, clock: String
    /// Whole sentences of what isn't known of the treatments. The list after one is `asFar`; with nothing in it, it speaks only
    /// of the time that is known (`from`, `upTo`).
    let silent: @Sendable (_ who: String?, _ moment: String?) -> String
    let soMissing: String
    let siteSince, before, after, from, upTo: @Sendable (_ moment: String) -> String
    let asOf: @Sendable (_ time: String) -> String
    let elsewhere, siteUnread, onTheirWay, logUnread, readingsUnread, notKnown, asFar: String
    let measured: @Sendable (_ time: String) -> String
    let periods: [AssistantQuestion.Period: String]
    let fromTo: @Sendable (_ from: String, _ to: String) -> String
    let average: @Sendable (_ value: String) -> String
    let shares: @Sendable (_ range: String, _ inRange: String, _ below: String, _ above: String) -> String
    let at: @Sendable (_ value: String, _ time: String) -> String
    let extremes: @Sendable (_ low: String, _ high: String) -> String
    let lows: @Sendable (Int) -> String
    let coverage: @Sendable (_ share: String) -> String
    let little: String
    let last: @Sendable (_ hours: Int) -> String
    let newestFirst, nothing, total, totalOfThese, automatic: String
    let none: [Treatment.Kind: String]

    static func of(_ w: CardWords) -> AssistantWords { w.language == "es" ? es : en }

    static let en = AssistantWords(
        glucose: Title(
            plain: "Glucose", unnamed: "Glucose of the person you follow", of: { "\($0)'s glucose" },
            from: { "Glucose from \($0)" }),
        treatments: Title(
            plain: "Treatments logged", unnamed: "Logged treatments of the person you follow",
            of: { "\($0)'s logged treatments" }, from: { "Treatments logged (glucose from \($0))" }),
        unnamed: "the person you follow",
        noValue: "Sukrara has no current glucose value.", noReadings: "There are no readings in that period.",
        notReady: "Sukrara has read nothing yet.", askAgain: "Ask again in a moment",
        clock:
            "This device's clock is behind, so no time or age would be right. Set its date and time to automatic.",
        silent: { who, moment in
            let from = who.map { " from \($0)" } ?? ""
            return moment.map { "No reading has come\(from) since \($0)" } ?? "There is no reading\(from)"
        },
        soMissing: ", so what was logged since then may be missing",
        siteSince: { "Nightscout's treatments were last read on \($0), so what was logged since then may be missing." },
        before: { "What was logged before \($0) may be missing." },
        after: { "What was logged since \($0) may be missing." }, from: { "from \($0)" }, upTo: { "up to \($0)" },
        asOf: { "as of \($0)" },
        elsewhere: "What is logged in other apps or on other devices doesn't come here.",
        siteUnread: "Nightscout's treatments haven't been read yet.",
        onTheirWay: "What was logged may not all have arrived yet, so the newest may be missing.",
        logUnread: "Sukrara can't read all that was logged now, so some may be missing.",
        readingsUnread: "Sukrara can't read all the stored readings now, so lows may be missing.",
        notKnown: "Sukrara can't know what was logged.",
        asFar: "as far as Sukrara knows",
        measured: { "Measured at \($0)" },
        periods: [
            .lastNight: "last night", .today: "today", .yesterday: "yesterday", .days7: "last 7 days",
            .days14: "last 14 days", .days30: "last 30 days", .days90: "last 90 days",
        ],
        fromTo: { "\($0) to \($1)" }, average: { "average \($0)" },
        shares: { "In range (\($0)) \($1)% of the time, below \($2)%, above \($3)%" }, at: { "\($0) at \($1)" },
        extremes: { "Lowest \($0), highest \($1)" },
        lows: {
            $0 == 0
                ? "No lows of 15 min or longer in these readings"
                : "\($0) \($0 == 1 ? "low" : "lows") of 15 min or longer"
        },
        coverage: { "\($0)% of the period has readings" },
        little: "That is too little to judge the whole period by",
        last: { $0 == 1 ? "last hour" : "last \($0) hours" }, newestFirst: "newest first",
        nothing: "none, or they weren't logged", total: "In total", totalOfThese: "In total of these",
        automatic: "What the pump gives by itself, or hasn't confirmed, isn't in this list",
        none: [
            .rapid: "no rapid insulin, or it wasn't logged", .long: "no long-acting insulin, or it wasn't logged",
            .carbs: "no carbs, or they weren't logged",
        ])

    static let es = AssistantWords(
        glucose: Title(
            plain: "Glucosa", unnamed: "Glucosa de la persona a la que sigues", of: { "Glucosa de \($0)" },
            from: { "Glucosa de \($0)" }),
        treatments: Title(
            plain: "Tratamientos registrados", unnamed: "Tratamientos registrados de la persona a la que sigues",
            of: { "Tratamientos registrados de \($0)" }, from: { "Tratamientos registrados (glucosa de \($0))" }),
        unnamed: "la persona a la que sigues",
        noValue: "Sukrara no tiene un valor de glucosa actual.", noReadings: "No hay lecturas en ese periodo.",
        notReady: "Sukrara aún no ha leído nada.", askAgain: "Pregunta otra vez en un momento",
        clock:
            "El reloj de este dispositivo va atrasado, así que ninguna hora ni antigüedad sería correcta. Pon su fecha y hora en automático.",
        silent: { who, moment in
            let from = who.map { " de \($0)" } ?? ""
            return moment.map { "No ha llegado ninguna lectura\(from) desde el \($0)" }
                ?? "No hay ninguna lectura\(from)"
        },
        soMissing: ", así que puede faltar lo registrado desde entonces",
        siteSince: {
            "Los tratamientos de Nightscout se leyeron por última vez el \($0), así que puede faltar lo registrado desde entonces."
        },
        before: { "Puede faltar lo registrado antes del \($0)." },
        after: { "Puede faltar lo registrado desde el \($0)." }, from: { "desde el \($0)" },
        upTo: { "hasta el \($0)" }, asOf: { "hasta las \($0)" },
        elsewhere: "Lo que se registra en otras apps o en otros dispositivos no llega aquí.",
        siteUnread: "Los tratamientos de Nightscout aún no se han leído.",
        onTheirWay: "Puede que aún no haya llegado todo lo registrado, así que puede faltar lo más reciente.",
        logUnread: "Sukrara no puede leer ahora todo lo registrado, así que puede faltar algo.",
        readingsUnread: "Sukrara no puede leer ahora todas las lecturas guardadas, así que pueden faltar bajas.",
        notKnown: "Sukrara no puede saber qué se registró.", asFar: "que Sukrara sepa",
        measured: { "Medida a las \($0)" },
        periods: [
            .lastNight: "anoche", .today: "hoy", .yesterday: "ayer", .days7: "últimos 7 días",
            .days14: "últimos 14 días", .days30: "últimos 30 días", .days90: "últimos 90 días",
        ],
        fromTo: { "del \($0) al \($1)" }, average: { "media \($0)" },
        shares: { "En rango (\($0)) el \($1)% del tiempo, por debajo el \($2)%, por encima el \($3)%" },
        at: { "\($0) (\($1))" }, extremes: { "Mínima \($0), máxima \($1)" },
        lows: {
            $0 == 0
                ? "Ninguna baja de 15 min o más en estas lecturas"
                : "\($0) \($0 == 1 ? "baja" : "bajas") de 15 min o más"
        },
        coverage: { "El \($0)% del periodo tiene lecturas" },
        little: "Es muy poco para juzgar todo el periodo",
        last: { $0 == 1 ? "última hora" : "últimas \($0) horas" }, newestFirst: "primero el más reciente",
        nothing: "ninguno, o no se registraron", total: "En total", totalOfThese: "En total de estos",
        automatic: "Lo que la bomba pone por sí sola, o no ha confirmado, no está en esta lista",
        none: [
            .rapid: "nada de insulina rápida, o no se registró", .long: "nada de insulina lenta, o no se registró",
            .carbs: "nada de hidratos, o no se registraron",
        ])
}
