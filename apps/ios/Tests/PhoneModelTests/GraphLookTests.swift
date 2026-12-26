// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph
import Testing

@testable import PhoneModel

/// Home's graph under a finger: which reading it is on, how far one can go, what now means.
struct GraphLookTests {
    static let now: TimeInterval = 1_790_000_000
    static let day: TimeInterval = 86_400

    /// A reading a minute from `days` ago until now, its value telling its minute.
    static func readings(days: Double, until end: TimeInterval = now) -> [GraphReading] {
        let count = Int(days * 1440)
        return (0...count).map {
            GraphReading(t: end - Double(count - $0) * 60, v: Double(80 + $0 % 100), rate: 0, band: 0)
        }
    }

    /// Twelve hours on a plot 360 pt wide: 2 min a point.
    static func reach(_ look: GraphLook, now: TimeInterval = now) -> GraphReach {
        GraphReach(first: look.first(now: now), now: now, usual: 12 * 3600, left: 20, width: 360)
    }

    static func look(days: Double = 31, stored: [GraphReading] = [], asked: Asked = Asked()) async -> GraphLook {
        let look = GraphLook(
            clock: { now },
            stored: { _, from, to in
                asked.spans.append((from.timeIntervalSince1970, to.timeIntervalSince1970))
                return stored.filter { $0.t >= from.timeIntervalSince1970 && $0.t < to.timeIntervalSince1970 }
            },
            oldest: { _ in stored.first.map { Date(timeIntervalSince1970: $0.t) } })
        look.isCalm = true
        look.take(readings(days: days), of: "me")
        await settle()
        return look
    }

    final class Asked { var spans: [(from: TimeInterval, to: TimeInterval)] = [] }

    static func settle() async { for _ in 0..<50 { await Task.yield() } }

    // MARK: what is under the finger

    @Test func theFingerReadsTheReadingUnderIt() async throws {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.hold(at: 380, [], GraphConfig(), reach)
        #expect(look.moment?.t == Self.now)
        // the middle of the plot is six hours ago
        look.hold(at: 200, [], GraphConfig(), reach)
        #expect(look.moment?.t == Self.now - 6 * 3600)
        #expect(look.moment?.reading?.v == look.held.last { $0.t == Self.now - 6 * 3600 }?.v)
        // past the plot's sides it stays at their readings
        look.hold(at: 0, [], GraphConfig(), reach)
        #expect(look.moment?.t == Self.now - 12 * 3600)
        look.hold(at: 500, [], GraphConfig(), reach)
        #expect(look.moment?.t == Self.now)
        look.letGo()
        #expect(look.moment == nil && !look.isAway)
    }

