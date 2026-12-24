// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.text.Spanned
import android.text.style.StrikethroughSpan
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.NotificationCard
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.monitor.alerts.AlertChannels
import app.mauri.sukrara.monitor.alerts.GlucoseAlertSink
import app.mauri.sukrara.monitor.notify.CardFrame
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * [LiveNotification.build] (#82): what Android gets for the glucose notification, which is also the monitoring
 * service's foreground notification. [LiveNotificationContentTest][app.mauri.sukrara.monitor.notify.LiveNotificationContentTest]
 * covers what it says; this pins how it is posted: the ongoing, silent status of the glucose channel, outside every
 * group, put back when swiped away, the late value struck through, first in the shade in every state (in the range
 * colour only with a value and *Coloured background*), and the content's actions as notification actions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveNotificationBuildTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-01-15T12:00:00Z")
    private val live = LiveNotification(ctx)
    private val card = NotificationPrefs(chip = false, icon = NotificationIcon.ValueTrend)

    private fun state(
        mgdl: Int? = 138,
        ageS: Long = 30,
        sensor: SensorState = SensorState.Active(null),
    ): GlucoseState {
        val reading = mgdl?.let { Reading(now.minusSeconds(ageS), it, 1.2, SourceId.Libre3) }
        return GlucoseState.Initial.copy(
            spec = SourceSpec.YourSensor,
            latest = reading,
            recent = listOfNotNull(reading),
            sensor = sensor,
            monitoringStartedAt = now - Duration.ofHours(1),
        )
    }

    private fun build(
        state: GlucoseState,
        prefs: NotificationPrefs = card,
    ): Notification = live.build(LiveNotificationContent.from(state, now, LiveNotification::face, prefs), now)

    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE)

    /**
     * System UI's first section of the shade (AOSP `ColorizedFgsCoordinator.isRichOngoing`, the service makes it a
     * foreground service): a promoted Live Update, a colorized foreground service, or a call. Anything else sorts with
     * every other app's notifications by time and sinks under newer ones (the owner, 2026-11-15: "now it is at the bottom").
     */
    private fun firstInShade(n: Notification) =
        n.extras.getBoolean(Notification.EXTRA_COLORIZED) || n.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING)

    /** The shade's own colour (`materialColorSurfaceContainerHigh`): System UI doesn't tint a row in it. */
    private fun shade(dark: Boolean = false) = NotificationCard.surface(ctx, dark)

    private fun struck(text: CharSequence?) =
        (text as? Spanned)?.getSpans(0, text.length, StrikethroughSpan::class.java)?.isNotEmpty() == true

    @Test fun `the ongoing silent status of the glucose channel, outside every group, put back when swiped`() {
        for (s in listOf(state(), state(mgdl = null), state(ageS = 6 * 60, sensor = SensorState.Ended))) {
            val n = build(s)
            assertEquals(Channels.GLUCOSE, n.channelId)
            assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertTrue("one sound at most, never per reading", n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
            assertEquals(Notification.CATEGORY_STATUS, n.category)
            // a second grouped or ungrouped notification would be bundled with it (NotificationGroups)
            assertNull(n.group)
            assertNotNull("a tap opens something", n.contentIntent)
            assertTrue("a swipe tells the app, which posts it again", shadowOf(n.deleteIntent).isBroadcast)
        }
    }

    /** #94: the value on the lock screen by default; with the setting off, private behind "Sukrara · Monitoring". */
    @Test fun `the lock screen shows the value unless the person turned it off`() {
        for (s in listOf(state(), state(mgdl = 50), state(ageS = 8 * 60))) {
            assertEquals(Notification.VISIBILITY_PUBLIC, build(s).visibility)
            val private = build(s, card.copy(lockScreen = false))
            assertEquals(Notification.VISIBILITY_PRIVATE, private.visibility)
            val public = private.publicVersion!!
            assertEquals(ctx.getString(R.string.monitor_notif_public_title), title(public).toString())
            val text = public.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            assertEquals(ctx.getString(R.string.monitor_notif_public_text), text)
            assertEquals(Channels.GLUCOSE, public.channelId)
        }
    }

    /** #370: only a value is kept back. Whoever looks at the locked phone must not read *Monitoring* when nothing comes or is read. */
    @Test fun `kept off the lock screen, a locked phone still says that readings stopped, the sensor ended or none is set up`() {
        val phone = LiveNotification(ctx, locked = { true })

        fun said(n: Notification) =
            listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).map { n.extras.getCharSequence(it)?.toString() } +
                n.actions.orEmpty().map { it.title.toString() } + n.smallIcon.resId.toString()
        val states =
            mapOf(
                state(ageS = 25 * 60) to R.string.monitor_notif_no_readings_since,
                state(ageS = 6 * 60, sensor = SensorState.Ended) to R.string.monitor_notif_sensor_ended,
                state(mgdl = null, sensor = SensorState.WarmingUp(now.plusSeconds(1800))) to R.string.monitor_notif_warming_up,
                state(mgdl = null) to R.string.monitor_notif_waiting,
                state(mgdl = null).copy(monitoringStartedAt = null) to R.string.monitor_notif_not_monitoring,
                GlucoseState.Initial to R.string.monitor_notif_not_monitoring,
            )
        for ((s, title) in states) {
            val content = LiveNotificationContent.from(s, now, LiveNotification::face, card.copy(lockScreen = false))
            assertEquals(title, content.title.res)
            val n = phone.build(content, now)
            assertEquals("as with the setting on", said(build(s)), said(n))
            assertEquals("also where Android hides sensitive notifications", Notification.VISIBILITY_PUBLIC, n.visibility)
        }
    }

    /** #370: Android draws the icon from the notification itself, and swaps in the public version only where it hides the rest. */
    @Test fun `kept off the lock screen, a locked phone gets no value, not in its icon either`() {
        val phone = LiveNotification(ctx, locked = { true })
        val insulin = PumpGlance(PumpGlance.Fresh.LIVE, now.epochSecond, "2.4u", "", null, null, "", units = 2.4)
        val choices =
            NotificationIcon.entries.flatMap { icon ->
                listOf(true, false).map { NotificationPrefs(chip = it, icon = icon, promotionAllowed = true, pump = insulin) }
            }
        for (s in listOf(state(), state(mgdl = 50), state(ageS = 8 * 60))) {
            for (prefs in choices) {
                val content = LiveNotificationContent.from(s, now, LiveNotification::face, prefs.copy(lockScreen = false))
                val n = phone.build(content, now, CardFrame(s, emptyList(), GraphConfig(), dark = false))
                assertEquals("$prefs", Icon.TYPE_RESOURCE, n.smallIcon.type)
                assertEquals("$prefs", app.mauri.sukrara.core.designsystem.R.drawable.ds_ic_status_sukrara, n.smallIcon.resId)
                assertEquals(ctx.getString(R.string.monitor_notif_public_title), title(n).toString())
                val words = n.extras.keySet().mapNotNull { n.extras.getCharSequence(it)?.toString() }
                assertTrue("$prefs $words", words.none { w -> w.any(Char::isDigit) })
                assertNull(n.contentView)
                assertTrue("first in the shade all the same", firstInShade(n))
                // unlocked, and with the setting on, it is the value
                assertTrue("$prefs", title(live.build(content, now)).toString() != title(n).toString())
                assertTrue("$prefs", title(phone.build(content.copy(lockScreen = true), now)).toString() != title(n).toString())
            }
        }
    }

    @Test fun `first in the shade in every state, with every choice of notification, drawn or not`() {
        val states =
            listOf(
                state(),
                state(mgdl = 50),
                state(mgdl = 300),
                state(mgdl = null),
                state(ageS = 8 * 60),
                state(ageS = 25 * 60),
                state(ageS = 6 * 60, sensor = SensorState.Ended),
            )
        // every choice of notification (a Live Update that Android won't promote included: Robolectric has no 36.1)
        val choices =
            NotificationIcon.entries.flatMap { icon ->
                listOf(true, false).flatMap { chip ->
                    listOf(true, false).flatMap { promotion ->
                        listOf(true, false).flatMap { colorize ->
                            listOf(true, false).map { lock ->
                                NotificationPrefs(chip, colorize = colorize, promotionAllowed = promotion, icon = icon, lockScreen = lock)
                            }
                        }
                    }
                }
            } + NotificationPrefs(chip = true, rootValue = true, promotionAllowed = true)
        for (s in states) {
            for (prefs in choices) {
                val n = live.build(LiveNotificationContent.from(s, now, LiveNotification::face, prefs), now)
                assertTrue("$prefs ${s.latest} ${s.sensor}", firstInShade(n))
            }
            // the card drawn, in both themes and both colours
            for (colorize in listOf(true, false)) {
                for (dark in listOf(false, true)) {
                    val content = LiveNotificationContent.from(s, now, LiveNotification::face, card.copy(colorize = colorize))
                    val n = live.build(content, now, CardFrame(s, emptyList(), GraphConfig(), dark = dark))
                    assertTrue("drawn, colorize=$colorize dark=$dark ${s.latest}", firstInShade(n))
                }
            }
        }
    }

    @Test fun `without the range colour it is in the shade's own colour, of the theme it is drawn for`() {
        val content = LiveNotificationContent.from(state(), now, LiveNotification::face, card)
        assertEquals(shade(), live.build(content, now).color)
        assertEquals(shade(dark = true), live.build(content, now, CardFrame(state(), emptyList(), GraphConfig(), dark = true)).color)
        assertEquals(shade(dark = false), live.build(content, now, CardFrame(state(), emptyList(), GraphConfig(), dark = false)).color)
        val ranged = build(state(), card.copy(colorize = true)).color
        assertTrue("the range colour when chosen", ranged != shade() && ranged != shade(dark = true))
    }

    @Test fun `a fresh value is the plain title without a time, a late one is struck through at its reading's time`() {
        val fresh = build(state())
        assertFalse(struck(title(fresh)))
        assertFalse(fresh.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))

        val late = build(state(ageS = 8 * 60))
        assertTrue(struck(title(late)))
        assertTrue(late.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertEquals(now.minusSeconds(8 * 60).toEpochMilli(), late.`when`)
    }

    @Test fun `chip off with a value is the card with the number icon, without its pictures as text`() {
        val n = build(state())
        assertEquals("the system's colour by default", shade(), n.color)
        assertEquals(Icon.TYPE_BITMAP, n.smallIcon.type)
        // no card frame drawn yet (the service's first post): text, never an old picture
        assertNull(n.contentView)
        assertNull(n.bigContentView)
    }

    @Test fun `without a value it stays text, in the shade's colour, with its state's icon`() {
        for (s in listOf(state(mgdl = null), state(ageS = 25 * 60), state(ageS = 6 * 60, sensor = SensorState.Ended))) {
            val n = build(s, card.copy(colorize = true))
            assertEquals("never a range colour without a value", shade(), n.color)
            assertEquals(Icon.TYPE_RESOURCE, n.smallIcon.type)
        }
    }

    /** #344: one notification for the warm-up: the service's own, with the countdown's bar, timer and swipe. */
    @Test fun `the warm-up is a bar with a timer that a swipe keeps away, without a timer once it is over`() {
        fun at(inS: Long): Notification {
            val warming = state(mgdl = null, sensor = SensorState.WarmingUp(now.plusSeconds(inS)))
            return build(warming, card.copy(warmup = WarmupCountdown(now.epochSecond + inS, 460)))
        }

        fun progress(n: Notification) = (Notification.Builder.recoverBuilder(ctx, n).style as Notification.ProgressStyle).progress
        val n = at(1800)
        assertEquals(Channels.GLUCOSE, n.channelId)
        assertEquals(460, progress(n))
        assertEquals(now.plusSeconds(1800).toEpochMilli(), n.`when`)
        assertTrue(n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertTrue("not promoted here (36.0): first in the shade all the same", firstInShade(n))
        assertEquals(AlertCheckReceiver.ACTION_WARMUP_DISMISSED, shadowOf(n.deleteIntent).savedIntent.action)

        val last = at(60)
        assertFalse("its last minute: no timer that could run on", last.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals("1m", last.shortCriticalText)

        val over = at(-60)
        assertEquals(1000, progress(over))
        assertFalse("never a timer below zero", over.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
    }

    @Test fun `it carries the countdown only while it can show it`() {
        val w = WarmupCountdown(now.epochSecond + 1800, 460)
        val running = LiveNotification(ctx, serviceRunning = { true })
        assertTrue(running.carry(w))
        assertEquals(w, running.warmup.value)
        assertFalse(running.carry(null))
        assertNull(running.warmup.value)
        assertFalse("monitoring isn't running", LiveNotification(ctx, serviceRunning = { false }).carry(w))
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(Channels.GLUCOSE, "g", NotificationManager.IMPORTANCE_NONE))
        assertFalse("off in Android", running.carry(w))
        assertNull(running.warmup.value)
    }

    @Test fun `the content's actions are the notification's, each with somewhere to go`() {
        val ended = build(state(ageS = 6 * 60, sensor = SensorState.Ended))
        assertEquals(listOf(ctx.getString(R.string.monitor_action_replace_sensor)), ended.actions.map { it.title.toString() })
        assertTrue(shadowOf(ended.actions.single().actionIntent).isActivity)

        // no Open Sukrara (the owner, 2026-11-14): the tap already opens
        for (s in listOf(state(), state(mgdl = null))) assertTrue(build(s).actions.orEmpty().isEmpty())
    }

    /**
     * Android 16's Live Update with a pump (docs/50: no metrics card): active insulin after the glucose in the title,
     * struck while old, left out with no data; a second line only during something special (here: Robolectric's 36,
     * which posts it plain, with the same words).
     */
    @Test fun `Android 16 - active insulin after the value, a second line only for a special state`() {
        fun glance(
            fresh: PumpGlance.Fresh = PumpGlance.Fresh.LIVE,
            state: PumpGlance.State? = null,
            bolus: String? = null,
        ) = PumpGlance(fresh, now.epochSecond, "2.4u", "0.85u/h", bolus, state, "Active insulin 2.4 units")
        val chip = NotificationPrefs(chip = true, promotionAllowed = true)

        fun n(g: PumpGlance) = build(state(), chip.copy(pump = g))

        fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val plain = n(glance())
        assertTrue(title(plain).toString(), title(plain).toString().endsWith(" · 2.4u"))
        assertFalse(struck(title(plain)))
        assertNull("nothing special: no second line", text(plain))
        assertTrue(struck(title(n(glance(PumpGlance.Fresh.OLD)))))
        assertFalse(title(n(glance(PumpGlance.Fresh.NONE))).toString().contains("--"))
        val paused =
            PumpGlance.State(OverrideKind.Paused, now.epochSecond + 1800, null, "Resumes in", "Paused", "Paused", PumpGlance.Tone.PLAIN)

        fun at(t: Long) =
            app.mauri.sukrara.graph.Freshness
                .timeText(t, now.epochSecond)
        assertEquals("Paused until ${at(now.epochSecond + 1800)}", text(n(glance(state = paused))))
        val stop =
            PumpGlance.State(
                OverrideKind.Stopped,
                null,
                now.epochSecond - 600,
                "Stopped for",
                "Stopped",
                "Pump stopped",
                PumpGlance.Tone.DANGER,
            )
        assertEquals(
            "Bolus 1.0 of 3u · Pump stopped since ${at(now.epochSecond - 600)}",
            text(n(glance(state = stop, bolus = "1.0 of 3u"))),
        )
        // the card (no chip) draws the pump itself: no words added
        assertFalse(title(build(state(), card.copy(pump = glance()))).toString().contains("2.4u"))
    }

    /** A low of the Dexcom app that isn't the last reading; [since]: since when the app shows it, null = nobody knows. */
    private fun aside(since: Long?) =
        GlucoseAlert(
            AlertGroup.LEVEL,
            AlertKind.VERY_LOW,
            "e",
            "Very low",
            "LO · below 40 mg/dL · check with a meter",
            AlertChannels.id(ctx, AlertKind.VERY_LOW, true),
            alarm = true,
            category = Notification.CATEGORY_ALARM,
            buttons = emptyList(),
            aside = true,
            asideSince = since,
        )

    /** The walk of 23 December: a big green 144 of another source stood under *Very low*, which said nothing of its own number. */
    @Test fun `a low nobody can date is said alone, never beside another value`() {
        AlertChannels.ensure(ctx)
        for (prefs in listOf(card, NotificationPrefs(chip = true, promotionAllowed = true))) {
            for (since in listOf(null, now.epochSecond - 20 * 60)) {
                live.alert(aside(since), GlucoseAlertSink.Post.QUIET)
                val n = build(state(mgdl = 144, ageS = 28 * 60), prefs)
                assertEquals("Very low", title(n).toString())
                assertEquals("LO · below 40 mg/dL · check with a meter", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
                assertNull(n.contentView)
                assertEquals("the time is that number's", since != null, n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
                if (since != null) assertEquals(since * 1000, n.`when`)
            }
        }
    }

    /** #370 for such a low: its words are its number, and the time is that number's. */
    @Test fun `kept off the lock screen, a low nobody can date says its name alone on a locked phone`() {
        AlertChannels.ensure(ctx)
        val phone = LiveNotification(ctx, locked = { true })
        val older = state(mgdl = 144, ageS = 28 * 60)
        val content = LiveNotificationContent.from(older, now, LiveNotification::face, card.copy(lockScreen = false))
        for (since in listOf(null, now.epochSecond - 20 * 60)) {
            phone.alert(aside(since), GlucoseAlertSink.Post.QUIET)
            val n = phone.build(content, now)
            assertEquals("Very low", title(n).toString())
            assertNull(n.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
            assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        }
    }
}
