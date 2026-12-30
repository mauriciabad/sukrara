// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.settings.SettingsSpec

/** Settings by their id in the schema, as Android's; what keeps them is Swift's, under the id. */
class Setting<T : Any> internal constructor(
    override val key: String,
    override val default: T,
) : SettingSpec<T>

object SchemaSettings {
    fun number(id: String): Setting<Double> = Setting(id, SettingsSpec.NUMBERS.getValue(checkNotNull(SettingsSpec.SETTINGS.first { it.id == id }.number)).default)

    fun text(id: String, default: String): Setting<String> = Setting(id, default)
}
