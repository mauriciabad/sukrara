// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// What a person looks after on their pump: the infusion set they wear and its reminders, a new reservoir, the pump's clock,
/// and what the alert rules must know of the pump. It reads no pump: the hub tells it (`look`), and it tells the hub what
/// changed. The rules are the Mac's and Android's.
@Observable
final class PumpCare {
    /// What the hub knows, whole.
    struct Now: Equatable {
        /// Whose glucose is open; nil = nobody's.
        var history: String?
        /// Another person's glucose: their pump is on their phone, and so are its set's reminders.
        var isTheirs = false
        /// From another Sukrara, also one's own on another phone: that one reminds.
        var isLinked = false
        var glucose: SourceKind?
        var pump = PumpState.none
        /// Every set change of the log.
        var changes: [Treatment] = []
        var night = Night(from: NightSettings().from, to: NightSettings().to)
        /// The pump this person uses, as far as somebody said (the pumps' package fills it).
        var use = PumpUse()
    }

    /// Which pump somebody chose, whether they use one, and its clock: what `PumpState` can't say.
    struct PumpUse: Equatable {
        /// A pump is in use or shows, whether Sukrara reads it or not; nil = nobody said.
        var isUsed: Bool?
        var system: PumpSystem?
        var clock: PumpClock?
    }

    private(set) var kept = KeptPumpCare()
    private(set) var now = Now()
    private(set) var memory = PumpCareMemory()

    /// Outside of a build with Android's Kotlin nothing can remind: the rows say so.
    @ObservationIgnored let rules: (any PumpCareRules)?
    var canRemind: Bool { rules != nil }

    @ObservationIgnored private let clock: any TimeSource
    @ObservationIgnored private let zone: () -> TimeZone
    @ObservationIgnored private let keptFile: JSONFileStore<KeptPumpCare>
    @ObservationIgnored private let memoryFile: JSONFileStore<PumpCareMemory>
    /// Stores entries of the log.
    @ObservationIgnored var log: ([Treatment]) async -> Answer = { _ in .failure(.notStored) }
    /// Something was set here: the card, the rules and what is told outside go by it.
    @ObservationIgnored var changed: () -> Void = {}
    @ObservationIgnored private var saving: Task<Void, Never>?
    @ObservationIgnored private var hasHeardPump = false
    /// Somebody said in this run whether a pump is used, or that nobody ever did. Before it no set is gone: its reminders stay.
    @ObservationIgnored private var hasHeardUse = false
    /// What was kept is read: before that nobody can say what to tell, nor what was closed.
    private var isLoaded = false

    init(
        kept: JSONFileStore<KeptPumpCare>, memory: JSONFileStore<PumpCareMemory>,
        rules: (any PumpCareRules)?,
        clock: any TimeSource, zone: @escaping () -> TimeZone
    ) {
        (keptFile, memoryFile, self.rules, self.clock, self.zone) = (kept, memory, rules, clock, zone)
    }

    /// What was set and remembered, before the hub's first look.
    func load() async {
        kept = (await keptFile.load() ?? KeptPumpCare()).checked
        memory = await memoryFile.load() ?? PumpCareMemory()
        isLoaded = true
    }

    /// What its files had, once they can be read after all.
    func lookAgain() async {
        let (was, had) = (await keptFile.back(), await memoryFile.back())
        guard isLoaded, was != nil || had != nil else { return }
        if let was { kept = .joined(was, kept) }
        if let had { memory = .joined(had, memory) }
        if was != nil { await keptFile.taken() }
        if had != nil { await memoryFile.taken() }
        changed()
    }

    private var seconds: Int64 { Int64(clock.now.timeIntervalSince1970) }

    // MARK: what the hub knows

    func look(_ new: Now) {
        if new.history != now.history { hasHeardPump = false }
        if new.pump.source != nil { hasHeardPump = true }
        if new != now { now = new }
    }

    func take(_ use: PumpUse) {
        hasHeardUse = true
        if use != now.use { now.use = use }
    }

    /// The person reads their own glucose here, so this iPhone reminds of their set.
    var isWearers: Bool { now.history != nil && !now.isTheirs && !now.isLinked }
    /// They use a pump: one shows, or this iPhone's person said so of their own glucose. Of somebody followed only what they share counts: the pump this iPhone's person chose is their own.
    var usesPump: Bool { now.pump.source != nil || !now.isTheirs && now.use.isUsed == true }
    var entries: [SiteEntry] { now.changes.compactMap(SiteEntry.init) }
    /// The pump's model id, when its source says it.
    var model: String? { now.pump.status?.model ?? now.pump.source?.model }

