// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.FollowerSettingsBridge
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.data.settings.SettingsFrom
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The settings as the windows' process gives them, by schema id ([put]): it owns the file, this keeps none. Settings that share one
 * stored JSON (the alerts', SPEC §3) are one value under its key. What the logic derives itself (`alerts.source`) stays here.
 */
class WindowSettings : SettingsRepository {
    private val values = MutableStateFlow<Map<String, JsonElement>>(emptyMap())

    /** The new [settings]; null puts one back to its default. Whose alerts these are follows *Settings from* (`alerts.source`). */
    fun put(settings: Map<String, JsonElement>) =
        values.update { was ->
            val now = (was + settings).filterValues { it != JsonNull }
            val source = FollowerSettingsBridge.sourceOf(SettingsFrom.fromWire(read(now, SettingsFrom.Stored)))
            val alerts = now[ALERTS] as? JsonObject ?: AlertSettingsCodec.toJson(AlertSettings())
            now + (ALERTS to JsonObject(alerts + ("source" to JsonPrimitive(source.wire))))
        }

    override fun <T> flow(spec: SettingSpec<T>): Flow<T> = values.map { read(it, spec) }.distinctUntilChanged()

    /** The number at the schema id [id]; null = the window didn't say. */
    fun number(id: String): Flow<Double?> = values.map { (it[id] as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }.distinctUntilChanged()

    override suspend fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    ) = update(spec) { value }

    override suspend fun <T> update(
        spec: SettingSpec<T>,
        transform: (T) -> T,
    ) = values.update { it + (idOf(spec) to written(transform(read(it, spec)))) }

    @Suppress("UNCHECKED_CAST")
    private fun <T> read(
        from: Map<String, JsonElement>,
        spec: SettingSpec<T>,
    ): T {
        val v = from[idOf(spec)] ?: return spec.default
        val p = v as? JsonPrimitive
        val typed: Any? =
            when (spec.default) {
                is Double -> p?.takeIf { !it.isString }?.doubleOrNull
                is Boolean -> p?.takeIf { !it.isString }?.booleanOrNull
                else -> p?.takeIf { it.isString }?.content ?: v.toString()
            }
        return typed?.let { (spec as Setting<Any>).sanitize(it) as T } ?: spec.default
    }

    private fun written(value: Any?): JsonElement =
        when (value) {
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            else -> value.toString().let { if (it.startsWith("{")) Json.parseToJsonElement(it) else JsonPrimitive(it) }
        }

    private fun idOf(spec: SettingSpec<*>): String {
        val id = (spec as Setting<*>).id
        return if (id in shared) spec.key else id
    }

    private companion object {
        const val ALERTS = "alerts"

        /** The ids that are a path inside one stored JSON. */
        val shared = SettingsSpec.SETTINGS.filter { it.path != null }.map { it.id }.toSet()
    }
}
