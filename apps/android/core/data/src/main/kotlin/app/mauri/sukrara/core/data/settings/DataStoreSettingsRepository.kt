// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.KeptDataStore
import app.mauri.sukrara.core.data.StorageHealth
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.files.FileStore
import app.mauri.sukrara.core.data.reasonOf
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * The Preferences DataStore files, one per schema store (`SettingsSpec.Stores`), each created once (DataStore allows
 * one instance per file). A damaged file is copied aside and reported, then its settings read as defaults. [dirOf] is
 * each store's directory (device-protected or credential-encrypted, `DeviceProtected.SETTINGS`); it throws for a store
 * that can't be opened now (credential-encrypted before the first unlock).
 */
class PreferenceStores(
    private val dirOf: (String) -> File,
    private val corruption: CorruptionLog,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** Told while a store can't be written; what it lacks is kept in memory meanwhile ([KeptDataStore]). */
    private val health: StorageHealth = StorageHealth(),
) {
    /** Every store in [dir]. */
    constructor(dir: File, corruption: CorruptionLog, clock: Clock, scope: CoroutineScope) : this({ dir }, corruption, clock, scope)

    private val known: Set<String> = schemaStores()
    private val opened = mutableMapOf<String, DataStore<Preferences>>()

    /** Damaged stores already copied aside and reported (a full phone can't replace the file: it is read again). */
    private val damaged = mutableSetOf<String>()

    @Synchronized
    fun store(name: String): DataStore<Preferences> {
        require(name in known) { "'$name' is not a settings store of the schema" }
        return opened.getOrPut(name) {
            val file = File(dirOf(name), "$name.preferences_pb")
            // Only a healthy, unset car preference may default to on. Never undo an unreadable opt-out.
            val fallback =
                if (name == CarSettings.Screen.store) {
                    preferencesOf(CarSettings.Screen.preferenceKey to false)
                } else {
                    emptyPreferences()
                }
            val disk =
                PreferenceDataStoreFactory.create(
                    corruptionHandler =
                        ReplaceFileCorruptionHandler { error ->
                            if (synchronized(damaged) { damaged.add(name) }) {
                                val now = clock.now()
                                val copy = FileStore.setAside(file, now.toEpochMilli())
                                corruption.report(CorruptFile(StoreKind.Settings, name, copy, now, reasonOf(error)))
                            }
                            fallback
                        },
                    scope = scope,
                    produceFile = { file },
                )
            KeptDataStore("settings $name", disk, fallback, health, scope)
        }
    }
}

/** The schema's Android store of secrets: the Keystore [app.mauri.sukrara.core.model.storage.SecureStore], not a DataStore. */
const val SECURE_STORE = "secure"

/** The schema's store for the source (`source.person`, `source.kind`): the typed state file `source.json`, not a DataStore. */
const val STATE_STORE = "state"

/** The Preferences DataStore files the schema names (`store:key` of every Android setting but the secrets and the source). */
fun schemaStores(): Set<String> =
    SettingsSpec.SETTINGS
        .mapNotNull { info -> info.android.substringBefore(':').takeIf { it.isNotEmpty() && it != SECURE_STORE && it != STATE_STORE } }
        .toSet()

/**
 * [SettingsRepository] on [PreferenceStores]. Accepts only [Setting]s (store and key from the schema). A store is opened
 * when a flow is collected, not when it is made, so a locked store only fails whoever reads it.
 */
class DataStoreSettingsRepository(private val stores: PreferenceStores) : SettingsRepository {
    override fun <T> flow(spec: SettingSpec<T>): Flow<T> {
        val setting = spec.asSetting()
        return kotlinx.coroutines.flow
            .flow { emitAll(stores.store(setting.store).data) }
            .map { prefs -> prefs[setting.preferenceKey]?.let(setting.sanitize) ?: setting.default }
            .distinctUntilChanged()
    }

    override suspend fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    ) {
        val setting = spec.asSetting()
        stores.store(setting.store).updateData { prefs ->
            prefs.toMutablePreferences().apply { this[setting.preferenceKey] = setting.sanitize(requireNotNull(value)) }
        }
    }

    override suspend fun <T> update(
        spec: SettingSpec<T>,
        transform: (T) -> T,
    ) {
        val setting = spec.asSetting()
        stores.store(setting.store).updateData { prefs ->
            val current = prefs[setting.preferenceKey]?.let(setting.sanitize) ?: setting.default
            prefs.toMutablePreferences().apply { this[setting.preferenceKey] = setting.sanitize(requireNotNull(transform(current))) }
        }
    }

    /** Back to the default (the key is removed, so a later default change applies). */
    suspend fun <T> reset(spec: SettingSpec<T>) {
        val setting = spec.asSetting()
        stores.store(setting.store).updateData { prefs ->
            prefs.toMutablePreferences().apply { remove(setting.preferenceKey) }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> SettingSpec<T>.asSetting(): Setting<T & Any> =
        requireNotNull(this as? Setting<*>) { "$this is not a schema Setting: build it with SchemaSettings" } as Setting<T & Any>
}
