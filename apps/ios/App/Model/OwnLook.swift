// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph

nonisolated extension GraphConfig {
    /// What is each device's own (`"mirror": false` in contracts/settings/settings.json) as `other` has it: how the metrics
    /// fit this screen, the times left beside the graph, and the shape of active insulin.
    fileprivate mutating func takeOwn(of other: GraphConfig) {
        metricsSmaller = other.metricsSmaller
        (sensorTime, setTime, reservoir, battery) = (other.sensorTime, other.setTime, other.reservoir, other.battery)
        pump.shape = other.pump.shape
    }
}

nonisolated extension LookFacts {
    /// What shows while `theirs` is the followed person's card (nil = none is): their choices, with the ones that go by the
    /// screen and the person holding it still this iPhone's.
    func shown(as theirs: GraphConfig?) -> LookFacts {
        guard var config = theirs else { return self }
        config.takeOwn(of: self.config)
        return LookFacts(unit: unit, config: config, wears: wears, activity: activity, watchOpensOn: watchOpensOn)
    }

    /// This iPhone's own after `new` was chosen: while `theirs` shows, nothing of the card but what stays its own.
    func with(_ new: LookFacts, while theirs: GraphConfig?) -> LookFacts {
        guard theirs != nil else { return new }
        var config = self.config
        config.takeOwn(of: new.config)
        return LookFacts(
            unit: new.unit, config: config, wears: new.wears, activity: new.activity,
            watchOpensOn: new.watchOpensOn)
    }
}
