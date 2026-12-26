// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

/// Keeps when Sukrara was awake (`Looks`) and has the notice said when it wasn't (`LookNotice`).
@Observable
final class LooksKeeper {
    private(set) var looks: Looks
    private(set) var settings: RunningSettings
    @ObservationIgnored private let looksFile: URL
    @ObservationIgnored private let settingsFile: URL
    @ObservationIgnored private let notice: LookNotice
    @ObservationIgnored private let clock: any TimeSource
    /// The facts the notice is planned by.
    @ObservationIgnored private var last: OutsideFacts?

    init(paths: SukraraPaths, system: any SystemRings, clock: any TimeSource = SystemClock()) {
        let folder = paths.appSupport.appending(path: "live", directoryHint: .isDirectory)
        looksFile = folder.appending(path: "looks.json", directoryHint: .notDirectory)
        settingsFile = folder.appending(path: "running.json", directoryHint: .notDirectory)
        looks = Self.read(looksFile) ?? Looks()
        settings = Self.read(settingsFile) ?? RunningSettings()
        notice = LookNotice(system: system)
        self.clock = clock
    }

    private static func read<Kept: Decodable>(_ file: URL) -> Kept? {
        (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Kept.self, from: $0) }
    }

    // MARK: Awake

    func opened() { change { $0.opened(at: clock.now) } }
    func left() { change { $0.left(at: clock.now) } }

    /// iOS lets Sukrara look: `look` is all of it.
    func whileLooking<Answer>(_ look: () async -> Answer) async -> Answer {
        let from = clock.now
        let answer = await look()
        change { $0.looked(from: from, to: clock.now) }
        return answer
    }

    /// Best effort: a disk that refuses costs a line of a statistic.
    private func change(_ edit: (inout Looks) -> Void) {
        edit(&looks)
        try? StoreFiles.write(JSONEncoder().encode(looks), to: looksFile)
    }

    #if DEBUG
        func pretend() {
            looks = Looks()
            for minutes in [1300.0, 1210, 1090, 940, 700, 655, 520, 410, 330, 240, 170, 95, 30] {
                let at = clock.now.addingTimeInterval(-minutes * 60)
                looks.looked(from: at, to: at.addingTimeInterval(8))
            }
        }
    #endif

    // MARK: The notice

    /// Something came from the source, or was looked for.
    func told(_ facts: OutsideFacts) async {
        last = facts
        let isAsked = facts.glucose.history != nil && !facts.ownSensor
        await notice.looks(
            sayAfter: isAsked ? settings.sayUnlooked.hours : nil, newest: facts.newest?.t,
            name: facts.glucose.whose == .theirs ? facts.glucose.name : nil)
    }

    /// false = it couldn't be kept, and nothing changed.
    func set(_ say: SayUnlooked) async -> Bool {
        var new = settings
        new.sayUnlooked = say
        guard (try? StoreFiles.write(JSONEncoder().encode(new), to: settingsFile)) != nil else { return false }
        settings = new
        if let last { await told(last) }
        return true
    }
}
