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
        if all.name.isEmpty { (all.name, all.firstName) = (kept.name, kept.firstName) }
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
    /// `newer` began without `kept`: a key of its own is somebody it couldn't name, or somebody the person said is someone else. Its
    /// sensors say who that is: a person known before (their histories become one, `moved`), or one of their own. One without a
    /// sensor is whoever was read.
    public static func joined(_ kept: LanPeople, _ newer: LanPeople) -> LanPeople {
        var all = kept
        var moved = (kept.moved ?? [:]).merging(newer.moved ?? [:]) { $1 }
        let known = kept.sensors.filter { moved[$0.key] == nil }
        let unnamed = newer.unnamed ?? []
        func person(_ who: String) -> String {
            if let person = moved[who] { return person }
            if who == kept.read || known[who] != nil { return who }
            let theirs = newer.sensors[who] ?? []
            if theirs.isEmpty { return unnamed.contains(who) ? kept.read : who }
            let those = known.filter { !$0.value.isDisjoint(with: theirs) }.keys
            return those.contains(kept.read) ? kept.read : those.count == 1 ? those.first! : who
        }
        for who in unnamed.union(newer.sensors.keys).union([newer.read]) where person(who) != who {
            moved[who] = person(who)
        }
        // one that goes to somebody who goes on to somebody else
        moved = moved.mapValues { moved[$0] ?? $0 }
        all.sensors = known
        for (who, sensors) in newer.sensors {
            all.sensors[person(who), default: []].formUnion(sensors)
            all.declined.subtract(sensors)
        }
        all.declined.formUnion(newer.declined)
        // read by what the folders say alone, and nothing came: the file knows it better
        let isGuess = (newer.sensors[newer.read] ?? []).isEmpty && known[newer.read] != nil
        all.read = isGuess ? kept.read : person(newer.read)
        for (who, turns) in newer.turns ?? [:] {
            let before = kept.turns?[person(who)]?.turns ?? []
            let first = turns.turns.first?.from ?? .infinity
            all.turns = (all.turns ?? [:]).merging([
                person(who): JugglucoTurns(before.filter { $0.from < first } + turns.turns)
            ]) { $1 }
        }
        all.moved = moved.isEmpty ? nil : moved
        all.unnamed = kept.unnamed?.subtracting(moved.keys)
        return all
    }
}
