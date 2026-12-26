// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.RoomPumpStore
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * `pump.db` beside the main database (docs/54 "A3: a database of its own"): its own version with the main one's
 * policy (only the current schema exported, another version put aside and a new one begun), a fresh install starts
 * clean, the main database never changes for it, and the DAO keeps every field of a status and a bolus's details.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()
    private val schemas = File("schemas/${PumpDatabase::class.java.canonicalName}")
    private val now = 1_797_249_600L
    private val info =
        PumpSourceInfo(
            "minimed",
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(false, true, true, false, true, true),
            PumpRank.PhoneApp,
            300,
            60,
            bolusWindowMin = 60,
        )

    private fun data() = DataModule(context, "0.12.0-test", DefaultDispatchers, clock, secretBox = SoftwareSecretBox())

    private fun current(): Int {
        val db = Room.inMemoryDatabaseBuilder(context, PumpDatabase::class.java).allowMainThreadQueries().build()
        return db.openHelper.writableDatabase.version
            .also { db.close() }
    }

    @Test fun `only the current version has its schema exported`() {
        val exported = schemas.listFiles().orEmpty().mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }
        assertEquals("schemas/ in ${schemas.absoluteFile}", listOf(current()), exported)
    }

    @Test fun `a fresh install starts clean, in a file of its own`() =
        runTest {
            context.deleteDatabase(PumpDatabase.FILE)
            context.deleteDatabase(SukraraDatabase.FILE)
            val data = data()
            try {
                assertEquals(emptyList<PumpSourceInfo>(), data.pumpStore.attached())
                assertNull(data.pumpStore.rows("minimed"))
                data.pumpStore.store(info, PumpUpdate(PumpStatus(now)))
                assertTrue(context.getDatabasePath(PumpDatabase.FILE).isFile)
                assertFalse(
                    "no pump table in the main database",
                    data.database.openHelper.writableDatabase
                        .query("SELECT name FROM sqlite_master WHERE name LIKE 'pump%' OR name IN ('iob', 'auto_dose', 'delivery', 'mode')")
                        .use { it.moveToNext() },
                )
            } finally {
                data.pumpDatabase.close()
                data.database.close()
            }
        }

    @Test fun `another version is put aside and a new pump database begins, and the history stays`() =
        runTest {
            context.deleteDatabase(SukraraDatabase.FILE)
            data().let { d ->
                d.readings.upsert(listOf(Reading(clock.now(), 120, null, SourceId.Libre3)))
                d.database.close()
            }
            context.deleteDatabase(PumpDatabase.FILE)
            val file = context.getDatabasePath(PumpDatabase.FILE)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("CREATE TABLE pump_status (source TEXT PRIMARY KEY)")
                db.execSQL("INSERT INTO pump_status VALUES ('minimed')")
                db.version = current() + 1
            }
            val data = data()
            try {
                assertEquals(current(), data.pumpDatabase.openHelper.writableDatabase.version)
                assertNull(data.pumpStore.rows("minimed"))
                assertEquals(
                    PumpDatabase.FILE,
                    data.corruption.files.value
                        .single { it.quarantinedTo?.exists() == true }
                        .store,
                )
                assertEquals(
                    120,
                    data.readings
                        .latest()
                        .first()
                        ?.mgdl,
                )
                assertFalse("the main database isn't offered again", data.databaseReplaced.value)
            } finally {
                data.pumpDatabase.close()
                data.database.close()
            }
        }

    @Test fun `every field round-trips`() =
        runTest {
            val db = Room.inMemoryDatabaseBuilder(context, PumpDatabase::class.java).allowMainThreadQueries().build()
            try {
                val store = RoomPumpStore(db.pump())
                val status =
                    PumpStatus(
                        t = now,
                        model = "minimed_780g",
                        algorithm = PumpAlgorithm.Pump,
                        automation = PumpAutomation(Automation.Limited, "Safe Basal", now - 600, now - 60),
                        delivery = PumpDeliveryNow(DeliveryKind.Suspended, SuspendWhy.Low, null, now + 600, now - 30),
                        iob = PumpIob(2.35, IobCounts.Bolus, now - 20),
                        insulin = PumpInsulin(null, 50.0, now - 10),
                        battery = PumpBattery(80.0, true, now - 5),
                        controller = PumpBattery(40.0, false, now - 4),
                        bolus = PumpBolus(BolusPhase.Extended, 1.0, 3.0, 2.0, 120, true, now + 3600, BolusEnd.Alarm, now - 3),
                        uncertain = true,
                        alarm = PumpAlarm(AlarmKind.Other, "BG_REQUIRED", now - 2, now - 1),
                    )
                val u =
                    PumpUpdate(
                        status = status,
                        intervals =
                            listOf(
                                DeliveryInterval(DeliveryKind.Temp, now - 900, now - 300, now - 200, null, null, null, SuspendWhy.Person),
                            ),
                        modes =
                            listOf(
                                PumpMode("m", ModeKind.More, "Boost", 100.0, 135.0, now - 600, now + 600, null, ModeBy.Automation),
                            ),
                        parts = listOf(PumpPart(PartKind.Site, SiteLook.Pod, "dash", 3, now - 86400, PartBy.Pump)),
                        maxBasal = 3.5,
                        boluses =
                            listOf(
                                PumpBolusDetail("r", now - 600, "t1", 1.0, 4.0, 1.0, 30, BolusEnd.Completed),
                                PumpBolusDetail("u", now - 300, programmed = 1.5, unconfirmed = true),
                            ),
                    )
                store.store(info, u)
                store.attach(info)
                assertEquals(listOf(info), store.attached())
                assertEquals(u.copy(iob = emptyList()), store.rows("minimed"))
                assertEquals(u, store.replay("minimed", now)!!.copy(iob = emptyList()))
            } finally {
                db.close()
            }
        }
}
