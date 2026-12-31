// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.monitor.AlertActionReceiver
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.CardFrame
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import app.mauri.sukrara.monitor.notify.fullScreenAllowed
import app.mauri.sukrara.monitor.systemui.LockHide
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * docs/36, SPEC §1 "Showing an alert": on Android the glucose notification IS the alert while one is up. Read back
 * from the notification manager for every state: the channel (the kind's on a ring and through the ring window, the
 * silent one otherwise), the flags (only-alert-once except on a ring, ongoing), the title, the buttons and their order
 * (never an ellipsis), the full-screen intent only on silent → alarm, the swipe that hides the alert and comes back
 * silent, the muted note, and *Separate alert notifications*: two notifications then, the glucose one without the alert.
 * (The Live Update's promotion needs Android 16 QPR2+, which Robolectric doesn't have: QA.md and the docs/36 pictures
 * check it on the emulators.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class OneNotificationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val now = Instant.now()
    private val settings = AlertSettings()
    private val alarmSettings = settings.withRule(AlertKind.LOW, settings.rule(AlertKind.LOW).copy(alarm = true))

    @Before fun setUp() {
        Channels.createCore(ctx)
        AlertChannels.ensure(ctx)
    }

    private fun state(mgdl: Int = 62): GlucoseState {
        val reading = Reading(now.minusSeconds(30), mgdl, -2.0, SourceId.Libre3)
        return GlucoseState.Initial.copy(
            spec = SourceSpec.YourSensor,
            latest = reading,
            recent = listOf(reading),
            sensor = SensorState.Active(null),
            monitoringStartedAt = now - Duration.ofHours(1),
        )
    }

    // the monitoring service runs (it owns the glucose notification)
    private var hub: GlucoseState = state()
    private var locked = false
    private val live = LiveNotification(ctx, { hub }, serviceRunning = { true }, locked = { locked })

    @After fun close() = live.close()

    /** The presenter's clock (elapsed ms): moved by hand to leave a ring window. */
    private var elapsed = 1_000_000L

    /** What the presenter runs later (the end of a full-screen ring's own notification): run by hand. */
    private val later = mutableListOf<() -> Unit>()

    private fun presenter(
        watch: Boolean = false,
        fullScreen: Boolean = true,
        page: Boolean = false,
        onLockScreen: Boolean = true,
    ) = GlucoseAlertPresenter(
        AlertNotifier(ctx, canLog = { true }, onLockScreen = { onLockScreen }, locked = { locked }),
        live,
        watch = { watch },
        clock = { elapsed },
        canFullScreen = { fullScreen },
        onPage = { page },
        later = { _, run -> later += run },
    )

    private fun separate(group: AlertGroup = AlertGroup.LEVEL): Notification? =
        nm.activeNotifications.firstOrNull { it.id == AlertNotifier.idOf(group) }?.notification

    private fun fire(
        kind: AlertKind,
        mgdl: Int = 62,
        id: String = "e-${kind.wire}",
    ) = Firing(kind, id, 1, AlertReading(t = now.epochSecond - 30, mgdl = mgdl, rate = -2.0), threshold = 70.0, at = now.epochSecond)

    /** The service has posted the glucose notification ([prefs]: the card by default); waits for its post to land. */
    private fun serviceShows(prefs: NotificationPrefs = NotificationPrefs(chip = false)) {
        firstPost(LiveNotificationContent.from(state(), now, LiveNotification::face, prefs))
        Thread.sleep(50)
    }

    /**
     * The service's first post, drawn off this thread: returns once it is there, so that what follows never comes before it. A
     * busy machine draws late (30 s at most).
     */
    private fun firstPost(
        content: LiveNotificationContent,
        at: Instant = now,
        frame: CardFrame? = null,
    ) {
        live.post(content, at, frame)
        val until = System.currentTimeMillis() + 30_000
        while (glucose() == null && System.currentTimeMillis() < until) Thread.sleep(10)
        assertNotNull("the first post", glucose())
    }

    /** Waits for the glucose notification to be titled [title]: its posts are a second apart, drawn off this thread. */
    private fun titled(title: String) {
        val until = System.currentTimeMillis() + 30_000
        while (glucose()?.let(::title) != title && System.currentTimeMillis() < until) Thread.sleep(10)
        assertEquals(title, title(posted()))
    }

    private fun texts(n: Notification) =
        listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT).mapNotNull(n.extras::getCharSequence)

    /** #370: also where Android shows sensitive notifications on the lock screen, and once an alarm's page is closed there. */
    @Test fun `kept off the lock screen, the value goes with the screen and comes back with the unlock`() {
        serviceShows(NotificationPrefs(chip = false, lockScreen = false))
        val value = title(posted())
        assertTrue(value, "62" in value)
        locked = true
        live.screenOff()
        titled("Sukrara")
        // a low that rings on the glucose notification: its name, its sound and its buttons, no value and not whose it is
        val quiet = presenter(fullScreen = false, onLockScreen = false)
        quiet.show(fire(AlertKind.LOW), settings, silent = false, who = "Ana", relaxedMin = 0)
        val n = posted()
        assertEquals(label(R.string.alert_headline_low), title(n))
        assertEquals(emptyList<CharSequence>(), texts(n))
        assertEquals(AlertChannels.id(ctx, AlertKind.LOW, false), n.channelId)
        assertTrue(ringing(n) && titles(n).isNotEmpty())
        // an alarm is a notification of its own for its ring
        val alarm = presenter(onLockScreen = false)
        alarm.show(fire(AlertKind.LOW, id = "alarm"), alarmSettings, silent = false, who = "Ana", relaxedMin = 0)
        val own = separate()!!
        assertEquals(label(R.string.alert_headline_low), title(own))
        assertEquals(emptyList<CharSequence>(), texts(own))
        assertTrue(titles(own).isNotEmpty())
        // the unlock's broadcast can come while Android still says that the phone is locked
        live.unlocked()
        locked = false
        live.unlocked()
        val until = System.currentTimeMillis() + 30_000
        while ("62" !in title(posted()) && System.currentTimeMillis() < until) Thread.sleep(10)
        assertTrue(title(posted()), "62" in title(posted()))
    }

    /** The alert is what is kept back then: its own line has the value. */
    @Test fun `kept off the lock screen, an alert with no value beside it shows its name only`() {
        val warming = state().copy(latest = null, recent = emptyList(), sensor = SensorState.WarmingUp(now.plusSeconds(1800)))
        hub = warming
        val prefs = NotificationPrefs(chip = false, lockScreen = false)
        firstPost(LiveNotificationContent.from(warming, now, LiveNotification::face, prefs))
        locked = true
        presenter(fullScreen = false, onLockScreen = false).show(fire(AlertKind.LOW), settings, silent = false, who = "Ana", relaxedMin = 0)
        val n = posted()
        assertEquals(label(R.string.alert_headline_low), title(n))
        assertEquals(emptyList<CharSequence>(), texts(n))
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
    }

    /** *Separate alert notifications*: a watch gets these from the phone, and would say *Low* without a number. */
    @Test fun `kept off the lock screen, an alert in a notification of its own keeps its value on a locked phone`() {
        serviceShows(NotificationPrefs(chip = false, lockScreen = false))
        locked = true
        val watch = presenter(watch = true, onLockScreen = false)
        for (silent in listOf(false, true)) {
            watch.show(fire(AlertKind.LOW), alarmSettings, silent, who = "Ana", relaxedMin = 0)
            val own = separate()!!
            assertEquals("${texts(own)}", 2, texts(own).count { "62" in it || "Ana" in it })
            // where Android hides sensitive notifications, its name
            assertEquals(Notification.VISIBILITY_PRIVATE, own.visibility)
            assertEquals(label(R.string.alert_headline_low), title(own.publicVersion))
            assertEquals(emptyList<CharSequence>(), texts(own.publicVersion))
        }
    }

    @Test fun `shown on the lock screen, the screen going off changes nothing`() {
        serviceShows()
        val before = title(posted())
        locked = true
        live.screenOff()
        assertEquals(before, title(posted()))
        presenter().show(fire(AlertKind.LOW), alarmSettings, silent = false, who = "Ana", relaxedMin = 0)
        assertEquals("the alarm's own, for its ring", 2, texts(separate()!!).count { "62" in it || "Ana" in it })
    }

    /** #344: an alert during a warm-up takes the notification whole, the warm-up is its second line. */
    @Test fun `an alert over the warm-up has no timer or bar, and says the warm-up under it`() {
        val warming = state().copy(latest = null, recent = emptyList(), sensor = SensorState.WarmingUp(now.plusSeconds(1800)))
        hub = warming
        val prefs = NotificationPrefs(chip = false, warmup = WarmupCountdown(now.epochSecond + 1800, 460))
        val content = LiveNotificationContent.from(warming, now, LiveNotification::face, prefs)
        firstPost(content)
        val presenter = presenter()
        presenter.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val n = posted()
        assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(Notification.BigTextStyle::class.java.name, n.extras.getString(Notification.EXTRA_TEMPLATE))
        val line = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(line, "warming up until" in line)
        assertTrue("the swipe is the alert's", shadowOf(n.deleteIntent).savedIntent.action == AlertActionReceiver.TIDY)

        // cleared: the countdown is back
        presenter.clear(AlertGroup.LEVEL)
        val back = posted()
        assertTrue(back.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            assertEquals(Notification.ProgressStyle::class.java.name, back.extras.getString(Notification.EXTRA_TEMPLATE))
        } else {
            assertEquals(460, back.extras.getInt(Notification.EXTRA_PROGRESS))
        }

        // the first reading is a low: it rings before the content that shows it is posted, without *warming up* beside it
        hub = state()
        presenter.show(fire(AlertKind.LOW, id = "first"), settings, silent = false, who = null, relaxedMin = 0)
        val first = posted().extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(first, "62" in first)
        assertFalse(first, "warming" in first)
    }

    /** The service ended mid warm-up, so its last words stay as they were: once their time has passed they aren't said. */
    @Test fun `an alert after the warm-up's end doesn't repeat its time`() {
        val warming = state().copy(latest = null, recent = emptyList(), sensor = SensorState.WarmingUp(now.minusSeconds(60)))
        hub = warming
        val then = now.minusSeconds(1800)
        val prefs = NotificationPrefs(chip = false, warmup = WarmupCountdown(now.epochSecond - 60, 460))
        firstPost(LiveNotificationContent.from(warming, then, LiveNotification::face, prefs), then)
        presenter().show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val line =
            posted()
                .extras
                .getCharSequence(Notification.EXTRA_TEXT)
                ?.toString()
                .orEmpty()
        assertFalse(line, "warming up until" in line)
    }

    private fun glucose(): Notification? = nm.activeNotifications.firstOrNull { it.id == NotificationIds.GLUCOSE }?.notification

    private fun posted(): Notification = glucose().also(::assertNotNull)!!

    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    /** The alert's headline in the glucose notification's title (after the value while the card isn't drawn). */
    private fun assertHeadline(
        id: Int,
        n: Notification,
    ) = assertTrue(title(n), title(n).contains(label(id)))

    private fun titles(n: Notification) = n.actions.orEmpty().map { it.title.toString() }

    private fun label(id: Int) = ctx.getString(id)

    private fun ringing(n: Notification) = n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0

    /** System UI's first section of the shade (`LiveNotificationBuildTest.firstInShade`): colorized or promoted. */
    private fun firstInShade(n: Notification) =
        n.extras.getBoolean(Notification.EXTRA_COLORIZED) || n.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING)

    @Test fun `a ring is the glucose notification on the kind's channel, alerting, with the alert's title and buttons`() {
        serviceShows()
        presenter().show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val n = posted()
        assertEquals("the kind's own channel: its sound, volume, Do Not Disturb", AlertChannels.id(ctx, AlertKind.LOW, false), n.channelId)
        assertTrue("a ring alerts every time", ringing(n))
        assertTrue("still the ongoing glucose notification", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertHeadline(R.string.alert_headline_low, n)
        assertEquals(
            "Treatment, Remind less, Mute",
            listOf(label(R.string.alert_action_treatment), label(R.string.alert_action_remind_less), label(R.string.alert_action_mute)),
            titles(n),
        )
        assertTrue("no ellipsis", titles(n).none { it.contains('…') || it.endsWith("...") })
        assertTrue(
            "not promoted: Mute keeps its one-tap lengths",
            n.actions
                .last()
                .remoteInputs
                ?.isNotEmpty() == true,
        )
        assertNull("only an alarm-level kind opens full screen", n.fullScreenIntent)
        assertEquals("no separate alert on the phone", 1, nm.activeNotifications.size)
    }

    @Test fun `posts during the ring window stay on the alert's channel without alerting, then it is silent with the alert`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val content = LiveNotificationContent.from(state(61), now, LiveNotification::face, NotificationPrefs(chip = false))
        val update = live.build(content, now)
        assertEquals("a switch to the silent channel would stop the sound", AlertChannels.id(ctx, AlertKind.LOW, false), update.channelId)
        assertFalse(ringing(update))

        // a clear in the window: posted at once on the silent channel (the sound stops), the alert gone
        p.clear(AlertGroup.LEVEL)
        val after = posted()
        assertEquals(Channels.GLUCOSE, after.channelId)
        assertFalse(ringing(after))
        assertTrue(titles(after).isEmpty())
    }

    /**
     * Android 16 starts a full-screen intent only for a notification it adds, never for an update of the glucose
     * notification (measured on the Android 16 QPR2 emulator): the alarm-level ring is its own notification for the
     * ring window.
     */
    @Test fun `an alarm-level ring that opens full screen is a notification Android adds, for its ring window`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW, id = "a"), alarmSettings, silent = false, who = null, relaxedMin = 0)
        val own = separate()
        assertNotNull("a notification Android adds", own)
        // with the platform's answer (Robolectric refuses full-screen intents)
        assertEquals("its full-screen intent", nm.fullScreenAllowed, own!!.fullScreenIntent != null)
        assertEquals(AlertChannels.id(ctx, AlertKind.LOW, true), own.channelId)
        assertTrue("it rings", own.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0)
        assertEquals(label(R.string.alert_headline_low), title(own))
        val until = System.currentTimeMillis() + 3_000
        while (!title(posted()).contains(label(R.string.alert_headline_low)) && System.currentTimeMillis() < until) Thread.sleep(10)
        val g = posted()
        assertNull("the glucose notification never carries one", g.fullScreenIntent)
        assertEquals("it shows the alert silently", Channels.GLUCOSE, g.channelId)
        assertHeadline(R.string.alert_headline_low, g)

        // the ring window ends: one notification again, the glucose one with the alert
        later.toList().forEach { it() }
        assertNull(separate())
        assertHeadline(R.string.alert_headline_low, posted())
    }

    /**
     * Whether Android's System UI brings [n] down over what is on screen, by its own rules for a phone in use
     * (`CommonVisualInterruptionSuppressors`, Android 14 to 17: importance, the group's alerting, the notification's time).
     */
    private fun comesDown(n: Notification): Boolean {
        val high = nm.getNotificationChannel(n.channelId).importance >= NotificationManager.IMPORTANCE_HIGH
        val quietChild = n.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY && n.flags and Notification.FLAG_GROUP_SUMMARY == 0
        // the ongoing one is the monitoring service's: Android marks it so as the service starts
        val foreground = n.flags and (Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_ONGOING_EVENT) != 0
        val old = n.`when` > 0 && System.currentTimeMillis() - n.`when` >= Duration.ofDays(1).toMillis()
        return high && !quietChild && ringing(n) && !(old && n.fullScreenIntent == null && !foreground)
    }

    /** All that Android makes a sound, a vibration or its Do Not Disturb choice from (`NotificationAttentionHelper`). */
    private fun heard(n: Notification): List<Any?> {
        val c = nm.getNotificationChannel(n.channelId)
        return listOf(
            n.channelId,
            c.sound,
            c.audioAttributes.usage,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) c.vibrationEffect else c.vibrationPattern.toList(),
            c.shouldVibrate(),
            c.importance,
            c.canBypassDnd(),
            n.category,
            n.groupAlertBehavior,
            n.group,
            ringing(n),
            n.flags and Notification.FLAG_INSISTENT,
        )
    }

    /** #368: a worse alert's heads-up lay over the page's headline and number for seconds. */
    @Test fun `with an alarm's page in front an alarm sounds the same and comes down over nothing`() {
        for (kind in AlertKind.entries) {
            val group = kind.group
            val rules = settings.withRule(kind, settings.rule(kind).copy(on = true, alarm = true))
            presenter().show(fire(kind), rules, silent = false, who = null, relaxedMin = 0, now = now.epochSecond)
            val before = separate(group)!!
            nm.cancelAll()
            val p = presenter(page = true)
            p.show(fire(kind), rules, silent = false, who = null, relaxedMin = 0, now = now.epochSecond)
            val onPage = separate(group)!!
            assertEquals("${kind.wire}: the ear and the hand get the same", heard(before), heard(onPage))
            assertTrue("${kind.wire} did come down", comesDown(before))
            assertFalse("${kind.wire} stays up in the shade", comesDown(onPage))
            assertFalse("no odd time to read", onPage.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
            assertEquals("the same words and buttons", title(before) to titles(before), title(onPage) to titles(onPage))
            // under Android's own limit for a notification too old to post at all (14 days)
            assertTrue(System.currentTimeMillis() - onPage.`when` < Duration.ofDays(2).toMillis())
            later.forEach { it() }
            assertNull("the ring window over, the glucose notification has it", separate(group))
            later.clear()
            nm.cancelAll()
        }
    }

    /** The page may show it as a line, or be about to close: its route and its heads-up stay what they were. */
    @Test fun `what doesn't ring like an alarm comes down as ever, page or not`() {
        serviceShows()
        val rings =
            listOf(false, true).map { page ->
                presenter(
                    page = page,
                ).show(fire(AlertKind.NO_DATA), settings, silent = false, who = null, relaxedMin = 0, now = now.epochSecond)
                assertNull("the glucose notification's, as ever", separate(AlertGroup.NO_DATA))
                posted().also { assertTrue(comesDown(it)) }
            }
        assertEquals(heard(rings[0]), heard(rings[1]))
        val ended =
            listOf(false, true).map { page ->
                presenter(page = page).showSensorEnded("Ana", sure = true, alarm = true, silent = false)
                nm.activeNotifications.single { it.id == NotificationIds.SENSOR_ENDED_THERE }.notification
            }
        assertEquals("the time it was posted at", ended[0].`when`, ended[1].`when`)
        assertEquals(heard(ended[0]), heard(ended[1]))
    }

    @Test fun `a watch gets its alerts as ever, and an update is no ring, page or not`() {
        presenter(watch = true, page = true)
            .show(fire(AlertKind.LOW), alarmSettings, silent = false, who = null, relaxedMin = 0, now = now.epochSecond)
        assertEquals("the reading's time", (now.epochSecond - 30) * 1000, separate()!!.`when`)
        nm.cancelAll()
        presenter(page = true).show(fire(AlertKind.LOW), alarmSettings, silent = true, who = null, relaxedMin = 0)
        assertNull(separate())
    }

    @Test fun `a page that can't be asked leaves the ring as it is`() {
        val p =
            GlucoseAlertPresenter(
                AlertNotifier(ctx),
                live,
                watch = { false },
                clock = { elapsed },
                canFullScreen = { true },
                onPage = { error("gone") },
                later = { _, run -> later += run },
            )
        p.show(fire(AlertKind.LOW), alarmSettings, silent = false, who = null, relaxedMin = 0, now = now.epochSecond)
        assertTrue(comesDown(separate()!!))
    }

    @Test fun `without full screen an alarm-level ring is the glucose notification's`() {
        serviceShows()
        presenter(fullScreen = false).show(fire(AlertKind.LOW), alarmSettings, silent = false, who = null, relaxedMin = 0)
        assertNull(separate())
        assertEquals(AlertChannels.id(ctx, AlertKind.LOW, true), posted().channelId)
        assertTrue(ringing(posted()))
    }

    @Test fun `a mute or a swipe of the full-screen ring takes its own notification away at once`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW, id = "a"), alarmSettings, silent = false, who = null, relaxedMin = 0)
        p.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, now.epochSecond + 1800, alarmSettings, now.epochSecond)
        assertNull("the mute stops its sound", separate())

        p.show(fire(AlertKind.LOW, id = "b"), alarmSettings, silent = false, who = null, relaxedMin = 0)
        nm.cancel(AlertNotifier.idOf(AlertGroup.LEVEL)) // the swipe of its own notification
        p.swiped(AlertKind.LOW, "b") // what TIDY does
        assertTrue("seen: the glucose notification drops it too", titles(posted()).isEmpty())
        later.toList().forEach { it() }
        assertNull(separate())
    }

    /** The owner, 2026-11-15: the glucose notification sank to the bottom of the shade; with an alert up too it can't. */
    @Test fun `with an alert up it stays first in the shade, ringing, in its ring window, silent and drawn`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        assertTrue("the ring", firstInShade(posted()))
        val content = LiveNotificationContent.from(state(61), now, LiveNotification::face, NotificationPrefs(chip = false))
        assertTrue("in the ring window", firstInShade(live.build(content, now)))
        p.show(fire(AlertKind.LOW), settings, silent = true, who = null, relaxedMin = 0)
        assertTrue("silent", firstInShade(live.build(content, now)))
        val frame = CardFrame(state(), emptyList(), GraphConfig(), dark = false)
        assertTrue("the card ringing", firstInShade(live.build(content, now, frame, LiveNotification.Mode.RING)))
        assertTrue("the card in the range colour", firstInShade(live.build(content.copy(colorize = true), now, frame)))
    }

    @Test fun `a silent show is the alert on the silent channel`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = true, who = null, relaxedMin = 0)
        val n = live.build(LiveNotificationContent.from(state(), now, LiveNotification::face, NotificationPrefs(chip = false)), now)
        assertEquals(Channels.GLUCOSE, n.channelId)
        assertFalse(ringing(n))
        assertHeadline(R.string.alert_headline_low, n)
        assertNull(n.fullScreenIntent)
    }

    @Test fun `the swipe answers the alert, hides it until the next ring and comes back silent`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val delete = shadowOf(posted().deleteIntent).savedIntent
        assertEquals(AlertActionReceiver.TIDY, delete.action)
        assertEquals("low", delete.getStringExtra(AlertActionReceiver.KIND))
        assertEquals("e-low", delete.getStringExtra(AlertActionReceiver.FIRING))
        assertTrue(delete.getBooleanExtra(AlertActionReceiver.GLUCOSE, false))

        nm.cancel(NotificationIds.GLUCOSE) // the swipe
        p.swiped(AlertKind.LOW, "e-low") // what TIDY does after the answer
        val back = posted()
        assertEquals("a re-post on the alert's channel would ring again", Channels.GLUCOSE, back.channelId)
        assertFalse(ringing(back))
        assertTrue("no alert part until the next ring", titles(back).isEmpty())
        assertFalse(p.isShowing(AlertGroup.LEVEL))

        // the swipe of an older firing doesn't hide a newer ring
        p.show(fire(AlertKind.LOW, id = "newer"), settings, silent = false, who = null, relaxedMin = 0)
        p.swiped(AlertKind.LOW, "e-low")
        assertHeadline(R.string.alert_headline_low, posted())
    }

    @Test fun `a muted side shows its note with only Treatment and Unmute, silently`() {
        serviceShows()
        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        p.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, now.epochSecond + 1800, settings, now.epochSecond)
        val n = posted()
        assertEquals("the mute stops the sound at once", Channels.GLUCOSE, n.channelId)
        assertFalse(ringing(n))
        assertEquals(listOf(label(R.string.alert_action_treatment), label(R.string.alert_action_unmute)), titles(n))
    }

    /**
     * Under the lock-screen widget (docs/17 › In Sukrara) the System UI module hides only a post the app marked: never
     * while an alert or a muted note is on the glucose notification (its ring, the ring window, the silent alert, the
     * mute's countdown and *Unmute*); once it goes the mark is back. The separate alerts are never marked.
     */
    @Test fun `the lock-screen mark is on only while no alert or muted note is on the glucose notification`() {
        val prefs = NotificationPrefs(chip = false, lockHide = true)
        val content = LiveNotificationContent.from(state(), now, LiveNotification::face, prefs)

        fun marked(n: Notification) = n.extras.getBoolean(LockHide.EXTRA, false)

        // a clear of a group that isn't ringing goes through the post gate: wait for it to land
        fun markedSoon(): Boolean {
            val until = System.currentTimeMillis() + 3_000
            while (!marked(posted()) && System.currentTimeMillis() < until) Thread.sleep(10)
            return marked(posted())
        }
        serviceShows(prefs)
        assertTrue("nothing but the value: marked", marked(posted()))
        assertFalse("the setting off", marked(live.build(content.copy(hideUnderWidget = false), now)))

        val p = presenter()
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        assertFalse("the ring", marked(posted()))
        assertFalse("a post in the ring window", marked(live.build(content, now)))
        p.show(fire(AlertKind.LOW), settings, silent = true, who = null, relaxedMin = 0)
        assertFalse("the alert, silent", marked(live.build(content, now)))
        p.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, now.epochSecond + 1800, settings, now.epochSecond)
        assertFalse("the muted note: its countdown and Unmute", marked(posted()))
        p.clear(AlertGroup.LEVEL)
        assertTrue("back in range: marked again", markedSoon())

        p.show(fire(AlertKind.LOW, id = "b"), settings, silent = false, who = null, relaxedMin = 0)
        nm.cancel(NotificationIds.GLUCOSE) // the swipe
        p.swiped(AlertKind.LOW, "b")
        assertTrue("seen with the swipe: marked again", markedSoon())

        val watch = presenter(watch = true)
        watch.show(fire(AlertKind.LOW, id = "c"), settings, silent = false, who = null, relaxedMin = 0)
        assertFalse("a separate alert is never marked", marked(separate()!!))
    }

    @Test fun `two groups ringing on one reading, the one that must be heard stays in front and keeps its channel`() {
        serviceShows()
        val p = presenter(fullScreen = false)
        val s = settings.withRule(AlertKind.FALLING_FAST, settings.rule(AlertKind.FALLING_FAST).copy(on = true))
        // the runtime's ring order: the very low (alarm-level) first, falling fast right after
        p.show(fire(AlertKind.VERY_LOW, mgdl = 50), s, silent = false, who = null, relaxedMin = 0)
        p.show(fire(AlertKind.FALLING_FAST, mgdl = 50), s, silent = false, who = null, relaxedMin = 0)
        // the line comes with the next post through the gate
        val until = System.currentTimeMillis() + 3_000
        while (posted().extras.getCharSequence(Notification.EXTRA_TEXT) == null && System.currentTimeMillis() < until) Thread.sleep(10)
        val n = posted()
        assertFalse("no second ring: Android would mute it anyway", ringing(n))
        assertEquals(
            "the alarm's channel: its volume and its Do Not Disturb pass",
            AlertChannels.id(ctx, AlertKind.VERY_LOW, true),
            n.channelId,
        )
        assertHeadline(R.string.alert_headline_very_low, n)
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains(label(R.string.alert_headline_falling_fast)))
        assertEquals("still one notification", 1, nm.activeNotifications.size)
    }

    @Test fun `two groups, a later ring in front and the other a line`() {
        serviceShows()
        val p = presenter()
        val s = settings.withRule(AlertKind.FALLING_FAST, settings.rule(AlertKind.FALLING_FAST).copy(on = true))
        p.show(fire(AlertKind.LOW), s, silent = false, who = null, relaxedMin = 0)
        elapsed += LiveNotification.RING_WINDOW_MS
        p.show(fire(AlertKind.FALLING_FAST), s, silent = false, who = null, relaxedMin = 0)
        val n = posted()
        assertEquals(AlertChannels.id(ctx, AlertKind.FALLING_FAST, false), n.channelId)
        assertTrue(ringing(n))
        assertHeadline(R.string.alert_headline_falling_fast, n)
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains(label(R.string.alert_headline_low)))
    }

    /** The card's pictures aren't drawn while the screen is off (a ring at night) or when drawing fails: text then. */
    @Test fun `the card without its pictures still says the value with the alert`() {
        serviceShows()
        presenter(fullScreen = false).show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val content = LiveNotificationContent.from(state(), now, LiveNotification::face, NotificationPrefs(chip = false))
        assertEquals(LiveNotificationContent.Layout.CARD, content.layout)
        val t = title(live.build(content, now, frame = null, LiveNotification.Mode.RING))
        assertTrue(t, t.startsWith("62 "))
        assertTrue(t, t.contains(label(R.string.alert_headline_low)))
    }

    @Test fun `the Live Update says the alert and the value without a unit`() {
        serviceShows(NotificationPrefs(chip = true, promotionAllowed = true))
        presenter().show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val t = title(posted())
        assertTrue(t, t.startsWith("62 "))
        assertTrue(t, t.contains(label(R.string.alert_headline_low)))
        assertFalse("no unit anywhere", t.contains("mg/dL"))
    }

    @Test fun `Separate alert notifications make the alert a notification of its own and the glucose one carries none`() {
        serviceShows()
        val p = presenter(watch = true)
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val alert = nm.activeNotifications.firstOrNull { it.id == AlertNotifier.idOf(AlertGroup.LEVEL) }?.notification
        assertNotNull("the watch gets a separate notification", alert)
        assertEquals(label(R.string.alert_headline_low), title(alert!!))
        assertEquals(
            listOf(label(R.string.alert_action_treatment), label(R.string.alert_action_remind_less), label(R.string.alert_action_mute)),
            titles(alert),
        )
        val g = posted()
        assertEquals(Channels.GLUCOSE, g.channelId)
        assertTrue("no alert context on the glucose notification", titles(g).isEmpty())
    }

    /**
     * The person turned the glucose notification's channel off: Android drops every post on it, so a ring would stay
     * as it rang (never updated, muted or cleared). The alerts are notifications of their own then, and what is up
     * moves there at once.
     */
    @Test fun `with the glucose channel turned off the alerts are notifications of their own`() {
        serviceShows()
        val p =
            GlucoseAlertPresenter(
                AlertNotifier(ctx, canLog = { true }),
                live,
                watch = { !live.canCarry() },
                clock = { elapsed },
                canFullScreen = { false },
                later = { _, run -> later += run },
            )
        p.show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        assertTrue(live.canCarry())
        assertNull(separate())

        nm.deleteNotificationChannel(Channels.GLUCOSE)
        nm.createNotificationChannel(NotificationChannel(Channels.GLUCOSE, "Glucose", NotificationManager.IMPORTANCE_NONE))
        assertFalse(live.canCarry())
        // the runtime's next look (a reading) finds it up, as a notification of its own
        assertTrue(p.isShowing(AlertGroup.LEVEL))
        val own = separate()
        assertNotNull("moved at once", own)
        assertEquals(label(R.string.alert_headline_low), title(own!!))
        assertEquals("silently: it already rang", Notification.GROUP_ALERT_SUMMARY, own.groupAlertBehavior)
    }

    /** 0.x crash on the emulator: a RemoteViews call a TextView refuses kills the foreground service. */
    @Test fun `the card with an alert inflates its views as System UI does`() {
        val content = LiveNotificationContent.from(state(), now, LiveNotification::face, NotificationPrefs(chip = false))
        val frame = CardFrame(state(), emptyList(), GraphConfig(), dark = true)
        firstPost(content, frame = frame)
        presenter().show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val n = live.build(content, now, frame, LiveNotification.Mode.RING)
        val parent = FrameLayout(ctx)
        for (views in listOfNotNull(n.contentView, n.bigContentView, n.headsUpContentView)) views.apply(ctx, parent)
        assertNotNull("the card with the graph", n.bigContentView)
        assertNotNull("the heads-up with the alert's title", n.headsUpContentView)
    }

    /** #452: a floating alert can give the view the whole width and clip it to the rounded window after measuring. */
    @Test
    @Config(qualifiers = "w400dp-h800dp-xhdpi")
    fun `the heads-up fits even without the system icon column and insets`() = checkHeadsUp()

    @Test
    @Config(qualifiers = "es-w400dp-h800dp-xhdpi", fontScale = 2f)
    fun `a larger alert headline leaves room for the reading and its time`() = checkHeadsUp()

    private fun checkHeadsUp() {
        val reading = Reading(now.minusSeconds(210), 240, 0.8, SourceId.Libre3)
        val high = state(240).copy(latest = reading, recent = listOf(reading))
        val content = LiveNotificationContent.from(high, now, LiveNotification::face, NotificationPrefs(chip = false))
        firstPost(content, frame = CardFrame(high, emptyList(), GraphConfig(), dark = false))
        presenter().show(fire(AlertKind.HIGH, 240).copy(treated = 2), settings, silent = false, who = null, relaxedMin = 0)
        val view = checkNotNull(posted().headsUpContentView).apply(ctx, FrameLayout(ctx))
        val title = view.findViewById<TextView>(R.id.monitor_notif_title)
        val header = view.findViewById<ImageView>(R.id.monitor_notif_header)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, title.importantForAccessibility)
        assertTrue(header.contentDescription.toString().startsWith("${title.text}. "))
        assertNotNull(header.drawable)
        val density = ctx.resources.displayMetrics.density
        for (width in listOf(372, 224)) {
            // A wide, unpadded pop-up measured before clipping, or the narrower column inside Android's template.
            val limit = ((if (width == 372) 88 else 80) * density).toInt()
            val height = if (width == 372) MeasureSpec.UNSPECIFIED else MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
            view.measure(MeasureSpec.makeMeasureSpec((width * density).toInt(), MeasureSpec.EXACTLY), height)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            assertTrue("heads-up at ${width}dp needs ${view.height / density}dp", view.height <= limit)
            assertTrue(title.text.isNotEmpty() && title.bottom <= header.top)
            assertTrue(title.left > 0 && title.left == header.left)
            assertTrue(header.right < view.width && header.bottom < view.height)
            assertTrue("the row at ${width}dp is only ${header.height / density}dp", header.height >= 32 * density)
        }
    }

    /** The owner, 2026-11-15: a high rang as plain text and turned into the card 10 s later (the screen was off). */
    @Test fun `a ring with the screen off is the card from the start`() {
        shadowOf(ctx.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        val content = LiveNotificationContent.from(state(), now, LiveNotification::face, NotificationPrefs(chip = false))
        val frame = CardFrame(state(), emptyList(), GraphConfig(), dark = true)
        assertNull("an update with the screen off draws nothing", live.build(content, now, frame).bigContentView)
        presenter().show(fire(AlertKind.LOW), settings, silent = false, who = null, relaxedMin = 0)
        val n = live.build(content, now, frame, LiveNotification.Mode.RING)
        assertNotNull("the card with the graph", n.bigContentView)
        assertNotNull("the heads-up with the alert's title", n.headsUpContentView)
    }

    @Test fun `the plain stand-in stays a notification of its own`() {
        serviceShows()
        presenter().showPlain(fire(AlertKind.LOW), settings, silent = false, who = null)
        assertNotNull(nm.activeNotifications.firstOrNull { it.id == AlertNotifier.idOf(AlertGroup.LEVEL) })
        assertEquals(
            listOf(label(R.string.monitor_action_open_app)),
            titles(
                nm.activeNotifications
                    .first {
                        it.id ==
                            AlertNotifier.idOf(AlertGroup.LEVEL)
                    }.notification,
            ),
        )
    }
}
