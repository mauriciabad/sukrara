// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Undated
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ChipFace
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.LiveNotificationContent.Icon
import app.mauri.sukrara.monitor.notify.LiveNotificationContent.Target
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.core.graph.R as GraphR

/** The glucose notification's content (surface notification-text) from the hub state and the card's face rule. */
class LiveNotificationContentTest {
    private val now = Instant.parse("2026-01-15T12:00:00Z")

    private fun state(
        mgdl: Int? = 138,
        ageS: Long = 30,
        rate: Double? = 1.2,
        sensor: SensorState = SensorState.Active(null),
        role: SourceSpec? = SourceSpec.YourSensor,
        started: Boolean = true,
        firing: Set<String> = emptySet(),
    ): GlucoseState {
        val reading = mgdl?.let { Reading(now.minusSeconds(ageS), it, rate, SourceId.Libre3).trended() }
        return GlucoseState.Initial.copy(
            spec = role,
            latest = reading,
            recent = listOfNotNull(reading),
            sensor = sensor,
            alerts = AlertUiState(firingKinds = firing),
            monitoringStartedAt = if (started) now - Duration.ofHours(1) else null,
        )
    }

    /** A fresh value's chip text with all the room it wants. */
    private fun chip(face: ChipFace?): String? = face?.let { BarParts.chip(it.value, it.insulin) }

    /** Chip on and allowed unless said otherwise. */
    private fun content(
        state: GlucoseState,
        prefs: NotificationPrefs = NotificationPrefs(chip = true, promotionAllowed = true),
    ) = LiveNotificationContent.from(state, now, LiveNotification::face, prefs)

    @Test
    fun `chip on and allowed is a Live Update with the arrow icon`() {
        val c = content(state())
        assertEquals(LiveNotificationContent.Layout.LIVE_UPDATE, c.layout)
        assertEquals(Icon.TREND, c.icon)
        assertNull(c.cardKey)
    }

    @Test
    fun `chip off is the colorized card with the number icon and its card key`() {
        val c =
            content(state(), NotificationPrefs(chip = false, promotionAllowed = true, icon = NotificationIcon.ValueTrend, cardKey = "k"))
        assertEquals(LiveNotificationContent.Layout.CARD, c.layout)
        assertNull(c.chip)
        assertEquals(Icon.NUMBER, c.icon)
        assertEquals("138", c.look?.text)
        assertEquals(138, c.mgdl)
        assertEquals("k", c.cardKey)
    }

    @Test
    fun `the root value in the bar makes it the card whatever the choice`() {
        val c = content(state(), NotificationPrefs(chip = true, promotionAllowed = true, rootValue = true, colorize = true))
        assertEquals(LiveNotificationContent.Layout.CARD, c.layout)
        assertNull(c.chip)
        assertTrue(c.colorize)
        assertFalse("the system's colour by default", content(state(), NotificationPrefs(chip = false)).colorize)
    }

    @Test
    fun `chip wanted but Live Updates refused falls back to the card`() {
        val c = content(state(), NotificationPrefs(chip = true, promotionAllowed = false, icon = NotificationIcon.Trend))
        assertEquals(LiveNotificationContent.Layout.CARD, c.layout)
        assertNull(c.chip)
        assertEquals(Icon.TREND, c.icon)
    }

    @Test
    fun `a struck value keeps the number icon struck, from the face`() {
        val c = content(state(ageS = 600), NotificationPrefs(chip = false, icon = NotificationIcon.ValueTrend))
        assertEquals(Icon.NUMBER, c.icon)
        assertTrue(c.look!!.strike)
    }

    @Test
    fun `states without a value are text whatever the settings`() {
        for (prefs in listOf(NotificationPrefs(chip = false), NotificationPrefs(chip = true, promotionAllowed = true))) {
            assertEquals(LiveNotificationContent.Layout.TEXT, content(state(mgdl = null), prefs).layout)
            assertEquals(LiveNotificationContent.Layout.TEXT, content(state(ageS = 6 * 60, sensor = SensorState.Ended), prefs).layout)
            assertEquals(LiveNotificationContent.Layout.TEXT, content(state(ageS = 25 * 60), prefs).layout)
        }
    }

