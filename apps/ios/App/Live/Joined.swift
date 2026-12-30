// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// How what the hub keeps joins what came while its file couldn't be read (`Joinable`), as in SukraraCore's own.

nonisolated extension KeptLog: Joinable {
    static func joined(_ kept: KeptLog, _ newer: KeptLog) -> KeptLog {
        var all = newer
        all.own = .joined(kept.own, newer.own)
        if all.given.isEmpty { (all.given, all.locks) = (kept.given, kept.locks) }
        if newer.name == nil { (all.name, all.firstName) = (kept.name, kept.firstName) }
        all.sensor = newer.sensor ?? kept.sensor
        all.answered = newer.answered ?? kept.answered
        all.readsSince = newer.readsSince ?? kept.readsSince
        all.earlier = newer.earlier ?? kept.earlier
        // no pen is read while this can't be (`PensPart.copy`)
        if newer.pens == nil { (all.pens, all.pensAt) = (kept.pens, kept.pensAt) }
        if let had = kept.writers { all.writers = had.merging(newer.writers ?? [:]) { $1 } }
        return all
    }
}

nonisolated extension KeptSource: Joinable {
    /// What is read is what the source has said since; nothing yet: what was.
    static func joined(_ kept: KeptSource, _ newer: KeptSource) -> KeptSource {
        var all = newer.isSaid != true && newer.source.kind == nil && newer.history == nil ? kept : newer
        all.sharing = newer.sharing.map { .joined(kept.sharing ?? KeptSharing(), $0) } ?? kept.sharing
        return all
    }
}

nonisolated extension KeptSharing: Joinable {
    /// The switch is the newer one's, on or off, unless that wasn't known then, or only by the second copy.
    static func joined(_ kept: KeptSharing, _ newer: KeptSharing) -> KeptSharing {
        var all = StoreFiles.joined(kept, newer, since: KeptSharing())
        let known = newer.isUnknown == true || newer.isFromCopy == true ? kept : newer
        (all.isOn, all.isUnknown, all.isFromCopy) = (known.isOn, known.isUnknown, known.isFromCopy)
        return all
    }
}

nonisolated extension AlertSettings: @retroactive Joinable {
    public static func joined(_ kept: AlertSettings, _ newer: AlertSettings) -> AlertSettings {
        StoreFiles.joined(kept, newer, since: AlertSettings())
    }
}

nonisolated extension LookFacts: Joinable {
    static func joined(_ kept: LookFacts, _ newer: LookFacts) -> LookFacts {
        StoreFiles.joined(kept, newer, since: LookFacts())
    }
}

nonisolated extension SensorEndSettings: Joinable {
    static func joined(_ kept: SensorEndSettings, _ newer: SensorEndSettings) -> SensorEndSettings {
        StoreFiles.joined(kept, newer, since: SensorEndSettings())
    }
}

nonisolated extension SettingsBefore: Joinable {
    static func joined(_ kept: SettingsBefore, _ newer: SettingsBefore) -> SettingsBefore { newer }
}

/// All settings as they were before a file's: the last time that was begun says what comes back.
nonisolated extension OwnSettings: Joinable {
    static func joined(_ kept: OwnSettings, _ newer: OwnSettings) -> OwnSettings { newer }
}

nonisolated extension PenSettings: Joinable {
    static func joined(_ kept: PenSettings, _ newer: PenSettings) -> PenSettings {
        StoreFiles.joined(kept, newer, since: PenSettings())
    }
}

nonisolated extension RunningSettings: Joinable {
    static func joined(_ kept: RunningSettings, _ newer: RunningSettings) -> RunningSettings {
        StoreFiles.joined(kept, newer, since: RunningSettings())
    }
}

nonisolated extension KeptPumpCare: Joinable {
    /// Settings, but for *My Infusion Sets*: those of before, each as it is now, then the new ones.
    static func joined(_ kept: KeptPumpCare, _ newer: KeptPumpCare) -> KeptPumpCare {
        var all = StoreFiles.joined(kept, newer, since: KeptPumpCare())
        let known = Set(kept.sets.map(\.id))
        all.sets =
            kept.sets.map { set in newer.sets.first { $0.id == set.id } ?? set }
            + newer.sets.filter { !known.contains($0.id) }
        return all.checked
    }
}

