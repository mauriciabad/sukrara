// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.app.Notification
import android.os.Looper
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.integrations.dexcomapp.DexcomFeed
import app.mauri.sukrara.integrations.minimed.LoadedVocabulary
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import app.mauri.sukrara.integrations.minimed.MiniMedListener
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * #315: whenever a source wants the notification listener and the access is on, it ends up bound, in whatever order
 * Android and the sources speak. [System] is what Android does: an unbind asked for snoozes the listener without a word,
 * only a rebind wakes it, and an unbind of one that is snoozed already does nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ListenerKeeperTest {
    private class System {
        var access = true
        var snoozed = false

        /** The next requests Android loses. */
        var loses = 0
        var rebinds = 0
        var toggles = 0

        /** The listener bound now (each bind is another one), null = none. */
        var bound: Any? = null

        fun bind() {
            if (snoozed) return
            bindAnyway()
        }

        /** 10 s after an update Android binds it by itself, without looking at the snooze (`reregisterService`). */
        fun bindAnyway() {
            if (!access || bound != null) return
            bound = Any().also { AppNotifications.joined(it) {} }
        }

        /** The listener's own unbind, as [MiniMedListener] does it. */
        fun unbind() {
            val l = bound ?: return
            unbindForGood(::wake) {
                if (!snoozed) bound = null
                snoozed = true
            }
            // `requestUnbind()` hears nothing from then on, whatever Android did with it
            AppNotifications.left(l)
        }

        fun rebind() {
            rebinds++
            if (loses > 0) {
                loses--
                return
            }
            wake()
        }

        /** Android answers only for a snoozed listener. */
        private fun wake() {
            if (!snoozed) return
            snoozed = false
            bind()
        }

        fun toggle() {
            toggles++
            bind()
        }

        fun access(on: Boolean) {
            access = on
            if (on) return bind()
            val l = bound ?: return
            bound = null
            AppNotifications.left(l)
        }
    }

    private val system = System()
    private val miniMed = MutableStateFlow(false)
    private val omnipod = MutableStateFlow(false)

    private fun keeper() = ListenerKeeper({ system.access }, AppNotifications.connected, system::rebind, system::toggle)

    /** Both sources' keepers, and the listener that unbinds itself while neither wants it. */
    private fun TestScope.start(): List<ListenerKeeper> {
        val keepers = listOf(keeper() to miniMed, keeper() to omnipod)
        for ((k, wanted) in keepers) backgroundScope.launch { k.keep(wanted) }
        backgroundScope.launch {
            combine(miniMed, omnipod, AppNotifications.connected) { m, o, c -> c && !m && !o }.collect { if (it) system.unbind() }
        }
        runCurrent()
        return keepers.map { it.first }
    }

    private fun bound(why: String) {
        assertNotNull(why, system.bound)
        assertTrue(why, AppNotifications.connected.value)
    }

    @After
    fun tearDown() {
        system.bound?.let(AppNotifications::left)
        MiniMedFeed.wanted.value = null
        Omnipod5Feed.wanted.value = null
        DexcomFeed.wanted.value = null
    }

    /** The update from 0.25.0: no pump chosen at the start, then Omnipod 5; later MiniMed, and back. */
    @Test
    fun `nobody wants it, then each source in turn`() =
        runTest {
            system.bind()
            start()
            assertNull("unbound itself", system.bound)
            assertFalse("and the app knows", AppNotifications.connected.value)
            omnipod.value = true
            runCurrent()
            bound("Omnipod 5")
            omnipod.value = false
            runCurrent()
            assertNull(system.bound)
            miniMed.value = true
            runCurrent()
            bound("MiniMed")
            miniMed.value = false
            omnipod.value = true
            runCurrent()
            bound("one for the other")
        }

    /** The real update, on the emulator: bound and unbound, then bound again by Android 10 s later although snoozed. */
    @Test
    fun `bound again by the system while snoozed`() =
        runTest {
            system.bind()
            start()
            assertNull(system.bound)
            advanceTimeBy(10_000)
            system.bindAnyway()
            runCurrent()
            assertNull("unbound for good, not bound and deaf", system.bound)
            assertFalse(AppNotifications.connected.value)
            omnipod.value = true
            runCurrent()
            bound("Omnipod 5 chosen a minute later")
        }

    @Test
    fun `wanted again at once`() =
        runTest {
            omnipod.value = true
            system.bind()
            start()
            // off and on before the listener's unbind is through
            omnipod.value = false
            system.unbind()
            omnipod.value = true
            runCurrent()
            bound("after the unbind")
        }

    /** Android's goodbye for the old connection comes once the new one is there: it ends nothing. */
    @Test
    fun `a late goodbye of the listener before`() =
        runTest {
            system.bind()
            val old = system.bound!!
            start()
            omnipod.value = true
            runCurrent()
            bound("again")
            AppNotifications.left(old)
            bound("still")
            assertNotNull("its posts can be asked for", AppNotifications.reread)
            val asked = system.rebinds
            advanceTimeBy(600_000)
            assertEquals(asked, system.rebinds)
        }

    /** The snooze outlives the process: it starts with the access on and nobody bound. */
    @Test
    fun `a process that starts with it snoozed`() =
        runTest {
            system.snoozed = true
            omnipod.value = true
            start()
            bound("at the start")
        }

    @Test
    fun `a lost request is made again, without end and without hurry`() =
        runTest {
            system.snoozed = true
            system.loses = 1
            omnipod.value = true
            start()
            assertNull(system.bound)
            advanceTimeBy(5_000)
            bound("a few seconds late")

            system.unbind()
            system.loses = Int.MAX_VALUE
            system.snoozed = true
            system.rebinds = 0
            runCurrent()
            advanceTimeBy(3_600_000)
            assertTrue("${system.rebinds}", system.rebinds in 50..70)
            system.loses = 0
            advanceTimeBy(60_001)
            bound("an hour later")
        }

    /** The system ended it without a snooze (an update): a rebind does nothing then, the component toggle does. */
    @Test
    fun `never bound again by the system`() =
        runTest {
            omnipod.value = true
            start()
            assertNull(system.bound)
            advanceTimeBy(15_001)
            assertEquals(1, system.toggles)
            bound("toggled")
        }

    @Test
    fun `access taken away and given back`() =
        runTest {
            system.bind()
            val (_, k) = start()
            system.access(false)
            omnipod.value = true
            runCurrent()
            assertEquals("nothing to ask for", 0, system.rebinds)
            // given back while still snoozed: Android binds nothing by itself
            system.access(true)
            assertNull(system.bound)
            k.look()
            runCurrent()
            bound("the page came back")

            system.access(false)
            runCurrent()
            assertFalse(AppNotifications.connected.value)
            system.snoozed = true
            system.access(true)
            advanceTimeBy(30_001)
            bound("without a page")
        }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The real listener: Android calls nothing after [android.service.notification.NotificationListenerService.requestUnbind]. */
    @Test
    fun `the listener that unbinds itself says so, and connects again`() {
        MiniMedFeed.wanted.value = null
        Omnipod5Feed.wanted.value = null
        DexcomFeed.wanted.value = null
        val listener = Robolectric.buildService(MiniMedListener::class.java).create()
        listener.get().onListenerConnected()
        idle()
        assertTrue("not known yet whether it is wanted", AppNotifications.connected.value)
        MiniMedFeed.wanted.value = false
        Omnipod5Feed.wanted.value = false
        idle()
        assertTrue("not known yet of the third reader", AppNotifications.connected.value)
        DexcomFeed.wanted.value = false
        idle()
        assertFalse(AppNotifications.connected.value)
        assertNull(AppNotifications.reread)

        // bound again, the same service or another one
        Omnipod5Feed.wanted.value = true
        listener.get().onListenerConnected()
        idle()
        assertTrue(AppNotifications.connected.value)
        val next = Robolectric.buildService(MiniMedListener::class.java).create()
        next.get().onListenerConnected()
        listener.destroy()
        idle()
        assertTrue("the old one's end says nothing about the new one", AppNotifications.connected.value)
        next.destroy()
        assertFalse(AppNotifications.connected.value)
    }

    /** The phone restarted (or the post went while unbound): without this an old warm-up message kept no data quiet (#344). */
    @Test
    fun `at its connect a listener without MiniMed's status post says that it is gone`() {
        MiniMedFeed.wanted.value = true
        val said = mutableListOf<String>()
        MiniMedFeed.receiver =
            object : MiniMedFeed.Receiver {
                override fun posted(
                    pkg: String,
                    versionCode: Long,
                    snapshot: MiniMedSnapshot,
                    vocabulary: LoadedVocabulary,
                ) = Unit

                override fun alert(
                    pkg: String,
                    versionCode: Long,
                    key: String,
                    snapshot: MiniMedSnapshot,
                    vocabulary: LoadedVocabulary,
                ) = Unit

                override fun alertRemoved(key: String) = Unit

                override fun alertsShowing(keys: Set<String>) = Unit

                // this test's MiniMed isn't Medtronic's
                override fun refused(pkg: String) {
                    said += "there"
                }

                override fun removed() {
                    said += "gone"
                }

                override fun updated(pkg: String) = Unit
            }
        val listener = Robolectric.buildService(MiniMedListener::class.java).create()
        val pkg = MiniMedApp.known.first().id

        fun connect() {
            listener.get().onListenerConnected()
            idle()
            shadowOf(AppNotifications.handler.looper).idle()
        }

        fun post(
            id: Int,
            channel: String,
            ongoing: Boolean,
        ) = shadowOf(listener.get()).addActiveNotification(
            pkg,
            id,
            Notification
                .Builder(listener.get(), channel)
                .setSmallIcon(android.R.drawable.star_on)
                .setOngoing(ongoing)
                .build(),
        )
        try {
            connect()
            assertEquals(listOf("gone"), said)
            post(1, "ALERTS", ongoing = false)
            connect()
            assertEquals("a pump alert says nothing of it", listOf("gone", "gone"), said)
            post(2, "STATUS_CHANNEL_ID_1", ongoing = true)
            connect()
            assertEquals(listOf("gone", "gone", "there"), said)
        } finally {
            MiniMedFeed.receiver = null
            listener.destroy()
        }
    }
}