    @Test
    fun `a fresh value shows value and arrow in the title and the chip, no time`() {
        val c = content(state())
        assertEquals(UiText(R.string.monitor_notif_value, listOf("138", "↗")), c.title)
        assertEquals("138", chip(c.chip))
        assertEquals(Icon.TREND, c.icon)
        assertEquals(1.2, c.trendRate!!, 0.0)
        assertNull(c.readingAt)
        assertEquals(false, c.strike)
    }

    @Test
    fun `an out-of-range value says its range in words in the title, never by colour alone`() {
        val low = content(state(mgdl = 62))
        assertEquals(R.string.monitor_notif_value_range, low.title.res)
        assertEquals(UiText(GraphR.string.card_range_low), low.title.args[2])
        assertEquals("the Live Update's title on Android 17", UiText(GraphR.string.card_range_low), low.rangeWords)
        assertEquals(UiText(R.string.monitor_range_in_range), content(state()).rangeWords)
        val high = content(state(mgdl = 200), NotificationPrefs(bands = Bands(high = 210)))
        assertEquals("in the person's ranges", R.string.monitor_notif_value, high.title.res)
        assertEquals("struck: grey, no word", R.string.monitor_notif_value, content(state(mgdl = 62, ageS = 10 * 60)).title.res)
    }

    /** The person's unit: the title's value and unit in mmol/L (contracts/settings/units.json), the chip's value too. */
    @Test
    fun `in mmol per litre the title and the chip write the value in the unit`() {
        val c = content(state(), NotificationPrefs(chip = true, promotionAllowed = true, unit = GlucoseUnit.MMOL))
        // no unit anywhere (the owner, 2026-11-14: obvious), the number in the unit
        assertEquals(UiText(R.string.monitor_notif_value, listOf("7.7", "↗")), c.title)
        assertEquals("7.7", chip(c.chip))
        val lo = content(state(mgdl = 39), NotificationPrefs(unit = GlucoseUnit.MMOL))
        assertEquals("LO", lo.title.args[0])
    }

    @Test
    fun `a late value shows the reading time`() {
        val c = content(state(ageS = 3 * 60))
        assertEquals(now.minusSeconds(180), c.readingAt)
        assertEquals(UiText(R.string.monitor_notif_reading_at, listOf(now.minusSeconds(180))), c.text)
    }

    @Test
    fun `a stale value is struck and the chip shows its time, never a bare number`() {
        val c = content(state(ageS = 10 * 60))
        assertTrue(c.strike)
        assertTrue("its time", c.chip!!.late)
        assertEquals(now.minusSeconds(600).epochSecond, c.chip.at)
        assertEquals(Icon.NO_TREND, c.icon)
    }

    @Test
    fun `from 20 minutes no value but no readings since`() {
        val c = content(state(ageS = 25 * 60))
        assertEquals(R.string.monitor_notif_no_readings_since, c.title.res)
        assertNull(c.chip)
        assertEquals(Icon.NO_READINGS, c.icon)
    }

    @Test
    fun `LO and HI come from the face`() {
        assertEquals("LO", content(state(mgdl = 39)).title.args[0])
        assertEquals("HI", content(state(mgdl = 450)).title.args[0])
    }

    @Test
    fun `before the first reading it says not monitoring with set up sensor`() {
        val c = content(state(mgdl = null, started = false))
        assertEquals(UiText(R.string.monitor_notif_not_monitoring), c.title)
        assertEquals(Target.SensorSetup, c.tap)
        assertEquals(
            R.string.monitor_action_set_up_sensor,
            c.actions
                .single()
                .label.res,
        )
        assertNull(c.chip)
    }

    @Test
    fun `setup not done is not monitoring too`() {
        assertEquals(UiText(R.string.monitor_notif_not_monitoring), content(state(role = null)).title)
    }

    @Test
    fun `the tap opens quick add treatment, whose focus THE kinds' order decides as it opens`() {
        assertEquals(Target.QuickTreatment(), content(state()).tap)
        assertEquals(Target.QuickTreatment(), content(state(firing = setOf("low"))).tap)
        assertTrue("no Open Sukrara: the tap already opens", content(state()).actions.isEmpty())
    }

