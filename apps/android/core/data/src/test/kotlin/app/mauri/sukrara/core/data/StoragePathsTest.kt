// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Duration

/**
 * Where an installed phone has its files: the paths and the storage area written out here, never taken from the code. A store
 * that moves is a phone that starts empty after an update (nothing is migrated), so this fails first. One of each kind;
 * `:app`'s StoredFilesTest has every one by name.
 */
@RunWith(RobolectricTestRunner::class)
class StoragePathsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()

    /** `/data/user/0/<app>`: credential-encrypted, readable from the first unlock on. */
    private val credential = context.dataDir

    /** `/data/user_de/0/<app>`: device-protected, readable before it. */
    private val device = context.createDeviceProtectedStorageContext().dataDir
    private var unlocked = true

    /** Made in each test, once [unlocked] says what the phone is at the start: the module looks at it when it is made. */
    private val data by lazy {
        DataModule(context, "test", DefaultDispatchers, clock, secretBox = SoftwareSecretBox(), userUnlocked = { unlocked })
    }

    @After
    fun close() {
        unlocked = true
        data.database.close()
        data.pumpDatabase.close()
    }

    /** Which of [paths] are there, and in which area. */
    private fun places(paths: Collection<String>): Map<String, String> =
        paths.associateWith { path ->
            listOfNotNull(
                "device".takeIf { File(device, path).exists() },
                "credential".takeIf { File(credential, path).exists() },
            ).joinToString(" and ").ifEmpty { "nowhere" }
        }

    @Test
    fun `each kind of store is written where an installed phone has it, from a start before the unlock`() =
        runBlocking {
            assertNotEquals(credential.canonicalPath, device.canonicalPath)
            unlocked = false
            assertFalse("a start before the first unlock", data.unlocked.value)
            data.hubReadings().upsert(listOf(Reading(clock.now() - Duration.ofMinutes(1), 100, null, SourceId.Libre3)))
            val locked =
                mapOf(
                    "files/recent-readings.json" to "device",
                    "files/locked-readings.csv" to "device",
                    "databases/sukrara.db" to "nowhere",
                    "databases/pump.db" to "nowhere",
                )
            assertEquals(locked, places(locked.keys))

            unlocked = true
            data.unlock()
            data.ready()
            data.settings.set(SchemaSettings.text("alerts.on", default = ""), "{}")
            data.settings.set(SchemaSettings.bool("healthConnect.on", default = false), true)
            data.secureStore.write(SecretName.SENSOR, byteArrayOf(1))
            data.secureStore.write(SecretName.IDENTITY_OWNER, byteArrayOf(2))
            data.typedStore("alert_state", Int.serializer(), 0, 0).update { 1 }
            data.typedStore("setup", Int.serializer(), 0, 0).update { 1 }
            data.diagLog.log("test", "a line")
            data.diagLog.snapshot()
            val all =
                mapOf(
                    "files/recent-readings.json" to "device",
                    "files/locked-readings.csv" to "nowhere",
                    "datastore/alerts.preferences_pb" to "device",
                    "files/secure/sensor.bin" to "device",
                    "files/state/alert_state.json" to "device",
                    "databases/sukrara.db" to "credential",
                    "databases/pump.db" to "credential",
                    "datastore/integrations.preferences_pb" to "credential",
                    "files/secure/identity.owner.bin" to "credential",
                    "files/state/setup.json" to "credential",
                    "files/diag/activity.log" to "credential",
                )
            assertEquals(all, places(all.keys))
        }

    @Test
    fun `damaged files an earlier run kept are found in both areas and beside the databases`() =
        runBlocking {
            val kept =
                mapOf(
                    File(device, "files/state/source.json.corrupt-1") to (StoreKind.File to "source.json"),
                    File(device, "files/secure/sensor.bin.corrupt-1") to (StoreKind.Secret to "sensor"),
                    File(device, "datastore/alerts.preferences_pb.corrupt-1") to (StoreKind.Settings to "alerts"),
                    File(credential, "files/state/setup.json.corrupt-1") to (StoreKind.File to "setup.json"),
                    File(credential, "files/secure/identity.owner.bin.corrupt-1") to (StoreKind.Secret to "identity.owner"),
                    File(credential, "datastore/sharing.preferences_pb.corrupt-1") to (StoreKind.Settings to "sharing"),
                    File(credential, "databases/sukrara.db.corrupt-1") to (StoreKind.Database to "sukrara.db"),
                    File(credential, "databases/pump.db.corrupt-1") to (StoreKind.Database to "pump.db"),
                ).mapKeys { it.key.canonicalPath }
            for (path in kept.keys) {
                File(path).parentFile!!.mkdirs()
                File(path).writeText("x")
            }

            data.ready()

            assertEquals(
                kept,
                data.corruption.files.value
                    .associate { it.quarantinedTo!!.canonicalPath to (it.kind to it.store) },
            )
        }
}
