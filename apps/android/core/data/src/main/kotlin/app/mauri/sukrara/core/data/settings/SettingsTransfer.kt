// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What [SettingsTransfer.import] did. */
sealed interface ImportResult {
    /**
     * [count] settings were applied; [alertsChanged] = the alert settings were among them (the thresholds should be
     * reviewed); [unused] = the file's others: not a setting of this version, or a value it can't take.
     */
    data class Done(val count: Int, val alertsChanged: Boolean = false, val unused: Int = 0) : ImportResult

    /** Not a Sukrara settings file (or not JSON): nothing changed. */
    data object NotSettings : ImportResult
}

/**
 * Settings › Advanced › Settings: the person's options as one JSON file (export / import) and back to the defaults
 * (reset), driven by THE schema (`SettingsSpec.SETTINGS`): every Android setting is carried unless [KEPT] names it with
 * the reason (`SettingsTransferTest` lists what is carried: a new setting fails it until one of the two is chosen).
 * Identity, followers, the sensor pairing and the accounts are not settings of the schema and are never
 * touched. Each value goes through the same checks as reading it (a number snaps to its format, an unknown enum reads
 * as its default); `normalize` lets the owning module check a JSON value (the alert settings) before it is written.
 */
class SettingsTransfer(
    private val stores: PreferenceStores,
    private val appVersion: String,
    /** `store:key` → its accepted form, or null to refuse it (e.g. the alert settings through their codec). */
    normalize: Map<String, (String) -> String?> = emptyMap(),
) {
    /** [normalize] and what no caller may leave out. */
    private val checks = CarSettings.FROM_FILE + normalize

    /** One stored key of a carried setting. */
    internal data class Entry(val id: String, val type: String, val store: String, val key: String)

    /** Writes the file's text. */
    suspend fun export(): String {
        val stored =
            entries().groupBy { it.store }.toSortedMap().mapValues { (store, list) ->
                val prefs =
                    stores
                        .store(store)
                        .data
                        .first()
                        .asMap()
                        .mapKeys { it.key.name }
                list.mapNotNull { e -> prefs[e.key]?.let { e.key to it } }
            }
        val root =
            buildJsonObject {
                put("kind", KIND)
                put("v", VERSION)
                put("app", appVersion)
                putJsonObject("settings") {
                    for ((store, values) in stored) {
                        if (values.isEmpty()) continue
                        putJsonObject(store) { for ((key, v) in values) put(key, toJson(v)) }
                    }
                }
            }
        return pretty.encodeToString(JsonObject.serializer(), root)
    }

    /**
     * Applies a file from [export]: each setting it has replaces the current one; settings it doesn't have keep
     * their values. A new alert settings value also clears "thresholds confirmed" so the review is asked again.
     */
    suspend fun import(text: String): ImportResult {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return ImportResult.NotSettings
        if ((root["kind"] as? JsonPrimitive)?.content != KIND) return ImportResult.NotSettings
        val settings = runCatching { root["settings"]?.jsonObject }.getOrNull() ?: return ImportResult.Done(0)
        var count = 0
        var alertsChanged = false
        for ((store, list) in entries().groupBy { it.store }) {
            val values = runCatching { settings[store]?.jsonObject }.getOrNull() ?: continue
            stores.store(store).updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    for (e in list) {
                        val value = values[e.key] ?: continue
                        if (write(this, e, value)) {
                            count++
                            if (e.store == ALERTS_STORE && e.key == ALERTS_KEY) alertsChanged = true
                        }
                    }
                }
            }
        }
        if (alertsChanged) clearConfirmation()
        // what this phone keeps of its own ([KEPT]) isn't missed: an older version put some of it in the file
        val inFile = settings.flatMap { (store, v) -> (v as? JsonObject)?.keys.orEmpty().map { "$store:$it" } }
        return ImportResult.Done(count, alertsChanged, unused = inFile.count { it !in keptKeys } - count)
    }

    /** Every carried setting back to its default (its key is removed, so a later default change applies). */
    suspend fun reset() {
        for ((store, list) in entries().groupBy { it.store }) {
            stores.store(store).updateData { prefs ->
                prefs.toMutablePreferences().apply { list.forEach { e -> asMap().keys.filter { it.name == e.key }.forEach { remove(it) } } }
            }
        }
        clearConfirmation()
    }

    private fun write(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        e: Entry,
        value: JsonElement,
    ): Boolean {
        when (e.type) {
            "number" -> {
                val d = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return false
                if (!d.isFinite()) return false
                val format =
                    SettingsSpec.SETTINGS
                        .first { it.id == e.id }
                        .number
                        ?.let(SettingsSpec.NUMBERS::get)
                prefs[doublePreferencesKey(e.key)] = format?.coerce(d) ?: d
            }

            "bool" -> {
                val b = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return false
                prefs[booleanPreferencesKey(e.key)] = b
            }

            else -> {
                val raw = if (value is JsonPrimitive && value.isString) value.content else value.toString()
                val accepted = checks["${e.store}:${e.key}"]?.let { check -> check(raw) ?: return false } ?: raw
                prefs[stringPreferencesKey(e.key)] = accepted
            }
        }
        return true
    }

    private suspend fun clearConfirmation() {
        val (store, key) = storeKey(CONFIRMED_ID) ?: return
        stores.store(store).updateData { prefs ->
            prefs.toMutablePreferences().apply { asMap().keys.filter { it.name == key }.forEach { remove(it) } }
        }
    }

    private fun toJson(v: Any): JsonElement =
        when (v) {
            is Boolean -> {
                JsonPrimitive(v)
            }

            is Number -> {
                JsonPrimitive(v)
            }

            is String -> {
                // a JSON value (the alert settings) stays readable in the file
                v
                    .takeIf { it.startsWith("{") || it.startsWith("[") }
                    ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } ?: JsonPrimitive(v)
            }

            else -> {
                JsonPrimitive(v.toString())
            }
        }

    companion object {
        const val KIND = "sukrara-settings"
        const val VERSION = 1
        const val MIME = "application/json"

        private const val ALERTS_STORE = "alerts"
        private const val ALERTS_KEY = "alerts"
        private const val CONFIRMED_ID = "alerts.thresholdsConfirmedAt"

        /** Android settings the file doesn't carry and reset doesn't touch, with why. */
        val KEPT: Map<String, String> =
            mapOf(
                "source.person" to "whose glucose this phone shows: changed only in Settings › Source, where it says what it deletes",
                "source.pump" to "which pump this phone reads: chosen in Settings › Source, where it is connected",
                "source.pumpWhose" to "whose pump it is, said on this phone for the person it shows: asked again on another",
                "source.kind" to "where glucose comes from: changed only in Settings › Source, switching it would drop the sensor",
                "source.nightscoutUrl" to "the Nightscout source's site: set with its token in setup's Connect step",
                "source.nightscoutTreatments" to "goes with the Nightscout source's site: set on Settings › Source",
                "source.libreLinkUpPatient" to "whose glucose the LibreLinkUp account brings: picked in setup's Connect step",
                "source.dexcomShareAccount" to "whose glucose the Dexcom Share account brings: set with its sign-in",
                "source.careLinkCountry" to "the MiniMed source's CareLink region: set with its sign-in",
                "source.careLinkPatient" to "whose glucose the CareLink account brings: picked after its sign-in",
                "source.careLinkOnly" to "which MiniMed row the person picked: changed only in Settings › Source",
                "source.careLinkTreatments" to "goes with the MiniMed source's CareLink sign-in: set on Settings › Source",
                "source.libreLinkUpWear" to "kept with the source in its own file: its sensors' length, set on Settings › Sensor",
                "source.miniMedWear" to "kept with the source in its own file: its sensors' length, set on Settings › Sensor",
                "source.dexcomWear" to "kept with the source in its own file: its sensors' length, set on Settings › Sensor",
                "source.nightscoutWear" to "kept with the source in its own file: its sensors' length, set on Settings › Sensor",
                "source.jugglucoWear" to "kept with the source in its own file: its sensors' length, set on Settings › Sensor",
                "source.sensorLook" to "kept with the source in its own file: which sensor it is, chosen on Settings › Sensor",
                "alerts.unlockedSound" to "what a test on this phone did: another phone's sound has to be tested there",
                "alerts.quietHidden" to "which of this phone's quiet alert channels the person knows of: another phone warns of its own",
                "voice.hears" to "who may hear the person: said yes to on each phone, which has its own recognisers",
                CONFIRMED_ID to "a record of the person's review, not an option (cleared when the alert settings change)",
                "sharing.nostr" to "who receives the data: changed only on the Sharing page, with the followers in view",
                "sharing.bleFollowers" to "who receives the data: changed only on the Sharing page, with the followers in view",
                "apps.xdrip" to "a connection to another app: set up on its page",
                "apps.pebble" to "a connection to another app: set up on its page",
                "apps.pebble.app" to "which Pebble app this phone has",
                "apps.nightscout" to "a connection to another app: set up on its page",
                "apps.nightscoutLan" to "opens the phone to the home network: set up on its page",
                "apps.libreview" to "an account (the clinic's copy): set up on its page",
                "apps.tidepool" to "an account: set up on its page",
                "apps.nightscoutUpload" to "an account: set up on its page",
                "apps.broadcasts" to "which apps on this phone may read glucose: chosen per app",
                "sensorCalendar.on" to "needs this phone's calendar permission and calendar",
                "sensorCalendar.calendarId" to "a calendar of this phone",
                "healthConnect.on" to "needs this phone's Health Connect permissions",
                "widget.overrides" to "per widget placed on this phone's home screen",
                "apps.garmin.watch" to "per watch paired with this phone in Garmin Connect",
                "pens.pen" to "the pens this phone has read",
            )

        /** [KEPT]'s stored keys, `store:key`. */
        private val keptKeys: Set<String> by lazy {
            SettingsSpec.SETTINGS
                .filter { it.android.isNotEmpty() && it.id in KEPT }
                .flatMap { info ->
                    val (store, keys) = info.android.split(":", limit = 2)
                    keys.split(',').map { "$store:$it" }
                }.toSet()
        }

        /** The stored keys the file carries (one per key of a per-place setting; settings sharing a key once). */
        internal fun entries(): List<Entry> =
            SettingsSpec.SETTINGS
                // secrets (store `secure`) never leave the phone in a settings file
                .filter { it.android.isNotEmpty() && it.id !in KEPT && it.type != "state" && it.type != "secret" }
                .flatMap { info ->
                    val (store, keys) = info.android.split(":", limit = 2)
                    keys.split(',').map { Entry(info.id, info.type, store, it) }
                }.groupBy { it.store to it.key }
                // several settings in one key (the alert settings) are one JSON value
                .map { (_, same) -> same.singleOrNull() ?: same.first().copy(type = "json") }

        private fun storeKey(id: String): Pair<String, String>? =
            SettingsSpec.SETTINGS
                .firstOrNull { it.id == id }
                ?.android
                ?.split(":", limit = 2)
                ?.takeIf { it.size == 2 }
                ?.let { it[0] to it[1] }

        private val pretty = Json { prettyPrint = true }
    }
}