    /// The pump logic's settings for the card's `look`: their own sets, never on a card of somebody else's.
    func params(_ look: GraphConfig) -> PumpParams {
        var params = look.pump.params(dayStartMin: now.night.to, zone: zone())
        params.sets = SetConfig(sets)
        return params
    }

    /// The pump as followers are told it (Android's `toldPump`): the set with the person's own type and days, which no follower's
    /// device knows, and their usual and typical peak by their own settings, as of the pump's last word.
    func told(_ look: GraphConfig) -> PumpState {
        var pump = now.pump
        guard let at = pump.status?.t else { return pump }
        let params = params(look)
        pump.parts = PumpSets.told(parts: pump.parts, entries: entries, now: seconds, config: params.sets)
        let then = pump.now(at, params: params)
        pump.status?.usual = then?.usual
        pump.status?.peak = then?.peak
        return pump
    }

    // MARK: the infusion set

    /// Theirs are on their phone.
    var sets: [MySet] { now.isTheirs || now.isLinked ? [] : kept.sets }
    /// What a change logged now is about.
    var choice: SetChoice { PumpSets.choice(config: SetConfig(sets), entries: entries) }

    /// The set worn, as the card counts it; nil = no change known.
    var worn: PumpPart? {
        PumpSets.site(
            parts: now.pump.parts, entries: entries, now: seconds,
            config: now.pump.source?.rank == .sukrara ? SetConfig() : SetConfig(sets))
    }

    /// Whole days `set` has left (0 = due today, below 0 late); nil = no length known.
    func left(_ set: PumpPart) -> Int? {
        set.lifeDays.map {
            PumpDays.left(
                start: set.start, lifeDays: $0, now: seconds, dayStartMin: now.night.to, zone: zone())
        }
    }

    /// The day `set` is due, at its start.
    func due(_ start: Int64, days: Int) -> Date {
        let day = PumpDays.due(start: start, lifeDays: days, dayStartMin: now.night.to, zone: zone())
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone()
        let first = DateComponents(year: 1970, month: 1, day: 1, hour: 12)
        let at = calendar.date(from: first).flatMap {
            calendar.date(byAdding: .day, value: Int(day), to: $0)
        }
        return at ?? Date(timeIntervalSince1970: TimeInterval(day * 86_400))
    }

    /// The log's newest change, when it is the one of the set worn: the pump's own report of it is at most some hours apart.
    var last: Treatment? {
        guard let worn, let newest = now.changes.filter({ !$0.del }).max(by: { $0.t < $1.t }),
            abs(newest.t - worn.start) <= PumpSets.sameChangeS
        else { return nil }
        return newest
    }

    /// A set change at `t` (nil = now) with the set used last, and the days it lasts them.
    func change(at t: Int64? = nil, set: String? = nil, days: Int? = nil) -> Treatment {
        let (choice, now) = (choice, clock.now)
        let set = set ?? choice.next
        return Treatment(
            k: .site, a: 0, t: t ?? Int64(now.timeIntervalSince1970),
            u: Int64(now.timeIntervalSince1970 * 1000),
            o: self.now.isLinked ? .follower : .phone, st: set, sd: days ?? choice.days(set))
    }

    /// Puts `set` on their list, or a changed one in its place. *Days It Lasts* of the one they wear is its change's too, so its
    /// due day moves on every device; one that comes back while worn takes the days it was logged with.
    func put(_ set: MySet) async -> Answer {
        let worn = now.changes.filter { !$0.del }.max { $0.t < $1.t }
        var set = set
        var sets = kept.sets
        var logged: Treatment?
        if let i = sets.firstIndex(where: { $0.id == set.id }) {
            sets[i] = set
            if var worn, worn.st == set.id, worn.sd != set.days {
                (worn.sd, worn.u) = (
                    set.days, max(Int64(clock.now.timeIntervalSince1970 * 1000), worn.u + 1)
                )
                logged = worn
            }
        } else {
            if let days = worn?.sd, worn?.st == set.id { set.days = days }
            sets.append(set)
        }
        if let logged, case .failure(let why) = await log([logged]) { return .failure(why) }
        return await keep { $0.sets = sets }
    }