nonisolated extension PumpCareMemory: Joinable {
    /// The set as it was seen last; whatever was told, asked or answered, then or since, isn't again.
    static func joined(_ kept: PumpCareMemory, _ newer: PumpCareMemory) -> PumpCareMemory {
        var all = newer
        let isUnseen = newer.siteStart == 0
        if isUnseen {
            (all.siteStart, all.lifeDays, all.isPod, all.name) = (kept.siteStart, kept.lifeDays, kept.isPod, kept.name)
        }
        if isUnseen || abs(newer.siteStart - kept.siteStart) <= PumpSets.sameChangeS {
            if newer.planned.isEmpty { all.planned = kept.planned }
            all.reminded = max(kept.reminded, newer.reminded)
            if newer.snooze == 0 { all.snooze = kept.snooze }
            all.toldNoDays = newer.toldNoDays || kept.toldNoDays
        }
        all.refillAsked = max(kept.refillAsked, newer.refillAsked)
        all.refillAnswered = max(kept.refillAnswered, newer.refillAnswered)
        if kept.unitsT > newer.unitsT { (all.units, all.unitsT) = (kept.units, kept.unitsT) }
        all.jump = max(kept.jump, newer.jump)
        if newer.clock.seen.isEmpty { all.clock.seen = kept.clock.seen }
        if all.clock.asked == all.clock.seen { all.clock.asked = "" }
        all.ringsTipClosed = newer.ringsTipClosed ?? kept.ringsTipClosed
        return all
    }
}

nonisolated extension OwnHistories: Joinable {
    /// Every history of one's own, then and since. One that the person said is somebody else's stays out: nothing of it goes up (#402).
    static func joined(_ kept: OwnHistories, _ newer: OwnHistories) -> OwnHistories {
        // nothing was heard since
        guard newer != OwnHistories() else { return kept }
        var all = newer
        let since = Set((newer.before + [newer.open].compactMap(\.self)).map(\.id))
        let gone = (newer.disowned ?? []).union((kept.disowned ?? []).subtracting(since))
        var before = kept.before.filter { !newer.before.contains($0) }
        if let open = kept.open {
            if open.id == newer.open?.id, open.kind == newer.open?.kind {
                all.open?.site = newer.open?.site ?? open.site
            } else if !newer.before.contains(where: { $0.id == open.id && $0.kind == open.kind }) {
                before.append(open)
            }
        }
        all.before = before.filter { !gone.contains($0.id) } + newer.before
        all.disowned = gone.isEmpty ? nil : gone
        return all
    }
}

nonisolated extension KeptSettings: Joinable {
    /// What was confirmed, closed or searched, then and since.
    static func joined(_ kept: KeptSettings, _ newer: KeptSettings) -> KeptSettings {
        var all = newer
        all.levelsConfirmed = newer.levelsConfirmed ?? kept.levelsConfirmed
        all.asksAgain = newer.asksAgain ?? kept.asksAgain
        all.closed = kept.closed.union(newer.closed)
        all.crashSeen = [kept.crashSeen, newer.crashSeen].compactMap(\.self).max()
        all.searches = kept.searches
        for one in newer.searches.reversed() { all.searched(one) }
        return all
    }
}

nonisolated extension KeptHealth: Joinable {
    /// The switch as the person said it since, if they did; without a word of theirs nothing was written since. All that either wrote is
    /// in Health.
    static func joined(_ kept: KeptHealth, _ newer: KeptHealth) -> KeptHealth {
        guard newer.isSaid == true else { return kept }
        var all = newer
        all.written.add(kept.written)
        all.others.add(kept.others)
        // Health takes one reading a minute, and the other source's stays
        if let history = newer.history, history != kept.history { all.others.add(kept.written) }
        all.owed.add(kept.owed.minutes.filter { !newer.written.contains($0) })
        all.history = newer.history ?? kept.history
        all.version = max(kept.version, newer.version)
        all.last.merge(kept.last) { max($0, $1) }
        return all
    }
}

nonisolated extension KeptHealthLog: Joinable {
    /// Each entry as it was written last: what is in Health can be deleted there only by whoever knows it.
    static func joined(_ kept: KeptHealthLog, _ newer: KeptHealthLog) -> KeptHealthLog {
        var all = newer
        all.entries = kept.entries.merging(newer.entries) { $1.version >= $0.version ? $1 : $0 }
        return all
    }
}

nonisolated extension PumpChoice: Joinable {
    /// The pump that was chosen last, and of each pump whose it is.
    static func joined(_ kept: PumpChoice, _ newer: PumpChoice) -> PumpChoice {
        PumpChoice(
            pump: newer.pump.isEmpty ? kept.pump : newer.pump, whose: kept.whose.merging(newer.whose) { $1 })
    }
}

nonisolated extension SensorCalendar.Kept: Joinable {
    /// Every sensor that has its event: none gets a second one.
    static func joined(_ kept: Self, _ newer: Self) -> Self {
        Self(
            on: kept.on || newer.on,
            added: Array(
                (kept.added.filter { one in !newer.added.contains { $0.isSame(one.start) } } + newer.added).suffix(20)))
    }
}

nonisolated extension PastAlerts.Kept: Joinable {
    /// All of the day's, if they are about the same person.
    static func joined(_ kept: Self, _ newer: Self) -> Self {
        guard newer.of == nil || newer.of == kept.of else { return newer }
        return Self(
            of: kept.of,
            notes: (kept.notes.filter { !newer.notes.contains($0) } + newer.notes).sorted { $0.at < $1.at })
    }
}