    @Test
    fun `a sensor past its end shows its value and says under it that it is past its end`() {
        val past = SensorState.PastEnd(now.minusSeconds(540))
        val c = content(state(sensor = past))
        assertEquals(UiText(R.string.monitor_notif_value, listOf("138", "↗")), c.title)
        assertEquals(UiText(R.string.monitor_notif_sensor_past_end_line), c.text)
        assertEquals(listOf(Target.SensorSetup), c.actions.map { it.target })
        assertTrue(content(state(sensor = past, role = SourceSpec.TheirSukrara)).actions.isEmpty())
        // an old reading is struck as any other; it has not ended until 15 min
        assertTrue(content(state(ageS = 6 * 60, sensor = past)).strike)
        assertEquals(R.string.monitor_notif_sensor_ended, content(state(ageS = 16 * 60, sensor = past)).title.res)
    }

    @Test
    fun `a sensor that has just ended shows its last value and says under it that it ended`() {
        val c = content(state(sensor = SensorState.Ended))
        assertEquals(UiText(R.string.monitor_notif_value, listOf("138", "↗")), c.title)
        assertEquals(UiText(R.string.monitor_notif_sensor_ended_line), c.text)
        assertEquals(listOf(Target.SensorSetup), c.actions.map { it.target })
        assertTrue(content(state(sensor = SensorState.Ended, role = SourceSpec.TheirSukrara)).actions.isEmpty())
    }

    /** #369: the notice beside it says *No readings* then, so *Sensor ended* here would contradict it. */
    @Test
    fun `an end that its source doesn't stand behind reads as no readings`() {
        fun unsure(
            ageS: Long,
            sensor: SensorState,
        ) = state(
            ageS = ageS,
            sensor = sensor,
            role = SourceSpec.TheirSukrara,
        ).let { it.copy(alerts = it.alerts.copy(sensorEndSure = false)) }
        for (sensor in listOf(SensorState.Ended, SensorState.PastEnd(now.minusSeconds(540)))) {
            val c = content(unsure(16 * 60, sensor))
            assertEquals(UiText(R.string.monitor_notif_no_readings_since, listOf(now.minusSeconds(16 * 60))), c.title)
            assertEquals(Icon.NO_READINGS, c.icon)
        }
        assertNull("nor under its last value", content(unsure(30, SensorState.Ended)).text)
    }

    /** Their Dexcom app gives no sensor dates, a start typed in by hand does: past that end it may still show its number. */
    @Test
    fun `past an unsure end a number that their app still shows takes the title`() {
        val ended = state(ageS = 16 * 60, sensor = SensorState.Ended, role = SourceSpec.TheirSukrara)
        val unsure = ended.copy(alerts = ended.alerts.copy(sensorEndSure = false))
        val said = WearerSource("dexcomApp", WearerSource.SAME_NUMBER, at = now.minusSeconds(60))
        val same = unsure.copy(link = LinkState("Ana", now.minusSeconds(60), active = true, source = said))
        assertEquals(UiText(R.string.monitor_notif_same_number_since, listOf(unsure.latest!!.t)), content(same).title)
        assertEquals(R.string.monitor_notif_no_readings_since, content(unsure).title.res)
    }

    @Test
    fun `sensor ended asks the wearer to replace it`() {
        val c = content(state(ageS = 6 * 60, sensor = SensorState.Ended))
        assertEquals(R.string.monitor_notif_sensor_ended, c.title.res)
        assertEquals(Target.SensorSetup, c.tap)
        assertEquals(Icon.SENSOR_ENDED, c.icon)
    }