    /// Takes a set off their list; the changes logged with it stay. One worn that only the pump reported gets a change of its own
    /// first: nothing else says its days any more.
    func remove(_ id: String) async -> Answer {
        if let worn, worn.type == id,
            !entries.contains(where: {
                !$0.deleted && $0.type == id && abs($0.t - worn.start) <= PumpSets.sameChangeS
            }), case .failure(let why) = await log([change(at: worn.start, set: id, days: worn.lifeDays)])
        {
            return .failure(why)
        }
        return await keep { $0.sets.removeAll { $0.id == id } }
    }

    /// The list as it was, for *Undo*.
    func set(sets: [MySet]) async -> Answer { await keep { $0.sets = sets } }
    func set(reminders: SetReminders) async -> Answer { await keep { $0.reminders = reminders } }
    func set(clockPrompt on: Bool) async -> Answer { await keep { $0.clockPrompt = on } }
    func set(clockApartMin minutes: Int) async -> Answer { await keep { $0.clockApartMin = minutes } }
    /// All of it, of a settings file.
    func set(_ new: KeptPumpCare) async -> Answer { await keep { $0 = new.checked } }

    private func keep(_ change: (inout KeptPumpCare) -> Void) async -> Answer {
        guard isLoaded else { return .failure(.notStored) }
        var new = kept
        change(&new)
        guard new != kept else { return .success(()) }
        let before = kept
        kept = new
        do { try await keptFile.save(new) } catch {
            if kept == new { kept = before }
            return .failure(.notStored)
        }
        changed()
        return .success(())
    }

    /// **+** has a side for the set: a pump is used, or a set was changed in the last month.
    var offersSet: Bool {
        usesPump || now.changes.contains { !$0.del && $0.t >= seconds - 31 * 86_400 }
    }

    /// The change logged a moment ago: **+** corrects it, so that it isn't logged twice; nil = a new one.
    var correcting: Treatment? {
        let known = now.changes.compactMap { one in SiteEntry(one).map { (one, $0) } }
        return PumpSets.correct(known.map(\.1), now: seconds).map { known[$0].0 }
    }

    // MARK: what is told outside

    /// What to tell now. Between two people, and at a start, nobody is open: what iOS has waits for who comes.
    func telling() -> PumpToTell {
        guard isLoaded, now.history != nil else { return .unchanged }
        guard let rules, isWearers else {
            remember(PumpCareMemory())
            return .nothing
        }
        let insulin = now.pump.status?.insulin
        let (next, telling) = PumpCarePlan.step(
            memory,
            .init(
                worn: worn.map { .on($0) } ?? (hasHeardPump || hasHeardUse && !usesPump ? .none : .unknown),
                name: worn?.type.flatMap { id in PumpSets.set(id)?.name ?? sets.first { $0.id == id }?.name
                },
                refill: now.pump.parts.filter { $0.kind == .insulin && $0.by == .pump }.map(\.start).max(),
                units: insulin?.units, unitsT: insulin?.t, clock: now.use.clock),
            kept, night: now.night, zone: zone(), now: seconds, rules: rules)
        remember(next)
        return .these(telling)
    }

    /// The question about a new reservoir, for the page.
    var refill: Int64? { isWearers ? memory.pendingRefill(at: seconds) : nil }
    /// How far the pump's clock is behind this iPhone's, for the page; nil = they match, or nobody says.
    var clockApartS: Int64? { isWearers && memory.clock.apartS != 0 ? memory.clock.apartS : nil }

    /// What was asked outside is answered, there or on a page.
    func answer(_ answer: PumpAnswer) async -> Answer {
        switch answer {
        case .changed:
            let done = await log([change()])
            guard case .success = done else { return done }
        case .snooze:
            guard let rules else { return .failure(.noLogic) }
            var next = memory
            next.snooze = rules.snoozed(at: seconds, night: now.night, zone: zone())
            remember(next)
        case .remindersOff:
            let done = await keep { $0.reminders.on = false }
            guard case .success = done else { return done }
        case .refill(let isSetToo):
            // *Yes* of a question that is over logs nothing
            guard let at = memory.pendingRefill(at: seconds) else { break }
            if isSetToo, case .failure(let why) = await log([change(at: at)]) { return .failure(why) }
            var next = memory
            next.refillAnswered = at
            remember(next)
        case .clockSeen:
            var next = memory
            if !next.clock.asked.isEmpty { (next.clock.seen, next.clock.asked) = (next.clock.asked, "") }
            remember(next)
        case .clockOff:
            let done = await keep { $0.clockPrompt = false }
            guard case .success = done else { return done }
        }
        changed()
        return .success(())
    }