    @Test func aFingerOnYesterdayReadsYesterday() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - Self.day)), reach)
        look.hold(at: 380, [], GraphConfig(), reach)
        #expect(look.moment?.t == Self.now - Self.day)
        #expect(look.isAway)
    }

    @Test func aTapLeavesTheMomentToBeReadAndTheSameTapTakesItAway() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.tapped(at: 200, [], reach)
        #expect(look.moment?.t == Self.now - 6 * 3600)
        #expect(look.isAway)  // *Now* leads out of it
        look.tapped(at: 100, [], reach)
        #expect(look.moment?.t == Self.now - 6 * 3600 - 200 * 60)
        look.tapped(at: 104, [], reach)
        #expect(look.moment == nil && !look.isAway)
    }

    /// A source corrects a reading, or fills a gap: what was left there to be read says it too, and stays where it is.
    @Test func aMomentLeftThereSaysWhatWasCorrected() async {
        let look = await Self.look(days: 1)
        var all = look.held
        let reach = Self.reach(look)
        look.tapped(at: 200, [], reach)
        let t = Self.now - 6 * 3600
        #expect(look.moment?.reading?.t == t)
        all[all.firstIndex { $0.t == t }!].v = 52
        look.take(all, of: "me")
        #expect(look.moment?.t == t && look.moment?.reading?.v == 52 && look.told == look.moment)
        // the next minutes change nothing about it, nor does the finger that rests there
        let before = look.moment
        look.take(all + [GraphReading(t: Self.now + 60, v: 99, rate: 0, band: 0)], of: "me")
        #expect(look.moment == before)

        let filled = all
        look.take(filled.filter { abs($0.t - t) > 1800 }, of: "me")
        #expect(look.moment?.t == t && look.moment?.reading == nil)
        look.take(filled, of: "me")
        #expect(look.moment == before)
    }

    /// What is changed or deleted in the log under the card is so on the moment that says it.
    @Test func aMomentLeftThereSaysWhatTheLogSays() async throws {
        let model = DebugScene.ordinary.model()
        for _ in 0..<200 where model.treatments.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        let look = model.graph
        look.isCalm = true
        let entry = try #require(model.treatments.first { $0.k == .rapid || $0.k == .carbs })
        let now = Date.now
        let reach = Self.reach(look, now: now.timeIntervalSince1970)
        let marks = model.card(at: now).marks
        let x = 380 - CGFloat((reach.now - TimeInterval(entry.t)) / 120)
        look.tapped(at: x, marks, reach)
        #expect(look.moment?.entries.contains { $0.id == entry.id && $0.a == entry.a } == true)
        var other = entry
        other.a = entry.a + 3
        #expect(await model.edit(entry, to: other) == nil)
        #expect(look.moment?.entries.first { $0.id == entry.id }?.a == other.a)
        #expect(await model.delete(try #require(model.treatments.first { $0.id == entry.id })) == nil)
        #expect(look.moment != nil && look.moment?.entries.contains { $0.id == entry.id } == false)
    }

    @Test func aSwipeTakesAwayWhatWasLeftToRead() async {
        let look = await Self.look()
        look.tapped(at: 200, [], Self.reach(look))
        look.beganToMove()
        #expect(look.moment == nil)
    }

    /// One notch every six points: at two minutes a point the finger passes a reading every half point.
    @Test func aNotchIsFeltEverySixPointsAndAtWhatMatters() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        let steady = (0...720).map {
            GraphReading(t: Self.now - Double(720 - $0) * 60, v: $0 < 300 ? 100 : 200, rate: 0)
        }
        look.take(steady, of: "me")
        look.hold(at: 370, [], GraphConfig(), reach)
        let begun = look.felt.count
        look.hold(at: 367, [], GraphConfig(), reach)
        #expect(look.felt.count == begun)
        look.hold(at: 364, [], GraphConfig(), reach)
        #expect(look.felt.count == begun + 1 && look.felt.kind == .notch(.reading))
        // the limit lies at minute 300, 170 pt from the left
        look.hold(at: 172, [], GraphConfig(), reach)
        look.hold(at: 169, [], GraphConfig(), reach)
        #expect(look.felt.kind == .notch(.edge))
        let carbs = GraphMark(t: Self.now - 11 * 3600, k: "carbs", a: 40)
        look.hold(at: 52, [carbs], GraphConfig(), reach)
        look.hold(at: 49, [carbs], GraphConfig(), reach)
        #expect(look.felt.kind == .notch(.treatment))
    }

    // MARK: how far one can go

    @Test func theScrollViewAndTheChartAgree() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        #expect(abs(reach.length(12 * 3600) - 61 * 360) < 0.001)  // 31 days less the half day shown, in half days
        for ago in [0, 0.3, 1, 12.25, 30.5] {
            let end = Self.now - ago * Self.day
            let offset = reach.offset(ChartScroll(end: end))
            #expect(abs(reach.window(at: offset, 12 * 3600).end - end) < 0.001)
        }
    }

    @Test func pastItsEndsTheChartOnlyGivesWay() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.length(12 * 3600) + 36, reach)
        #expect(!look.scroll.away)
        #expect(abs(look.beyond - 4320) < 0.001)
        look.scrolled(to: -36, reach)
        #expect(abs((look.scroll.end ?? 0) - (reach.first + 12 * 3600)) < 0.001)
        #expect(abs(look.beyond + 4320) < 0.001)
        look.scrolled(to: 0, reach)
        #expect(look.beyond == 0)
    }

    @Test func aPinchKeepsTheTimeUnderTheFingers() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 5 * Self.day)), reach)
        let under = reach.time(at: 140, look.scroll)
        look.pinched(2, from: 140, to: 140, reach)
        #expect(look.scroll.span == 21_600)
        #expect(abs(reach.time(at: 140, look.scroll) - under) < 0.01)
        look.pinched(1, from: 140, to: 240, reach)
        #expect(abs(reach.time(at: 240, look.scroll) - under) < 0.01)
        look.pinched(1000, from: 140, to: 140, reach)
        #expect(look.scroll.span == ChartView.minSpan)
        look.pinched(0.00001, from: 140, to: 140, reach)
        #expect(abs((look.scroll.span ?? 0) - 31 * Self.day) < 1)
    }

    @Test func twoTapsLookCloserAndTwoMoreLeadBack() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.tappedTwice(at: 200, reach)
        #expect(look.scroll.span == 10_800)
        #expect(look.isAway)
        look.tappedTwice(at: 200, reach)
        #expect(look.scroll.span == nil)
    }

    // MARK: what is read from the store, and when

    @Test func farDaysAreReadOnlyOnceSomebodyLooksThere() async {
        let all = Self.readings(days: 90)
        let asked = Asked()
        let look = await Self.look(stored: all, asked: asked)
        var reach = Self.reach(look)
        #expect(asked.spans.isEmpty)
        #expect(abs(reach.first - (Self.now - 90 * Self.day)) < 1)  // the store said so
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 10 * Self.day)), reach)
        await Self.settle()
        #expect(asked.spans.isEmpty)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 30 * Self.day)), reach)
        await Self.settle()
        #expect(asked.spans.count == 1)
        #expect(look.older.first?.t == Self.now - 38 * Self.day)
        // whole and in order, without the same reading twice
        #expect(look.older.last.map { $0.t + 60 } == look.held.first?.t)
        look.scrolled(to: 0, reach)
        await Self.settle()
        reach = Self.reach(look)
        #expect(look.older.count + look.held.count == all.count)
        look.hold(at: 20, [], GraphConfig(), reach)
        #expect(look.moment?.reading?.t == all.first?.t)
    }

    /// The hub lets go of its oldest minute each minute: a hole would open between the two parts.
    @Test func noMinuteIsLostWhereTheTwoPartsMeet() async {
        let all = Self.readings(days: 60)
        let look = await Self.look(stored: all)
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 31 * Self.day)), reach)
        await Self.settle()
        let next = Self.readings(days: 31, until: Self.now + 300)
        look.take(next, of: "me")
        let times = (look.older + look.held).map(\.t)
        #expect(zip(times, times.dropFirst()).allSatisfy { $1 - $0 == 60 })
    }

    @Test func nothingOfAnotherPersonStays() async {
        let look = await Self.look(stored: Self.readings(days: 60))
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 31 * Self.day)), reach)
        await Self.settle()
        #expect(!look.older.isEmpty)
        look.take([GraphReading(t: Self.now, v: 100)], of: "somebody else")
        #expect(look.older.isEmpty && look.held.count == 1)
        #expect(!look.isAway && look.moment == nil)
    }

    @Test func anAnswerThatComesAfterAnotherPersonIsNotTheirs() async {
        var waiting: CheckedContinuation<Void, Never>?
        let theirs = Self.readings(days: 60)
        let look = GraphLook(
            clock: { Self.now },
            stored: { _, _, _ in
                await withCheckedContinuation { waiting = $0 }
                return theirs
            },
            oldest: { $0 == "me" ? Date(timeIntervalSince1970: theirs[0].t) : nil })
        look.take(Self.readings(days: 31), of: "me")
        await Self.settle()
        let reach = Self.reach(look)
        look.scrolled(to: 0, reach)
        await Self.settle()
        look.take(Self.readings(days: 1), of: "somebody else")
        waiting?.resume()
        await Self.settle()
        #expect(look.older.isEmpty)
        #expect(look.first(now: Self.now) == Self.now - Self.day)
    }

    /// Another way of calculating the trend: no arrow worked out the old way stays, near or far.
    @Test func anotherTrendReadsTheOlderDaysAgain() async {
        let asked = Asked()
        let look = await Self.look(stored: Self.readings(days: 60), asked: asked)
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 31 * Self.day)), reach)
        await Self.settle()
        let before = asked.spans.count
        #expect(!look.older.isEmpty && before > 0)
        look.trendChanged()
        #expect(look.older.isEmpty && !look.isAway)
        #expect(look.first(now: Self.now) == Self.now - 60 * Self.day)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - 31 * Self.day)), reach)
        await Self.settle()
        #expect(!look.older.isEmpty && asked.spans.count > before)
    }

    /// Days a source brings afterwards count in the averages at once, though the newest reading is the same.
    @Test func whatIsBroughtLaterCountsAtOnce() async throws {
        let all = Self.readings(days: 1)
        let look = GraphLook(clock: { Self.now }, stored: { _, _, _ in [] }, oldest: { _ in nil })
        let config = GraphConfig()
        func slots(_ readings: [GraphReading]) -> SlotNumbers? {
            look.take(readings, of: "me")
            let data = CardData(readings: readings, now: Self.now)
            return look.card(data, from: Self.now - 3600, to: Self.now, config: config).slots
        }
        let few = try #require(slots(Array(all.suffix(60))))
        let many = try #require(slots(all))
        #expect(few.need(86_400) != nil && many.need(86_400) == nil)
    }

    // MARK: what now means

    @Test func theWindowStaysOnItsHoursWhileNewReadingsCome() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - Self.day)), reach)
        let end = look.scroll.end
        look.take(Self.readings(days: 31, until: Self.now + 600), of: "me")
        #expect(look.scroll.end == end)
        // the scroll view is put where that window is now
        let later = Self.reach(look, now: Self.now + 600)
        #expect(abs(later.window(at: later.offset(look.scroll), 12 * 3600).end - Self.now + Self.day) < 0.001)
    }

    @Test func atNowItGoesOnWithNow() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.length(12 * 3600) - 0.3, reach)
        #expect(look.scroll.end == nil && !look.isAway)
        look.scrolled(to: reach.length(12 * 3600) - 40, reach)
        #expect(look.isAway)
        look.back(reach)
        #expect(!look.isAway && look.scroll == ChartScroll())
    }

    @Test func leftForAMinuteItOpensAtNow() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        let left = Date(timeIntervalSince1970: Self.now)
        look.scrolled(to: 0, reach)
        look.left(at: left)
        look.cameBack(at: left.addingTimeInterval(30))
        #expect(look.isAway)
        look.left(at: left)
        look.cameBack(at: left.addingTimeInterval(61))
        #expect(!look.isAway)
    }

    @Test func whatIsLoggedIsSeenWhicheverDayWasLookedAt() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: reach.offset(ChartScroll(end: Self.now - Self.day)), reach)
        look.show(Self.now - Self.day - 3600, reach)  // its mark is there already
        #expect(look.scroll.end == Self.now - Self.day)
        look.show(Self.now - 3 * Self.day, reach)
        #expect(look.scroll.end == Self.now - 3 * Self.day + 6 * 3600)
        look.show(Self.now, reach)
        #expect(!look.isAway)
    }

    /// Carbs in one tap, then something else, then yesterday: when the *Undo* of the second goes, the carbs are the last thing
    /// logged again, and no news.
    @Test func anUndoThatLeavesDoesNotMoveTheGraph() async throws {
        let model = DebugScene.ordinary.model()
        let look = model.graph
        look.isCalm = true
        for _ in 0..<200 where look.held.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        let reach = Self.reach(look, now: Date.now.timeIntervalSince1970)
        // as home does whenever it changes
        func follow() { if let new = model.logged { look.show(new.t, loggedAt: new.at, reach) } }
        #expect(await model.logCarbs(15) == nil)
        follow()
        #expect(await model.add([(.rapid, 2, "")], at: Int64(reach.now)) == nil)
        follow()
        let end = reach.now - Self.day
        look.scrolled(to: reach.offset(ChartScroll(end: end)), reach)
        model.fade(try #require(model.change))
        #expect(model.logged?.at == model.oneTap?.at)
        follow()
        #expect(abs((look.scroll.end ?? 0) - end) < 1)
        // something new is followed
        #expect(await model.add([(.carbs, 5, "")], at: Int64(reach.now)) == nil)
        follow()
        #expect(!look.isAway)
    }

    /// Three o'clock last Tuesday, in two taps: the day chosen is shown whole, and today is what it opens with.
    @Test func aDayChosenInTheCalendarIsSeenWhole() async throws {
        let look = await Self.look()
        let reach = Self.reach(look)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try #require(TimeZone(identifier: "Europe/Madrid"))
        let day = try #require(calendar.date(byAdding: .day, value: -4, to: Date(timeIntervalSince1970: Self.now)))
        let whole = try #require(calendar.dateInterval(of: .day, for: day))
        look.show(day: day, reach, calendar: calendar)
        #expect(look.scroll.end == whole.end.timeIntervalSince1970 && look.scroll.span == Self.day)
        #expect(calendar.isDate(look.day(reach), inSameDayAs: day))  // the calendar opens on it again
        // the first day is there only in part: it isn't left of where the readings begin
        look.show(day: Date(timeIntervalSince1970: reach.first), reach, calendar: calendar)
        #expect(look.scroll.end == max(reach.first + Self.day, look.scroll.end ?? 0))
        #expect(reach.offset(look.scroll) >= 0)
        look.show(day: Date(timeIntervalSince1970: Self.now), reach, calendar: calendar)
        #expect(!look.isAway)
    }

    /// The day the clocks change has 23 or 25 hours.
    @Test func aDayOfAnotherLengthIsWholeToo() async throws {
        let look = await Self.look(days: 60)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try #require(TimeZone(identifier: "Europe/Madrid"))
        // Self.now is in September 2026: the clocks went back on 25 October
        let now = Self.now + 40 * Self.day
        look.take(Self.readings(days: 60, until: now), of: "me")
        let back = try #require(calendar.date(from: DateComponents(year: 2026, month: 10, day: 25, hour: 12)))
        look.show(day: back, Self.reach(look, now: now), calendar: calendar)
        #expect(look.scroll.span == TimeInterval(25 * 3600))
    }

    /// After hours without a reading the chart is there and empty: one tap leads to what was before.
    @Test func anEmptyChartLeadsToTheReadingsBefore() async {
        let look = await Self.look()
        #expect(look.earlier(Self.reach(look)) == nil)
        look.take(Self.readings(days: 20, until: Self.now - 11 * 3600), of: "me")
        #expect(look.earlier(Self.reach(look)) == nil)
        let last = Self.now - 40 * 3600
        look.take(Self.readings(days: 20, until: last), of: "me")
        let reach = Self.reach(look)
        #expect(look.earlier(reach) == last)
        look.show(last, reach)
        #expect(look.scroll.end == last + 6 * 3600)
        #expect(look.earlier(reach) == nil)
        look.back(reach)
        #expect(look.earlier(reach) == last)
    }

    /// Yesterday's line under an alert of now would be read as now's.
    @Test func anAlertBringsNowBack() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: 0, reach)
        look.alertRings(reach)
        #expect(!look.isAway)
        look.tapped(at: 200, [], reach)
        look.alertRings(reach)
        #expect(look.moment == nil)
    }

    /// A chart that moves keeps VoiceOver's words until it stands still.
    @Test func whatIsSaidWaitsForTheChartToRest() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: 100, reach)
        #expect(look.rested == ChartScroll())
        look.cameToRest()
        #expect(look.rested == look.scroll)
        look.back(reach)
        #expect(look.rested == ChartScroll())
        look.hold(at: 200, [], GraphConfig(), reach)
        #expect(look.moment != nil && look.told == nil)
        look.letGo()
        look.tapped(at: 200, [], reach)
        #expect(look.told == look.moment && look.told != nil)
        look.tapped(at: 200, [], reach)
        #expect(look.told == nil)
    }

    /// Reduce Motion: a frame has the renderer's own range and bottom, and only what comes or goes asks for another.
    @Test func calmNothingEases() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.scrolled(to: 100, reach)
        look.aim(y: 40...300, inset: 40)
        look.aim(y: 54...250, inset: 52)
        let view = look.view(usual: reach.usual, now: reach.now, textScale: 1, at: Self.now)
        #expect(view.y == nil && view.plotInset == nil && view.now == 1 && view.looksBack && !look.isGliding)
    }

    @Test func withMotionTheRangeGlides() async {
        let look = GraphLook(clock: { Self.now }, stored: { _, _, _ in [] }, oldest: { _ in nil })
        look.take(Self.readings(days: 31), of: "me")
        let reach = Self.reach(look)
        look.aim(y: 40...300, inset: 40)
        look.scrolled(to: 100, reach)
        look.aim(y: 54...250, inset: 52)
        func y(_ after: TimeInterval) -> ClosedRange<Double>? {
            look.view(usual: reach.usual, now: reach.now, textScale: 1, at: Self.now + after).y
        }
        #expect(look.isGliding)
        #expect(y(0) == 40...300 && y(1) == 54...250)
        #expect(y(0.1).map { $0.lowerBound > 40 && $0.lowerBound < 54 } == true)
    }

    // MARK: without seeing

    @Test func stepsGoThroughTheReadingsAndTakeTheWindowAlong() async {
        let look = await Self.look()
        let reach = Self.reach(look)
        look.step(later: false, [], reach)
        #expect(look.moment?.t == Self.now)
        look.step(later: false, [], reach)
        #expect(look.moment?.t == Self.now - 15 * 60)
        for _ in 0..<60 { look.step(later: false, [], reach) }
        let t = Self.now - 61 * 15 * 60
        #expect(look.moment?.t == t)
        #expect(look.scroll.end.map { $0 - 12 * 3600 <= t && t <= $0 } == true)
        for _ in 0..<70 { look.step(later: true, [], reach) }
        #expect(look.moment?.t == Self.now)
    }

    /// A source that is late: the first step says its newest reading, not that there is none now.
    @Test(arguments: [6.0, 10, 14, 40]) func theFirstStepSaysTheNewestReading(minutesOld: Double) async {
        let look = await Self.look(days: 0)
        look.take(Self.readings(days: 1, until: Self.now - minutesOld * 60), of: "me")
        let reach = Self.reach(look)
        look.step(later: false, [], reach)
        #expect(look.moment?.reading == look.held.last)
        look.step(later: false, [], reach)
        #expect((look.moment?.t ?? .infinity) < look.held.last!.t)
        // hours without one: the window is empty, and that is said
        look.letGo()
        look.take(Self.readings(days: 1, until: Self.now - 13 * 3600), of: "me")
        look.step(later: false, [], reach)
        #expect(look.moment != nil && look.moment?.reading == nil)
    }

    @Test func aStepGoesOverAGap() async {
        let look = await Self.look(days: 0.01)
        let old = Self.readings(days: 1, until: Self.now - 5 * 3600)
        look.take(old + look.held, of: "me")
        let reach = Self.reach(look)
        for _ in 0..<2 { look.step(later: false, [], reach) }
        #expect(look.moment?.t == Self.now - 5 * 3600)
        look.step(later: true, [], reach)
        #expect(look.moment?.reading != nil && look.moment?.t ?? 0 > Self.now - 1800)
    }
}
