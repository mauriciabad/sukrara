// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.WristRings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One ring, one way to the watch (docs/68): what [AlertNotifier] posts when Sukrara there takes it, and when it gives it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WristRingPostTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val asked = mutableListOf<Pair<String, Boolean>>()
    private var takes = true
    private var locked = true
    private val notifier =
        AlertNotifier(
            ctx,
            locked = { locked },
            wrist =
                WristRings { kind, l, _ ->
                    asked += kind to l
                    takes
                },
        )
    private val now = 1_763_000_000L
    private val low = Firing(AlertKind.LOW, "e", 1, AlertReading(now, 62, -1.0), 70.0, now)

    private val up: Notification get() = nm.activeNotifications.single { it.id == AlertNotifier.idOf(low.kind.group) }.notification
    private val phoneOnly get() = up.flags and Notification.FLAG_LOCAL_ONLY != 0

    private fun ring(silent: Boolean = false) = notifier.show(low, AlertSettings(), silent, null, 0, now)

    @Test
    fun aRingTheWatchsAppTakesIsForThePhoneOnlyAndComesBackWithoutASound() {
        ring()
        assertTrue(phoneOnly)
        val title = up.extras.getCharSequence(Notification.EXTRA_TITLE)
        assertTrue(notifier.toWatch(AlertKind.LOW))
        assertFalse(phoneOnly)
        assertEquals("the same alert", title, up.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("no second sound here", Notification.GROUP_ALERT_SUMMARY, up.groupAlertBehavior)
        assertEquals("nor the page again", null, up.fullScreenIntent)
    }

    /** The watch comes back after a reading: what it is given then has its own buttons, as the ring had. */
    @Test
    fun aRingGivenBackAfterAReadingHasTheWatchsButtons() {
        val n =
            AlertNotifier(
                ctx,
                locked = { true },
                watchReads = { true },
                wrist = WristRings { _, _, _ -> true },
            )

        fun onTheWatch() = Notification.WearableExtender(up).actions.map { it.title.toString() }
        n.show(low, AlertSettings(), false, null, 0, now)
        val rung = onTheWatch()
        assertEquals(listOf("Mute 30 min", "Mute 1 h", "Remind less"), rung)
        n.show(low, AlertSettings(), true, null, 0, now + 60)
        assertTrue(n.toWatch(AlertKind.LOW))
        assertFalse(phoneOnly)
        assertEquals(rung, onTheWatch())
    }

    @Test
    fun aRingItDoesntTakeAndAPostWithoutSoundAreAsEver() {
        takes = false
        ring()
        assertFalse(phoneOnly)
        locked = false
        ring()
        assertEquals(listOf("low" to true, "low" to false), asked)
        ring(silent = true)
        assertEquals("only a ring asks", 2, asked.size)
    }

    @Test
    fun oneThatIsOverIsNotBroughtBack() {
        ring()
        nm.cancelAll()
        assertFalse(notifier.toWatch(AlertKind.LOW))
        assertEquals(0, nm.activeNotifications.size)
    }

    /** Android's list is behind for a moment (#427): what is over or muted may still be on it. */
    @Test
    fun whatWasMutedOrClearedStaysSoWhateverAndroidStillLists() {
        ring()
        val before = up
        val id = AlertNotifier.idOf(low.kind.group)
        notifier.showMuted(low.kind.group, Side.LOW, low.kind, now + 1800, AlertSettings(), now)
        val note = up.extras.getCharSequence(Notification.EXTRA_TITLE)
        assertFalse(notifier.toWatch(AlertKind.LOW))
        assertEquals("the note stays", note, up.extras.getCharSequence(Notification.EXTRA_TITLE))
        notifier.clear(low.kind.group)
        nm.notify(id, before)
        assertFalse(notifier.toWatch(AlertKind.LOW))
        assertTrue("never told anew", phoneOnly)
    }

    /** A watch can give a ring back before its notification is up: the last ring's is no stand-in for it. */
    @Test
    fun aRingGivenBackBeforeItIsUpIsStillForTheWatchAfterwards() {
        ring()
        var early: Boolean? = null
        lateinit var n: AlertNotifier
        n =
            AlertNotifier(
                ctx,
                locked = { true },
                wrist =
                    WristRings { _, _, _ ->
                        early = n.toWatch(AlertKind.LOW)
                        true
                    },
            )
        n.show(low, AlertSettings(), false, null, 0, now)
        assertEquals(false, early)
        assertTrue(phoneOnly)
        assertTrue("a moment later", n.toWatch(AlertKind.LOW))
        assertFalse(phoneOnly)
    }

    /** By Do Not Disturb or its channel, never by silent mode. The person's choices are read once, for the phone's own ring and for the wrist. */
    @Test
    fun aRingThePersonKeepsSilentHereIsSaidToBeQuiet() {
        val phone = FakeRingPhone()
        var reads = 0
        val quiet = mutableListOf<Boolean>()
        val n =
            AlertNotifier(
                ctx,
                RingProof(phone, clock = { 0 }),
                locked = { true },
                wrist = WristRings { _, _, q -> quiet.add(q) },
            )

        fun rings(
            sounds: Boolean,
            vibrates: Boolean,
            silenced: Boolean = !sounds && !vibrates,
        ) {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds, vibrates, silenced = silenced).also { reads++ } }
            n.show(low, AlertSettings(), false, null, 0, now)
        }
        rings(sounds = true, vibrates = true)
        rings(sounds = false, vibrates = true)
        rings(sounds = false, vibrates = false, silenced = false)
        rings(sounds = false, vibrates = false)
        assertEquals("one that only vibrates is felt, and one of silent mode is for the wrist", listOf(false, false, false, true), quiet)
        assertEquals("the phone's ring waits for no second read", 4, reads)
        assertTrue("and asked later", n.quiet(AlertKind.LOW, alarm = false))
        n.showPlain(low, AlertSettings(), false, null)
        assertTrue("its plain stand-in too", quiet.last())
        phone.chosen = { _, _ -> error("Android doesn't say") }
        n.show(low, AlertSettings(), false, null, 0, now)
        assertFalse("then it rings", quiet.last() || n.quiet(AlertKind.LOW, alarm = false))
    }

    @Test
    fun aFaultThereNeverStopsTheRing() {
        val n = AlertNotifier(ctx, locked = { true }, wrist = WristRings { _, _, _ -> error("x") })
        n.show(low, AlertSettings(), false, null, 0, now)
        assertFalse(phoneOnly)
    }
}