    private func remember(_ new: PumpCareMemory) {
        guard new != memory else { return }
        memory = new
        let before = saving
        saving = Task { [memoryFile] in
            await before?.value
            try? await memoryFile.save(new)
        }
    }

    /// All that was remembered is on the disk.
    func settled() async { await saving?.value }

    // MARK: what the alert rules know

    /// The high's checklist asks about the set of who wears a pump (SPEC §9). nil = nobody can say yet: what it showed stays.
    var checklist: PumpSetNow?? {
        if now.isTheirs { return .some(nil) }
        guard usesPump else { return now.use.isUsed == nil && !hasHeardPump ? nil : .some(nil) }
        let start = [
            now.pump.parts.filter { $0.kind == .site }.map(\.start).max(),
            entries.filter { !$0.deleted }.map(\.t).max(),
        ].compactMap(\.self).max()
        return PumpSetNow(start: start.map { Date(timeIntervalSince1970: TimeInterval($0)) })
    }

    /// This iPhone reads the glucose itself, from a Libre 3, the only sensor it reads: no pump gets that, so none rings for it (SPEC §2).
    /// One that a pump reads too, as a Dexcom, must not count here.
    var isSensorHere: Bool { now.glucose == .sensor }

    /// The pump in use that gets one's own glucose too: what *Where should your alerts ring?* is answered about.
    var alarmPump: PumpSystem? {
        guard isWearers, !isSensorHere else { return nil }
        return now.use.system
            ?? PumpSystem.inUse(
                chosen: "", glucose: now.glucose.map(PumpDesk.shared), read: now.pump.source?.id)
    }

    /// Home's *Choose your pump*: nobody said which, none shows, and this iPhone has signs of one: an account, a set of theirs, or
    /// one changed in the last month.
    func asksWhichPump(_ facts: PumpFacts, at time: Date) -> Bool {
        guard isLoaded, isWearers, !facts.isAnswered, facts.pump == nil, now.pump.source == nil else { return false }
        let month = Int64(time.timeIntervalSince1970) - 31 * 86_400
        return facts.easyView != nil || !kept.sets.isEmpty || now.changes.contains { !$0.del && $0.t >= month }
    }

    /// Home asks once: a pump shows beside one's own glucose, nobody answered, and it wasn't closed for this pump.
    func asksWhereAlertsRing(_ settings: AlertSettings) -> Bool {
        guard isLoaded, let alarmPump, now.pump.source != nil || alarmPump.unread, settings.on, settings.rings.isEmpty
        else {
            return false
        }
        return memory.ringsTipClosed != alarmPump.rawValue
    }

    func closeRingsTip() {
        guard let alarmPump else { return }
        var next = memory
        next.ringsTipClosed = alarmPump.rawValue
        remember(next)
    }

    /// Whether the answer holds at `t` (SPEC §2 "Alert sources"): only for one's own glucose, about the pump in use, while that
    /// one is heard. In doubt it doesn't, and Sukrara rings. `t` may be to come: nothing new was heard until then.
    func holds(_ settings: AlertSettings, at t: Date) -> Bool {
        PumpRings.holds(
            answeredFor: settings.ringsPump, pump: alarmPump, read: now.pump, now: Int64(t.timeIntervalSince1970))
    }

    /// The answer is about another pump, or about nobody's here: it goes. While nobody can say which pump is in use, or none gets this
    /// glucose (`isSensorHere`), it only doesn't hold.
    func isAboutAnother(_ settings: AlertSettings) -> Bool {
        guard !settings.rings.isEmpty || !settings.ringsPump.isEmpty, now.history != nil else {
            return false
        }
        if now.isTheirs { return true }
        if let alarmPump { return settings.ringsPump != alarmPump.rawValue }
        return now.use.isUsed == false
    }
}

/// What a person answers to a notification about their pump, or to the same question on its page.
nonisolated enum PumpAnswer: Equatable, Sendable {
    case changed, snooze, remindersOff
    /// The new reservoir: the set was changed with it, or not.
    case refill(isSetToo: Bool)
    case clockSeen, clockOff
}
