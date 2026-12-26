// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.LockedStorageException
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.schemaStores
import app.mauri.sukrara.core.data.support.ReportFiles
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.pebble.PebblePhoneApp
import app.mauri.sukrara.integrations.pebble.PebblePlugin
import app.mauri.sukrara.monitor.lockedboot.LockedBootPlan
import app.mauri.sukrara.monitor.lockedboot.LockedBootStore
import app.mauri.sukrara.settings.SettingInfo
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.SortedSet

/**
 * Every file the app keeps, by name, and whether it can be read before the first unlock after a restart. The names are
 * written out here and compared with what the code has: the typed state every module asks [DataModule] for, the schema's
 * settings stores, [SecretName.ALL], what the module writes by itself, and every place that asks Android for a folder. So a
 * store that is renamed, changes area or is new fails until it is written here.
 *
 * A renamed or moved store is a phone that starts without it after an update (nothing is migrated). One the monitoring needs
 * before the unlock and that is only readable after it is a night without alerts (docs/30-direct-boot.md).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StoredFilesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()

    /** A restarted phone nobody has unlocked yet. */
    private var unlocked = false
    private val data = DataModule(context, "test", DefaultDispatchers, clock, secretBox = OpenBox, userUnlocked = { unlocked })

    private val credential get() = filesIn(context.dataDir)
    private val device get() = filesIn(context.createDeviceProtectedStorageContext().dataDir)

    @Test
    fun `every settings file, secret and state file is listed, in its area`() =
        runBlocking {
            val stores = settingsFiles() + secretFiles() + stateFiles()
            val early = stores.filterValues { it.worksNow() }.keys
            assertEquals("readable before the first unlock", BEFORE_THE_UNLOCK.stores(), early.toSortedSet())
            assertEquals("written before the first unlock", BEFORE_THE_UNLOCK.stores(), device)
            assertEquals("nothing where only the unlock opens", sortedSetOf<String>(), credential)

            unlocked = true
            stores.filterKeys { it !in early }.values.forEach { it() }
            assertEquals("readable from the first unlock on", AFTER_THE_UNLOCK.stores(), credential)
            assertEquals("no store in both areas", BEFORE_THE_UNLOCK.stores(), device)
        }

    /** The real store refuses a name it doesn't know, which the tests' own takes: then no watch can log, and the plugin never connects. */
    @Test
    fun `the watches' key and the Pebble plugin's are kept`() =
        runBlocking {
            unlocked = true
            val key = WatchKey(data.secureStore).get()
            assertNotNull("the key a watch signs with", key)
            assertArrayEquals("the same after a restart", key, WatchKey(data.secureStore).get())
            val plugin = PebblePlugin(data.settings, { emptyFlow() }, data.secureStore, clock, Dispatchers.IO, port = 0)
            val its = "0123456789abcdef".repeat(2)
            assertTrue(plugin.ask("https://sukrara.mauri.app/pebble/connect/#$its", PebblePhoneApp.Pebble.pkg))
            plugin.answer(its, allow = true)
            assertTrue("allowed", plugin.state.value.connected)
            assertEquals(its, data.secureStore.read(PebblePlugin.SECRET)?.decodeToString())
        }

    @Test
    fun `every other file is listed, in its area`() =
        runBlocking {
            data.hubReadings().upsert(listOf(Reading(clock.now() - Duration.ofMinutes(1), 100, null, SourceId.Libre3)))
            LockedBootStore.of(context).write(LockedBootPlan(monitoring = true))
            CrashRecord.dir(context).keepSomething()
            data.diagLog.log("test", "a line")
            data.diagLog.snapshot()
            assertEquals("before the first unlock", BEFORE_THE_UNLOCK.others(), device.others())
            assertEquals("nothing where only the unlock opens", sortedSetOf<String>(), credential)

            unlocked = true
            data.unlock()
            data.ready()
            data.diagLog.log("test", "a line")
            data.diagLog.snapshot()
            ReportFiles(context).sending.keepSomething()
            assertEquals("from the first unlock on", AFTER_THE_UNLOCK.others(), credential)
            // the readings of a locked phone are in the history now
            assertEquals("still there", (BEFORE_THE_UNLOCK - "files/locked-readings.csv").others(), device.others())
        }

    @Test
    fun `every place that asks for a folder is listed`() {
        val found =
            code().flatMap { (file, lines) ->
                FOLDER
                    .findAll(lines.joinToString("\n"))
                    .groupingBy { it.value }
                    .eachCount()
                    .map { (what, n) -> "${file.nameWithoutExtension} $what $n" }
            }
        assertEquals("a new file belongs in this test's lists", FOLDERS_ASKED_FOR.toSortedSet().lines(), found.toSortedSet().lines())
    }

    /** What writes each settings store: a setting of it, whichever comes first in the schema. */
    private fun settingsFiles(): Map<String, suspend () -> Unit> {
        val written =
            (schemaStores() - NEVER_A_FILE).associateWith { store ->
                requireNotNull(settingOf(store)) { "nothing can write the settings store $store" }
            }
        assertEquals("never written", emptyList<String>(), NEVER_A_FILE.filter { it !in schemaStores() || settingOf(it) != null })
        return written.map { (store, info) -> "datastore/$store.preferences_pb" to suspend { write(info) } }.toMap()
    }

    /** A setting with a key of its own in [store]; those of several keys can't be written as settings. */
    private fun settingOf(store: String): SettingInfo? =
        SettingsSpec.SETTINGS.firstOrNull { it.android.startsWith("$store:") && ',' !in it.android }

    private suspend fun write(info: SettingInfo) {
        when (info.type.takeIf { info.path == null }) {
            "bool" -> data.settings.set(SchemaSettings.bool(info.id, default = false), true)
            "number" -> SchemaSettings.number(info.id).let { data.settings.set(it, it.default) }
            else -> data.settings.set(SchemaSettings.text(info.id, default = ""), "x")
        }
    }

    private fun secretFiles(): Map<String, suspend () -> Unit> =
        SecretName.ALL.associate { name -> "files/secure/$name.bin" to suspend { data.secureStore.write(name, byteArrayOf(1)) } }

    private fun stateFiles(): Map<String, suspend () -> Unit> =
        stateNames().associate { name ->
            val store = data.typedStore(name, Int.serializer(), 0, 0)
            "files/state/$name.json" to suspend { store.update { it + 1 } }
        }

    /** The name in every `typedStore("…")` of the app's code; anything else done with it can't be read here, so it fails. */
    private fun stateNames(): Set<String> =
        code()
            .flatMap { (file, lines) ->
                val text = lines.joinToString("\n")
                Regex("""(?<!fun <T> )\btypedStore\b""").findAll(text).map {
                    val name = Regex("""\s*\(\s*"([^"$]+)"""").matchAt(text, it.range.last + 1)
                    requireNotNull(name) { "${file.name}: typedStore without its name written there" }.groupValues[1]
                }
            }.toSet()

    /** The app's own code without its comments: every module's and flavor's, but nothing of the debug build or the tests. */
    private fun code(): List<Pair<File, List<String>>> {
        val root = File(System.getProperty("user.dir")).parentFile!!
        val found =
            root
                .walkTopDown()
                .onEnter { dir ->
                    dir.name !in setOf("build", "build-logic", ".gradle") &&
                        !(dir.parentFile.name == "src" && Regex("debug|test.*|androidTest").matches(dir.name))
                }.filter { it.extension == "kt" }
                .map { f -> f to f.readLines().filterNot { l -> COMMENT.any { l.trimStart().startsWith(it) } } }
                .toList()
        check(found.any { it.first.name == "AppGraph.kt" } && found.any { it.first.name == "DataModule.kt" }) { "no code in $root" }
        return found
    }

    private suspend fun (suspend () -> Unit).worksNow(): Boolean =
        try {
            this()
            true
        } catch (_: LockedStorageException) {
            false
        }

    private fun File.keepSomething() {
        mkdirs()
        resolve("something").writeText("x")
    }

    /** The files under [dir]; a folder whose files have names of their own (`files/diag/`) is one entry. */
    private fun filesIn(dir: File): SortedSet<String> =
        dir
            .walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(dir).invariantSeparatorsPath }
            // SQLite's and Room's own beside a database
            .filterNot { f -> listOf("-wal", "-shm", "-journal", ".lck").any(f::endsWith) }
            .map { f -> if (STORES.any(f::startsWith)) f else f.split('/').let { if (it.size > 2) "${it[0]}/${it[1]}/" else f } }
            .toSortedSet()

    private fun Set<String>.stores() = filter { f -> STORES.any(f::startsWith) }.toSortedSet()

    private fun Set<String>.others() = filterNot { f -> STORES.any(f::startsWith) }.toSortedSet()

    private fun Set<String>.lines() = joinToString("\n")

    /** The Keystore isn't there in a test, and what a secret's file has inside doesn't matter here. */
    private object OpenBox : SecretBox {
        override fun seal(
            alias: String,
            plaintext: ByteArray,
            aad: ByteArray,
        ) = plaintext

        override fun open(
            alias: String,
            sealed: ByteArray,
            aad: ByteArray,
        ) = sealed
    }

    private companion object {
        val STORES = listOf("datastore/", "files/secure/", "files/state/")

        /** The schema's settings stores that never become a file: the state files `watches` and `widgets` hold them. */
        val NEVER_A_FILE = setOf("watches", "widgets")

        /** Device-protected storage: what the wearer's phone reads its sensor and rings with before anybody unlocks it. */
        val BEFORE_THE_UNLOCK =
            setOf(
                "datastore/alerts.preferences_pb",
                "datastore/graph.preferences_pb",
                "datastore/sensor.preferences_pb",
                "datastore/settings.preferences_pb",
                "datastore/statusbar.preferences_pb",
                "files/secure/sensor.bin",
                "files/state/alert_state.json",
                "files/state/earlier-clock.json",
                "files/state/monitor-record.json",
                "files/state/sensor_end.json",
                "files/state/source-backup.json",
                "files/state/source.json",
                "files/crash/",
                "files/locked-boot.json",
                "files/locked-readings.csv",
                "files/recent-readings.json",
            )

        /** Credential-encrypted storage. */
        val AFTER_THE_UNLOCK =
            setOf(
                "datastore/car.preferences_pb",
                "datastore/integrations.preferences_pb",
                "datastore/lock.preferences_pb",
                "datastore/pens.preferences_pb",
                "datastore/sharing.preferences_pb",
                "files/secure/careLinkSource.bin",
                "files/secure/dexcomShareSource.bin",
                "files/secure/easyViewPump.bin",
                "files/secure/garmin-watch-key.bin",
                "files/secure/identity.follower.bin",
                "files/secure/identity.owner.bin",
                "files/secure/juggluco.bin",
                "files/secure/libreLinkUpSource.bin",
                "files/secure/libreview.bin",
                "files/secure/libreview-account.bin",
                "files/secure/libreview-librelink.bin",
                "files/secure/nightscout.bin",
                "files/secure/nightscout-api.bin",
                "files/secure/nightscout-api-lan.bin",
                "files/secure/nightscoutSource.bin",
                "files/secure/pebble.plugin.bin",
                "files/secure/tidepool.bin",
                "files/secure/tidepool-email.bin",
                "files/state/broadcasts.json",
                "files/state/car.json",
                "files/state/carelink-import.json",
                "files/state/carelink-source.json",
                "files/state/dexcomshare-source.json",
                "files/state/follower_leaves.json",
                "files/state/health-connect.json",
                "files/state/history.json",
                "files/state/history-import-last.json",
                "files/state/home-banners.json",
                "files/state/juggluco-history.json",
                "files/state/juggluco-sensors.json",
                "files/state/librelinkup-source.json",
                "files/state/libreview-unsent.json",
                "files/state/libreview-upload.json",
                "files/state/medtrum-pump.json",
                "files/state/minimed-source.json",
                "files/state/move-back.json",
                "files/state/nightscout-lan.json",
                "files/state/nightscout-source.json",
                "files/state/nightscout-upload.json",
                "files/state/omnipod5.json",
                "files/state/pebble.json",
                "files/state/pen-hints.json",
                "files/state/receiver-ids.json",
                "files/state/sensor-calendar.json",
                "files/state/set_care.json",
                "files/state/setup.json",
                "files/state/tidepool-upload.json",
                "files/state/treatment-draft.json",
                "files/state/update.json",
                "files/state/watches.json",
                "files/state/wearer_settings.json",
                "files/state/widgets.json",
                "databases/pump.db",
                "databases/sukrara.db",
                "files/diag/",
                "files/support/",
            )

        val COMMENT = listOf("//", "*", "/*", "import ")

        /** What gives code a folder, a database or a file of its own. */
        val FOLDER =
            Regex(
                """\b(filesDir(?!\()|cacheDir|codeCacheDir|externalCacheDir|getExternalFilesDir|noBackupFilesDir|dataDir|""" +
                    """getDir(?=\()|""" +
                    """openFileOutput|getSharedPreferences|getDatabasePath|databaseBuilder|openOrCreateDatabase|SQLiteOpenHelper|""" +
                    """preferencesDataStore|preferencesDataStoreFile|dataStoreFile|PreferenceDataStoreFactory|DataStoreFactory|""" +
                    """fileStore|createDeviceProtectedStorageContext|deviceFiles|credentialFiles|AndroidStorage)\b""",
            )

        /** Source file, what it asks for, how many times. What they keep is in the lists above, but for what is said here. */
        val FOLDERS_ASKED_FOR =
            setOf(
                "AndroidStorage AndroidStorage 2",
                "AndroidStorage createDeviceProtectedStorageContext 1",
                "AndroidStorage databaseBuilder 1",
                "AndroidStorage deviceFiles 1",
                "AndroidStorage filesDir 2",
                "AndroidStorage getDatabasePath 1",
                "CrashRecord createDeviceProtectedStorageContext 1",
                "CrashRecord filesDir 1",
                "DataModule credentialFiles 4",
                "DataModule deviceFiles 6",
                "DataModule fileStore 1", // nothing uses it
                "DataStoreSettingsRepository PreferenceDataStoreFactory 1",
                "ExportPage cacheDir 1", // what is being shared
                "HelpViewModel filesDir 1", // how much room there is
                "HistorySpool cacheDir 1", // files being imported
                "LibreViewDownloadActivity cacheDir 2", // the download being imported
                "LockedBootStore createDeviceProtectedStorageContext 1",
                "LockedBootStore filesDir 1",
                "MiniMedVocabularyLoader cacheDir 1", // words read from the MiniMed app, read again when missing
                "RecentActivity filesDir 1", // reads files/diag/
                "ReportFiles filesDir 1",
                "StoragePlace deviceFiles 1",
                "TypedStore DataStoreFactory 1",
                "UpdateModule noBackupFilesDir 1", // no_backup/update/: the APK being installed, after the unlock
                "WidgetProbe cacheDir 1", // a widget's picture, measured and dropped
                "WidgetsModule filesDir 1", // deletes Glance's own damaged list
            )
    }
}
