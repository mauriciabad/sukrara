// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * What the person said of the sensor that source [kind] reads, for one that doesn't say it: how long it lasts, and its start set by hand,
 * which is about the source that is read ([spec]) alone. On a PC both are settings of the window's.
 */
fun WindowSettings.lifeOf(
    kind: SourceKind,
    spec: Flow<SourceSpec?>,
): Flow<LifeSettings> {
    val wear = checkNotNull(SourceRecord.wearSpec(kind)) { "$kind says how long its sensor lasts" }

    fun id(key: String?) = SettingsSpec.SETTINGS.first { it.android == "state:$key" }.id
    return combine(spec, number(id(kind.wear)), number(id("manualStart"))) { s, minutes, start ->
        LifeSettings(s?.person, wear.coerce(minutes ?: wear.default).toInt(), start?.toLong()?.takeIf { s?.kind == kind } ?: 0)
    }.distinctUntilChanged()
}