    @Test
    fun `MiniMed's notification channel says why under no readings and waiting, never under a value`() {
        val miniMed = SourceSpec(Person.Yours, SourceKind.MiniMed)
        val lines =
            mapOf(
                SourceProblem.NotificationAccess to R.string.monitor_notif_minimed_access,
                SourceProblem.PumpOutOfRange to R.string.monitor_notif_minimed_out_of_range,
                SourceProblem.PumpAppQuiet to R.string.monitor_notif_minimed_quiet,
                SourceProblem.PumpAppChanged to R.string.monitor_notif_minimed_changed,
            )
        for ((problem, line) in lines) {
            val source = SourceStatus.Interrupted(now - Duration.ofMinutes(25), problem)
            val old = content(state(ageS = 25 * 60, role = miniMed).copy(source = source))
            assertEquals(R.string.monitor_notif_no_readings_since, old.title.res)
            assertEquals(problem.name, UiText(line), old.text)
            assertFalse("the lock widget doesn't say it", old.hideUnderWidget)
            val waiting = content(state(mgdl = null, role = miniMed).copy(source = source))
            assertEquals(UiText(R.string.monitor_notif_waiting), waiting.title)
            assertEquals(problem.name, UiText(line), waiting.text)
            assertNull("a value shows: home says nothing either", content(state(role = miniMed).copy(source = source)).text)
        }
        val other = SourceStatus.Interrupted(now - Duration.ofMinutes(25), SourceProblem.PumpOutOfRange)
        assertNull("another source", content(state(ageS = 25 * 60).copy(source = other)).text)
    }

    @Test
    fun `the Dexcom app's notification says why, and a number that repeats takes the title`() {
        val dexcom = SourceSpec(Person.Yours, SourceKind.DexcomApp)
        val lines =
            mapOf(
                SourceProblem.DexcomAccess to R.string.monitor_notif_minimed_access,
                SourceProblem.DexcomMissing to R.string.monitor_notif_dexcom_missing,
                SourceProblem.DexcomQuiet to R.string.monitor_notif_dexcom_quiet,
                SourceProblem.DexcomChanged to R.string.monitor_notif_dexcom_changed,
            )
        for ((problem, line) in lines) {
            val source = SourceStatus.Interrupted(now - Duration.ofMinutes(25), problem)
            assertEquals(problem.name, UiText(line), content(state(ageS = 25 * 60, role = dexcom).copy(source = source)).text)
        }
        val old = state(ageS = 25 * 60, role = dexcom)
        val same = old.copy(undated = Undated(readingAt = old.latest!!.t, sameUntil = now.plusSeconds(300)))
        assertEquals(UiText(R.string.monitor_notif_same_number_since, listOf(old.latest!!.t)), content(same).title)
        assertNull(content(same).text)
        val over = old.copy(undated = Undated(readingAt = old.latest!!.t, sameUntil = now))
        assertEquals("the app stopped posting", R.string.monitor_notif_no_readings_since, content(over).title.res)
    }

    @Test
    fun `bluetooth off is said under the value`() {
        val c = content(state(sensor = SensorState.BluetoothOff))
        assertEquals(UiText(R.string.monitor_notif_bluetooth_off), c.text)
    }

    @Test
    fun `equal states give equal contents (the notifier skips re-posting them)`() {
        assertEquals(content(state()), content(state()))
    }

    @Test
    fun `the notification takes the renderer's face for its surface`() {
        val s = state(ageS = 10 * 60)
        assertEquals(
            GlucoseCard.face(s.latest?.toPoint(), now.epochSecond, null, CardSurface.NOTIFICATION_TEXT, GlucoseUnit.MGDL),
            LiveNotification.face(s, now, GlucoseUnit.MGDL),
        )
    }

    /** Same rate, same arrow: the title writes the fixture's arrow (contracts/graph/trend), the chip's icon draws it. */
    @Test
    fun `the title's arrow is the band's of the trend fixture`() {
        val arrows =
            Json
                .parseToJsonElement(Contracts.file("trend/bands.json").readText())
                .jsonObject
                .getValue("arrows")
                .jsonArray
                .map { it.jsonObject }
        assertTrue(arrows.isNotEmpty())
        // a single reading's trend never doubles (that needs 2 min of readings: TrendEverywhereTest), so bands -2 … 2
        arrows.filter { (it.getValue("band").jsonPrimitive.intOrNull ?: 0) in -2..2 }.forEach { a ->
            val band = a.getValue("band").jsonPrimitive.intOrNull
            val rate = band?.let { it * 1.5 }
            val want = a.getValue("text").jsonPrimitive.content
            val content = content(state(rate = rate))
            assertEquals("band $band", UiText(R.string.monitor_notif_value, listOf("138", want)), content.title)
            assertEquals("band $band", rate, content.trendRate)
            assertEquals("band $band", band, content.trendBand)
        }
    }

