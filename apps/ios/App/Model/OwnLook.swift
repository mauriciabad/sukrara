// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph

nonisolated extension LookFacts {
    /// What shows while `theirs` is the followed person's card (nil = none is): their choices, with the ones that go by the
    /// screen and the person holding it still this iPhone's.
    func shown(as theirs: GraphConfig?) -> LookFacts {
        guard var config = theirs else { return self }
        config.metricsSmaller = self.config.metricsSmaller
        return LookFacts(unit: unit, config: config, wears: wears, activity: activity)
    }

    /// This iPhone's own after `new` was chosen: while `theirs` shows, nothing of the card but what stays its own.
    func with(_ new: LookFacts, while theirs: GraphConfig?) -> LookFacts {
        guard theirs != nil else { return new }
        var config = self.config
        config.metricsSmaller = new.config.metricsSmaller
        return LookFacts(unit: new.unit, config: config, wears: new.wears, activity: new.activity)
    }
}
