// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// How what each source keeps joins what came while its file couldn't be read (`Joinable`), as in SukraraCore's own.

extension NightscoutState: Joinable {
    /// A log begun for the same site while this one couldn't be opened: what either sent stays sent, and what one took back from
    /// the site that the other had sent is one entry (`join(newer:)`).
    public static func joined(_ kept: NightscoutState, _ newer: NightscoutState) -> NightscoutState {
        var all = kept
        all.join(newer: newer)
        all.site = newer.site
        // joined twice, each version still once
        all.past = all.past?.mapValues { list in
            var seen = Set<Treatment>()
            return list.filter { seen.insert($0).inserted }
        }
        return all
    }
}

extension CareLinkState: Joinable {
    public static func joined(_ kept: CareLinkState, _ newer: CareLinkState) -> CareLinkState {
        var all = newer
        if all.name.isEmpty { all.name = kept.name }
        all.sensor = newer.sensor ?? kept.sensor
        all.pumpMemory = newer.pumpMemory ?? kept.pumpMemory
        all.clocks = newer.clocks ?? kept.clocks
        all.fromPump = OldHistories.join(kept.fromPump, newer.fromPump)
        all.entries = .joined(kept.entries, newer.entries)
        return all
    }
}

extension LibreLinkUpSource.Reads: Joinable {
    static func joined(_ kept: Self, _ newer: Self) -> Self {
        Self(
            patient: newer.patient.isEmpty ? kept.patient : newer.patient,
            people: newer.people.isEmpty ? kept.people : newer.people)
    }
}

extension CareLinkSource.Reads: Joinable {
    static func joined(_ kept: Self, _ newer: Self) -> Self {
        Self(
            whose: newer.whose.isEmpty ? kept.whose : newer.whose,
            patients: newer.patients.isEmpty ? kept.patients : newer.patients,
            signedIn: newer.signedIn ?? kept.signedIn)
    }
}

extension DexcomShareSource.Held: Joinable {
    static func joined(_ kept: Self, _ newer: Self) -> Self { newer.account.isEmpty ? kept : newer }
}

extension EasyViewState: Joinable {
    public static func joined(_ kept: EasyViewState, _ newer: EasyViewState) -> EasyViewState {
        var all = kept
        all.pumps.merge(newer.pumps) { $1 }
        return all
    }
}

extension LeaveOutbox: Joinable {
    /// Every leave still to be sent, one with the answers it got since.
    public static func joined(_ kept: LeaveOutbox, _ newer: LeaveOutbox) -> LeaveOutbox {
        let known = Set(newer.leaves.map(\.wrap.id))
        return LeaveOutbox(leaves: kept.leaves.filter { !known.contains($0.wrap.id) } + newer.leaves)
    }
}

extension LanPeople: Joinable {
    /// `newer` read somebody it couldn't name (`JugglucoLanSource.readBack`). Their sensors say who it is: a person known before,
    /// or, with none of theirs, one of their own.
    public static func joined(_ kept: LanPeople, _ newer: LanPeople) -> LanPeople {
        var all = kept
        let theirs = newer.sensors[newer.read] ?? []
        for (who, sensors) in newer.sensors where who != newer.read { all.sensors[who, default: []].formUnion(sensors) }
        all.declined.formUnion(newer.declined)
        let known = kept.sensors.filter { !$0.value.isDisjoint(with: theirs) }.keys
        if theirs.isEmpty || newer.read == kept.read || known.contains(kept.read) {
            all.read = kept.read
        } else {
            all.read = known.count == 1 ? known.first! : newer.read
        }
        if !theirs.isEmpty { all.sensors[all.read, default: []].formUnion(theirs) }
        var turns = newer.turns ?? [:]
        if let now = turns.removeValue(forKey: newer.read) { turns[all.read] = now }
        if !turns.isEmpty { all.turns = (kept.turns ?? [:]).merging(turns) { $1 } }
        return all
    }
}