    /** #94: *Glucose on the lock screen* reaches the notification in every state (on by default). */
    @Test
    fun `the lock-screen setting reaches the notification in every state`() {
        val off = NotificationPrefs(lockScreen = false)
        for (s in listOf(state(), state(mgdl = null), state(ageS = 6 * 60, sensor = SensorState.Ended), state(started = false))) {
            assertEquals(true, content(s).lockScreen)
            assertEquals(false, content(s, off).lockScreen)
        }
    }

    @Test
    fun `a wearer with followers gets the followers and nearby sub text in every state, a follower never`() {
        val line = SharingLine(followers = 2, nearby = 1)
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, sharing = line)
        assertEquals(line, content(state(), prefs).sharing)
        assertEquals(line, content(state(mgdl = null), prefs).sharing)
        assertEquals(line, content(state(ageS = 6 * 60, sensor = SensorState.Ended), prefs).sharing)
        assertNull(content(state(role = SourceSpec.TheirSukrara), prefs).sharing)
        assertNull(content(state(), NotificationPrefs()).sharing)
        assertNull(content(state(role = null), prefs).sharing)
        // a sharing identity without followers says nothing (no "0 followers" on the lock screen)
        assertNull(content(state(), prefs.copy(sharing = SharingLine(0, 0))).sharing)
    }

    @Test
    fun `the Nightscout API on the Wi-Fi is in the sub text in either role`() {
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, sharing = SharingLine(2, 1, wifi = true))
        assertEquals(SharingLine(2, 1, wifi = true), content(state(), prefs).sharing)
        // a follower's line names only the API (followers are the wearer's)
        assertEquals(SharingLine(0, 0, wifi = true), content(state(role = SourceSpec.TheirSukrara), prefs).sharing)
        assertEquals(SharingLine(0, 0, wifi = true), content(state(), prefs.copy(sharing = SharingLine(0, 0, wifi = true))).sharing)
        assertNull(content(state(role = null), prefs).sharing)
    }

    /**
     * Under the lock-screen widget (docs/17 › In Sukrara): a post is marked only when the widget says all of it (the card
     * draws the state, no button, no line of its own); an alert on it is OneNotificationTest's.
     */
    @Test
    fun `under the lock-screen widget only what the widget says is marked, the rest keeps the notification`() {
        val on = NotificationPrefs(chip = true, promotionAllowed = true, lockHide = true)
        val their = SourceSpec.TheirSukrara

        fun marked(
            s: GlucoseState,
            p: NotificationPrefs = on,
        ) = content(s, p).hideUnderWidget
        // the card draws it
        assertTrue("a fresh value", marked(state()))
        assertTrue("the card with the graph too", marked(state(), on.copy(chip = false, icon = NotificationIcon.ValueTrend)))
        assertTrue("late: the card's freshness says the time", marked(state(ageS = 3 * 60)))
        assertTrue("struck through", marked(state(ageS = 10 * 60)))
        assertTrue("no readings since", marked(state(ageS = 25 * 60)))
        assertTrue("LO", marked(state(mgdl = 39)))
        assertTrue("out of range (the alert is what keeps it)", marked(state(mgdl = 62, firing = setOf("low"))))
        assertTrue("a follower's ended sensor", marked(state(ageS = 6 * 60, sensor = SensorState.Ended, role = their)))
        assertTrue("warming up", marked(state(mgdl = null, sensor = SensorState.WarmingUp(now + Duration.ofMinutes(30)))))
        assertTrue("the sub text doesn't keep it", marked(state(), on.copy(sharing = SharingLine(2, 1, wifi = true))))
        assertTrue("private on the lock screen", marked(state(), on.copy(lockScreen = false)))
        // a button or a line only the notification has
        assertFalse("Replace sensor", marked(state(ageS = 6 * 60, sensor = SensorState.Ended)))
        assertFalse("a value from an ended sensor: Replace sensor", marked(state(sensor = SensorState.Ended)))
        assertFalse("a follower's value from an ended sensor: the line under it", marked(state(sensor = SensorState.Ended, role = their)))
        assertFalse("Set up sensor", marked(state(mgdl = null, started = false)))
        assertFalse("a follower not monitoring yet", marked(state(mgdl = null, started = false, role = their)))
        assertFalse("setup not done", marked(state(role = null)))
        assertFalse("waiting for glucose", marked(state(mgdl = null)))
        assertFalse("Bluetooth is off", marked(state(sensor = SensorState.BluetoothOff)))
        assertFalse("Bluetooth is off, no readings", marked(state(ageS = 25 * 60, sensor = SensorState.BluetoothOff)))
        assertFalse("the sensor app is missing", marked(state(sensor = SensorState.CoreMissing)))
        val maintenance = SourceStatus.Interrupted(now, SourceProblem.Maintenance, now + Duration.ofHours(1))
        assertFalse("LibreView's maintenance", marked(state().copy(source = maintenance)))
        // the setting off, or the widget off (MonitorModule: lockHide = widget && hide): never
        for (s in listOf(state(), state(ageS = 25 * 60), state(ageS = 6 * 60, sensor = SensorState.Ended, role = their))) {
            assertFalse(marked(s, on.copy(lockHide = false)))
        }
    }

    // --- the warm-up countdown in it (#344) ---------------------------------------------------------------------------

    private fun warming(
        inS: Long,
        warmup: WarmupCountdown? = WarmupCountdown(now.epochSecond + inS, 460),
        prefs: NotificationPrefs = NotificationPrefs(chip = true, promotionAllowed = true),
        base: GlucoseState = state(mgdl = null, sensor = SensorState.WarmingUp(now.plusSeconds(inS))),
    ) = content(base, prefs.copy(warmup = warmup))

    @Test
    fun `a new sensor's warm-up is its countdown, whatever the chip and the root text`() {
        val choices =
            listOf(
                NotificationPrefs(chip = true, promotionAllowed = true),
                NotificationPrefs(chip = false),
                NotificationPrefs(chip = true, rootValue = true, promotionAllowed = true),
            )
        for (prefs in choices) {
            val c = warming(1800, prefs = prefs)
            assertEquals(LiveNotificationContent.Layout.WARMUP, c.layout)
            assertEquals(R.string.sensor_warmup_title, c.title.res)
            assertEquals(LiveNotificationContent.Warmup(now.plusSeconds(1800), 460), c.warmup)
            assertEquals(Icon.WARMUP, c.icon)
        }
        // the lock-screen widget says it too
        assertTrue(warming(1800, prefs = NotificationPrefs(promotionAllowed = true, lockHide = true)).hideUnderWidget)
    }

    /** #343: the timer goes a minute before the end, whoever hears of it first: the countdown or a post of its own. */
    @Test
    fun `the warm-up's last minute has no timer`() {
        assertEquals(LiveNotificationContent.Warmup(now.plusSeconds(61), 460, timed = true), warming(61).warmup)
        val last = LiveNotificationContent.Warmup(now.plusSeconds(60), 460, timed = false)
        assertEquals(last, warming(60).warmup)
        assertEquals(R.string.sensor_warmup_title, warming(60).title.res)
        val told = WarmupCountdown(now.epochSecond + 61, 460, timed = false)
        assertEquals(false, warming(61, told).warmup?.timed)
    }

    @Test
    fun `past the warm-up's end it waits for the first reading without a timer, then gives up`() {
        val waiting = warming(-60)
        assertEquals(R.string.sensor_waiting_first_reading, waiting.title.res)
        assertEquals(LiveNotificationContent.Warmup(null, 1000), waiting.warmup)
        assertNull("a countdown nobody took back never stays", warming(-15 * 60).warmup)
    }

    @Test
    fun `without the countdown (off, swiped away, a follower) the words say the same`() {
        val c = warming(1800, warmup = null)
        assertEquals(LiveNotificationContent.Layout.TEXT, c.layout)
        assertEquals(R.string.monitor_notif_warming_up, c.title.res)
        assertNull(c.warmup)
        // never "ready at" a time that passed
        assertEquals(R.string.sensor_waiting_first_reading, warming(-60, warmup = null).title.res)
    }

    @Test
    fun `a warm-up whose end the source doesn't know says only that`() {
        // MiniMed's notification
        for (ago in listOf(0L, 30L, 3 * 3600L)) {
            val s = state(mgdl = null, sensor = SensorState.WarmingUp(readyAt = null, saidAt = now.minusSeconds(ago)))
            assertEquals(DsR.string.ds_minimed_warming, content(s).title.res)
        }
    }

    @Test
    fun `the countdown never hides a value nor an ended sensor, and keeps what the person must do`() {
        val on = WarmupCountdown(now.epochSecond + 1800, 460)
        val value = warming(1800, on, base = state())
        assertEquals(LiveNotificationContent.Layout.LIVE_UPDATE, value.layout)
        assertNull(value.warmup)
        assertNull(warming(1800, on, base = state(ageS = 6 * 60, sensor = SensorState.Ended)).warmup)
        // Bluetooth turned off meanwhile: the old sensor's "no readings since" gives way, the way out stays
        val off = warming(1800, on, base = state(ageS = 25 * 60, sensor = SensorState.BluetoothOff))
        assertEquals(LiveNotificationContent.Layout.WARMUP, off.layout)
        assertEquals(R.string.monitor_notif_bluetooth_off, off.text?.res)
        assertNull(off.readingAt)
    }

    // --- active insulin on the chip (pump.iobBeside, docs/50 "the chip") ----------------------------------------

    private fun pump(fresh: app.mauri.sukrara.graph.PumpGlance.Fresh = app.mauri.sukrara.graph.PumpGlance.Fresh.LIVE) =
        app.mauri.sukrara.graph
            .PumpGlance(fresh, now.epochSecond, "2.4u", "0.85u/h", null, null, "Active insulin 2.4 units", units = 2.4)

    @Test
    fun `the chip is glucose alone by default, and adds active insulin when chosen`() {
        val on = NotificationPrefs(chip = true, promotionAllowed = true, pump = pump())
        assertEquals("138", chip(content(state(), on).chip))
        val chosen = on.copy(shows = BarText.WITH_INSULIN)
        val both = content(state(), chosen)
        assertEquals("138 2.4u", chip(both.chip))
        assertEquals("the chip's arrow goes first always", both.chip, content(state(), on.copy(shows = BarText.INSULIN_FIRST)).chip)
        // the chip can't strike: old pump data, and none, are a dash; a struck value keeps its time alone
        for (f in listOf(PumpGlance.Fresh.OLD, PumpGlance.Fresh.NONE)) {
            assertEquals("138 –", chip(content(state(), chosen.copy(pump = pump(f))).chip))
        }
        assertEquals("no pump", "138", chip(content(state(), chosen.copy(pump = null)).chip))
        assertTrue(content(state(ageS = 8 * 60), chosen).chip!!.late)
        assertEquals(pump(), content(state(), on).pump)
    }

    @Test
    fun `the active insulin icon is the glucose without data from the pump now, never an old number`() {
        val on = NotificationPrefs(chip = false, icon = NotificationIcon.Insulin, pump = pump())
        assertEquals(LiveNotificationContent.Icon.INSULIN, content(state(), on).icon)
        for (p in listOf(pump(PumpGlance.Fresh.OLD), pump(PumpGlance.Fresh.NONE), null)) {
            assertEquals(LiveNotificationContent.Icon.NUMBER, content(state(), on.copy(pump = p)).icon)
        }
    }

    @Test
    fun `a state's timer crossing the hour is a new content`() {
        val s =
            app.mauri.sukrara.graph.PumpGlance.State(
                app.mauri.sukrara.core.model.pump.OverrideKind.Paused,
                null,
                now.epochSecond - 3700,
                "Suspended",
                "Paused",
                "Paused",
                app.mauri.sukrara.graph.PumpGlance.Tone.PLAIN,
            )
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, pump = pump().copy(state = s))
        assertTrue(content(state(), prefs).pumpLong)
        assertFalse(content(state(), prefs.copy(pump = pump().copy(state = s.copy(since = now.epochSecond - 600)))).pumpLong)
    }
}
