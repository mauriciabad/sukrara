// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetKind
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * *My infusion sets* as stored (`pump.sets`): a JSON list in her order, `{"id", "days"}` and, for a custom one only,
 * `"name"` and `"look"`.
 */
object MySetsSetting {
    val Setting = SchemaSettings.text("pump.sets", default = "")
    val AutoSet = SchemaSettings.bool("pump.autoSet", default = true)

    /** A single custom set is the wearer's own choice. Steel sets can skip the cannula fill. */
    fun miniMed(set: MySet): Boolean {
        val known = PumpSets.set(set.id) ?: return PumpSets.custom(set.id)
        return CareLinkPumpMap.INFO.model in known.pumps && known.kind != SetKind.Steel
    }

    /** A custom set's name, at most (a set's card has two short lines). */
    const val NAME_MAX = 40

    fun flow(settings: SettingsRepository): Flow<SetConfig> =
        settings
            .flow(Setting)
            .map { SetConfig(decode(it)) }
            .distinctUntilChanged()

    /** Changes the list in one edit, so two quick taps both land. */
    suspend fun update(
        settings: SettingsRepository,
        change: (List<MySet>) -> List<MySet>,
    ) = settings.update(Setting) { encode(change(decode(it))) }

    private val json = Json { ignoreUnknownKeys = true }

    /** What isn't a set is left out, one by one: an id nobody knows, a custom one without a name, the same one twice. */
    fun decode(text: String): List<MySet> {
        if (text.isBlank()) return emptyList()
        val wire = runCatching { json.decodeFromString<List<Wire>>(text) }.getOrNull() ?: return emptyList()
        return wire.mapNotNull(::set).distinctBy { it.id }
    }

    private fun set(w: Wire): MySet? {
        val known = PumpSets.set(w.id)
        val days = w.days?.takeIf { it in DAYS } ?: known?.days ?: return null
        if (known != null) return MySet(known.id, days)
        val name =
            w.name
                ?.trim()
                ?.take(NAME_MAX)
                ?.takeIf { it.isNotEmpty() && PumpSets.custom(w.id) } ?: return null
        return MySet(w.id, days, name, w.look.takeIf { it in SetCatalog.CUSTOM_LOOKS } ?: SetCatalog.CUSTOM_LOOKS.first())
    }

    fun encode(sets: List<MySet>): String =
        if (sets.isEmpty()) "" else json.encodeToString(sets.map { Wire(it.id, it.days, it.name, it.look) })

    private val DAYS = SettingsSpec.SET_DAYS.let { it.min.toInt()..it.max.toInt() }

    @Serializable
    private data class Wire(
        val id: String,
        val days: Int? = null,
        val name: String? = null,
        val look: String? = null,
    )
}
