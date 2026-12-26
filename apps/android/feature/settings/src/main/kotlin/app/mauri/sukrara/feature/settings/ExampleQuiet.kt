// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.staticCompositionLocalOf
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.settings.SettingsSpec

/**
 * How long the example's treatments quiet the alerts ([app.mauri.sukrara.graph.ExampleCard]): the person's own rules, as
 * their card draws them ([SettingsScreen] provides the alert runtime's), so no picture says a length they didn't set.
 * On its own (tests): Sukrara's defaults.
 */
internal val LocalExampleQuiet =
    staticCompositionLocalOf {
        TreatmentQuiet(
            rapidS = SettingsSpec.MUTE_INSULIN.default.toLong() * 60,
            carbsS = SettingsSpec.MUTE_CARBS.default.toLong() * 60,
        )
    }
