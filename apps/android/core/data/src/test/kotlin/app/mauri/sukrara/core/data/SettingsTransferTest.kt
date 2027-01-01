// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.data.settings.DataStoreSettingsRepository
import app.mauri.sukrara.core.data.settings.ImportResult
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.PreferenceStores
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.SettingsTransfer
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsTransferTest {
    @get:Rule val tmp = TemporaryFolder()

    private val graphHours = SchemaSettings.number("graph.hours")
    private val side = SchemaSettings.bool("graph.side", default = true)
    private val nostr = SchemaSettings.bool("sharing.nostr", default = true)
    private val calendar = SchemaSettings.text("sensorCalendar.calendarId", default = "")
    private val alerts = SchemaSettings.text("alerts.on", default = "")
    private val confirmed = SchemaSettings.text("alerts.thresholdsConfirmedAt", default = "")

    private class Setup(val repo: DataStoreSettingsRepository, val transfer: SettingsTransfer)

    private fun setup(
        scope: CoroutineScope,
        dir: String = "a",
    ): Setup {
        val stores = PreferenceStores(tmp.newFolder(dir), CorruptionLog(), FakeClock(), scope)
        // the alert settings' codec stands in: only an object with "on" is accepted
        val transfer = SettingsTransfer(stores, "1.2.3", mapOf("alerts:alerts" to { t -> t.takeIf { "\"on\"" in it } }))
        return Setup(DataStoreSettingsRepository(stores), transfer)
    }

    @Test
    fun `every Android setting is carried or kept with a reason`() {
        val ids =
            SettingsSpec.SETTINGS
                .filter { it.android.isNotEmpty() && it.type != "state" }
                .map { it.id }
                .toSet()
        assertTrue(
            "kept ids must exist: ${SettingsTransfer.KEPT.keys - ids}",
            (
                SettingsTransfer.KEPT.keys - ids -
                    "alerts.thresholdsConfirmedAt"
            ).isEmpty(),
        )
        assertTrue(SettingsTransfer.KEPT.values.all { it.isNotBlank() })
    }

    @Test
    fun `what the file carries is decided setting by setting`() {
        val now =
            SettingsTransfer
                .entries()
                .groupBy({ "${it.store} ${kindOf(it.type)}" }, { it.key })
                .map { (group, keys) -> "$group: ${keys.sorted().joinToString(" ")}" }
                .sorted()
        assertEquals(
            "The settings file changed. A new setting: add it to CARRIED, or to SettingsTransfer.KEPT with the reason if it is " +
                "about this phone and not a choice of the person's. A setting renamed or gone: files exported before lose it " +
                "(the import says how many it couldn't use), so say so in the change file.",
            CARRIED.trim().replace(Regex("\\s+"), " "),
            now.joinToString(" "),
        )
    }

    @Test
    fun `every carried setting comes back on another phone with its value and type`() =
        runTest {
            val asIs = mapOf("alerts:alerts" to { t: String -> t })
            val a = PreferenceStores(tmp.newFolder("a"), CorruptionLog(), FakeClock(), backgroundScope)
            val b = PreferenceStores(tmp.newFolder("b"), CorruptionLog(), FakeClock(), backgroundScope)
            val entries = SettingsTransfer.entries()
            for ((store, list) in entries.groupBy { it.store }) {
                a.store(store).updateData { prefs ->
                    prefs.toMutablePreferences().apply {
                        for (e in list) {
                            when (e.type) {
                                "number" -> this[doublePreferencesKey(e.key)] = otherThanDefault(e.id)

                                "bool" -> this[booleanPreferencesKey(e.key)] = true

                                // a text that looks like a number, or that is JSON, is still that text
                                "enum" -> this[stringPreferencesKey(e.key)] = "3"

                                else -> this[stringPreferencesKey(e.key)] = """[{"id":"${e.key}","days":3}]"""
                            }
                        }
                    }
                }
            }
            val result = SettingsTransfer(b, "2", asIs).import(SettingsTransfer(a, "1", asIs).export())
            assertEquals(ImportResult.Done(entries.size, alertsChanged = true), result)
            for (store in entries.map { it.store }.toSet()) {
                assertEquals(
                    store,
                    a
                        .store(store)
                        .data
                        .first()
                        .asMap(),
                    b
                        .store(store)
                        .data
                        .first()
                        .asMap(),
                )
            }
        }

    @Test
    fun `a file of another version says how many settings couldn't be used`() =
        runTest {
            val s = setup(backgroundScope)
            // one of now, one that is gone, a store that is gone, and what an older version said of its own phone
            val file =
                """{"kind":"sukrara-settings","v":1,"settings":{"graph":{"graphHours":6,"gone":true},"old":{"x":1},""" +
                    """"alerts":{"unlockedSound":"heard","quietHidden":"low"}}}"""
            assertEquals(ImportResult.Done(1, unused = 2), s.transfer.import(file))
        }

    @Test
    fun `a sound test and a hidden warning are of one phone`() =
        runTest {
            val heard = SchemaSettings.text("alerts.unlockedSound", default = "unchecked")
            val a = setup(backgroundScope, "a")
            a.repo.set(heard, "heard")
            assertFalse(a.transfer.export().contains("unlockedSound"))
            val b = setup(backgroundScope, "b")
            b.transfer.import("""{"kind":"sukrara-settings","v":1,"settings":{"alerts":{"unlockedSound":"heard"}}}""")
            assertEquals("unchecked", b.repo.flow(heard).first())
        }

    /** The language somebody speaks goes along. That the sound goes to Google is said yes to on each phone: no file brings it. */
    @Test
    fun `a file never says who hears the microphone`() =
        runTest {
            val language = SchemaSettings.text("voice.language", default = "")
            val hears = SchemaSettings.text("voice.hears", default = "")
            val a = setup(backgroundScope, "a")
            a.repo.set(language, "ca")
            a.repo.set(hears, "com.google.android.tts")
            val file = a.transfer.export()
            assertFalse(file.contains("voiceHears") || file.contains("google"))
            val b = setup(backgroundScope, "b")
            assertEquals(ImportResult.Done(1), b.transfer.import(file))
            assertEquals("ca", b.repo.flow(language).first())
            b.transfer.import("""{"kind":"sukrara-settings","v":1,"settings":{"settings":{"voiceHears":"com.google.android.tts"}}}""")
            assertEquals("", b.repo.flow(hears).first())
        }

    @Test
    fun `opting out of automatic set changes survives a transfer and reset restores the default`() =
        runTest {
            val source = setup(backgroundScope)
            val target = setup(backgroundScope, "b")
            assertTrue(source.repo.flow(MySetsSetting.AutoSet).first())
            source.repo.set(MySetsSetting.AutoSet, false)
            assertEquals(ImportResult.Done(1), target.transfer.import(source.transfer.export()))
            assertFalse(target.repo.flow(MySetsSetting.AutoSet).first())
            target.transfer.reset()
            assertTrue(target.repo.flow(MySetsSetting.AutoSet).first())
        }

    /** On Android Auto's older design it cuts the glucose's first digit off, so its page asks first, and a file can't (docs/58). */
    @Test
    fun `compact car display survives transfer and reset restores full area`() =
        runTest {
            val source = setup(backgroundScope)
            val target = setup(backgroundScope, "b")
            source.repo.set(CarSettings.FullArea, false)
            source.repo.set(CarSettings.Large, true)
            source.repo.set(CarSettings.UseHeaderSpace, false)
            assertEquals(ImportResult.Done(3), target.transfer.import(source.transfer.export()))
            assertEquals(CarChoices(fullArea = false, large = true, useHeaderSpace = false), CarSettings.choices(target.repo).first())
            target.transfer.reset()
            assertEquals(CarChoices(fullArea = true), CarSettings.choices(target.repo).first())
        }

    @Test
    fun `a file never turns on the car's Whole cover, nor off the one chosen here`() =
        runTest {
            fun file(size: String) =
                """{"kind":"sukrara-settings","v":1,"settings":{"car":{"carSize":"$size","carLook":"half"}}}"""
            val s = setup(backgroundScope)
            assertEquals(ImportResult.Done(1, unused = 1), s.transfer.import(file("whole")))
            assertEquals(CarChoices(look = "half", size = CoverSize.ANY), CarSettings.choices(s.repo).first())
            s.repo.set(CarSettings.Size, CoverSize.WHOLE.key)
            s.transfer.import(file("whole"))
            assertEquals(CoverSize.WHOLE, CarSettings.choices(s.repo).first().size)
            assertEquals(ImportResult.Done(2), s.transfer.import(file("any")))
            assertEquals(CoverSize.ANY, CarSettings.choices(s.repo).first().size)
        }

    @Test(expected = IllegalArgumentException::class)
    fun `a number or a switch can't be declared as a text`() {
        SchemaSettings.text("graph.side", default = "")
    }

    private fun kindOf(type: String) = if (type == "number" || type == "bool") type else "text"

    private fun otherThanDefault(id: String): Double {
        val info = SettingsSpec.SETTINGS.first { it.id == id }
        val format = SettingsSpec.NUMBERS.getValue(info.number!!)
        return format.presets.firstOrNull { it != format.default } ?: format.max
    }

    @Test
    fun `export then import on another phone carries the options and nothing else`() =
        runTest {
            val a = setup(backgroundScope, "a")
            a.repo.set(graphHours, 6.0)
            a.repo.set(side, false)
            a.repo.set(nostr, false)
            a.repo.set(calendar, "42")
            a.repo.set(alerts, """{"on":true,"v":1}""")
            val file = a.transfer.export()
            assertTrue(file.contains("\"kind\": \"sukrara-settings\""))
            assertFalse("sharing is kept", file.contains("relaySharing"))
            assertFalse("the calendar is kept", file.contains("sensorCalendarId"))

            val b = setup(backgroundScope, "b")
            b.repo.set(confirmed, "2026-10-01")
            val result = b.transfer.import(file)
            assertEquals(ImportResult.Done(3, alertsChanged = true), result)
            assertEquals(6.0, b.repo.flow(graphHours).first(), 0.0)
            assertFalse(b.repo.flow(side).first())
            assertTrue(b.repo.flow(nostr).first())
            assertEquals("", b.repo.flow(calendar).first())
            assertEquals("""{"on":true,"v":1}""", b.repo.flow(alerts).first())
            assertEquals("new alert settings: the threshold review is asked again", "", b.repo.flow(confirmed).first())
        }

    @Test
    fun `invalid values are skipped, numbers snap to their format`() =
        runTest {
            val s = setup(backgroundScope)
            s.repo.set(alerts, """{"on":false}""")
            val file =
                """{"kind":"sukrara-settings","v":1,"settings":{"graph":{"graphHours":500,"side":"yes"},"alerts":{"alerts":{"x":1}}}}"""
            assertEquals(ImportResult.Done(1, unused = 2), s.transfer.import(file))
            assertEquals(48.0, s.repo.flow(graphHours).first(), 0.0)
            assertTrue(s.repo.flow(side).first())
            assertEquals("""{"on":false}""", s.repo.flow(alerts).first())
        }

    @Test
    fun `a file that isn't a settings file changes nothing`() =
        runTest {
            val s = setup(backgroundScope)
            s.repo.set(graphHours, 3.0)
            assertEquals(ImportResult.NotSettings, s.transfer.import("not json"))
            assertEquals(ImportResult.NotSettings, s.transfer.import("""{"kind":"other","settings":{"graph":{"graphHours":6}}}"""))
            assertEquals(3.0, s.repo.flow(graphHours).first(), 0.0)
        }

    @Test
    fun `reset puts the options back and keeps the setup`() =
        runTest {
            val s = setup(backgroundScope)
            s.repo.set(graphHours, 3.0)
            s.repo.set(nostr, false)
            s.repo.set(calendar, "42")
            s.repo.set(confirmed, "2026-10-01")
            s.transfer.reset()
            assertEquals(12.0, s.repo.flow(graphHours).first(), 0.0)
            assertFalse(s.repo.flow(nostr).first())
            assertEquals("42", s.repo.flow(calendar).first())
            assertEquals("", s.repo.flow(confirmed).first())
        }

    private companion object {
        /** What the settings file carries: `store kind: keys`. */
        const val CARRIED =
            """
            alerts bool: separateAlerts
            alerts text: alerts
            car bool: carAxisLabels carFullArea carLarge carOn carOwnCard carScreen carUseHeaderSpace
            car text: carLook carMetrics carSize
            graph bool: battery columnCrown iob lastTreatment pumpAutoSet pumpClockPrompt pumpCorrections pumpLine pumpScaleAuto
                reservoir ringMarks sensorTime setTime side
            graph number: bandExtremelyHigh bandHigh bandLow bandTight bandVeryHigh bandVeryLow colourDays colourExtra
                colourTimes graphHours gridHours lastCarbsHours lastRapidHours placeHoursNotification
                placeHoursWidgets pumpClockApart pumpWindow tipDays tipExtra tipTimes
            graph text: arrowStyle batteryFormat lines marks metricsCount metricsFit metricsSide
                placeBatteryNotification placeBatteryWidgets placeIobWidgets placeMetricsNotification
                placeMetricsWidgets placePumpLineWidgets placeReservoirNotification placeReservoirWidgets
                placeSensorTimeNotification placeSensorTimeWidgets placeSetTimeNotification placeSetTimeWidgets
                pumpBands pumpLineKinds pumpModeNames pumpSetReminders pumpSets pumpShape pumpStatus reservoirFormat
                ringOrder ringRange slots temporaryPlace trend trendSame
            integrations bool: garmin pebbleAlerts pebbleOpens pebbleRepeats pebbleSound pebbleThroughQuiet
            integrations number: libreviewInterval
            lock bool: lockHideNotification lockWidget
            lock number: lockTreatmentTime
            lock text: lockAppearance lockBackground
            pens bool: penNotify
            pens number: penCluster penMatch penMatchShare penMatchUnits penOffer penPending penPrimeBefore
                penPrimeBelow
            pens text: penReading
            sensor number: countdownHours
            sensor text: sensorReminders
            settings bool: updateChecks updateInstall
            settings text: unit voiceLanguage
            sharing number: relayInterval
            sharing text: settingsFrom
            statusbar bool: colorize lockScreen statusHookColor
            statusbar text: barText notifIcon statusHookPosition statusShow useRoot
            """
    }
}
