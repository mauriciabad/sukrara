// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.chips

import android.app.Notification
import android.content.Context
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.ChipHide
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.integrations.minimed.ListenerAccess
import app.mauri.sukrara.integrations.minimed.LoadedVocabulary
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import app.mauri.sukrara.integrations.minimed.MiniMedListener
import app.mauri.sukrara.integrations.omnipod.Omnipod5App
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import kotlin.concurrent.thread

/** #345, #281: which other apps show a Live Update, and that nothing is looked at, or hidden, unless the person asked. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveUpdateWatchTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = InMemorySettingsRepository()
    private val connected = MutableStateFlow(true)
    private val seen = LiveUpdatesInMemory()

    private fun watch() = LiveUpdateWatch(context, ListenerAccess(context), settings, seen, connected)

    private fun note(change: Notification.() -> Unit = {}): Notification = Notification.Builder(context, "c").build().apply(change)

    private fun liveUpdate() = note { flags = flags or Notification.FLAG_PROMOTED_ONGOING }

    private fun call(type: Int) = note { extras.putInt(Notification.EXTRA_CALL_TYPE, type) }

    private fun post(
        pkg: String,
        n: Notification = liveUpdate(),
        id: Int = 1,
    ) = StatusBarNotification(pkg, pkg, id, null, 10_123, 0, 0, n, Process.myUserHandle(), 0L)

    private fun posted(sbn: StatusBarNotification) = LiveUpdatesFeed.posted(sbn, context.packageName)

    @After fun tearDown() {
        LiveUpdatesFeed.showing(emptyList(), context.packageName)
        LiveUpdatesFeed.wanted.value = null
        MiniMedFeed.wanted.value = null
        Omnipod5Feed.wanted.value = null
    }

    @Test fun `a promoted notification and a call going on have a chip, others don't`() {
        assertTrue(LiveUpdatesFeed.hasChip(liveUpdate()))
        assertTrue(LiveUpdatesFeed.hasChip(call(Notification.CallStyle.CALL_TYPE_ONGOING)))
        assertFalse(LiveUpdatesFeed.hasChip(call(Notification.CallStyle.CALL_TYPE_INCOMING)))
        assertFalse(LiveUpdatesFeed.hasChip(note { flags = flags or Notification.FLAG_ONGOING_EVENT }))
        assertFalse("asked for, not given", LiveUpdatesFeed.hasChip(note { extras.putBoolean("android.requestPromotedOngoing", true) }))
    }

    @Test fun `off, nothing is looked at or remembered`() =
        runTest {
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            posted(post(MAPS))
            runCurrent()
            assertTrue(LiveUpdatesFeed.live.value.isEmpty())
            assertTrue(
                seen.data
                    .first()
                    .apps
                    .isEmpty(),
            )
            assertEquals(ChipBeside.ALONE, w.beside.first())
        }

    @Test fun `on, the chip hides from an app's Live Update until its last one ends`() =
        runTest {
            settings.set(ChipHide.On, true)
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            posted(post(context.packageName))
            assertEquals("Sukrara's own", ChipBeside.ALONE, w.beside.first())
            posted(post(MAPS))
            posted(post(MAPS, id = 2))
            assertEquals(ChipBeside.HIDES, w.beside.first())
            LiveUpdatesFeed.removed(post(MAPS).key)
            assertEquals(ChipBeside.HIDES, w.beside.first())
            // the same notification, a plain one now
            posted(post(MAPS, note(), id = 2))
            assertEquals(ChipBeside.ALONE, w.beside.first())
            runCurrent()
            assertEquals(
                "kept for the page",
                listOf(MAPS),
                w.now
                    .first()
                    .apps
                    .map { it.pkg },
            )
        }

    @Test fun `without the listener the chip stays`() =
        runTest {
            settings.set(ChipHide.On, true)
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            posted(post(MAPS))
            connected.value = false
            assertEquals(ChipBeside.ALONE, w.beside.first())
            assertTrue(
                w.now
                    .first()
                    .showing
                    .isEmpty(),
            )
        }

    @Test fun `turned off, what showed is forgotten`() =
        runTest {
            settings.set(ChipHide.On, true)
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            posted(post(MAPS))
            settings.set(ChipHide.On, false)
            runCurrent()
            assertTrue(LiveUpdatesFeed.live.value.isEmpty())
            assertEquals(ChipBeside.ALONE, w.beside.first())
        }

    /** The apps the person turned off are their choice; any other comes back as it was. */
    @Test fun `turned off, the apps nobody chose anything for are forgotten`() =
        runTest {
            settings.set(ChipHide.On, true)
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            posted(post(MAPS))
            posted(post(PHONE))
            runCurrent()
            ChipHide.set(settings, PHONE, hides = false)
            settings.set(ChipHide.On, false)
            runCurrent()
            assertEquals(
                listOf(PHONE),
                w.now
                    .first()
                    .apps
                    .map { it.pkg },
            )
        }

    /** The page says what else stops with the access. */
    @Test fun `it says which pump app is read through the same access`() =
        runTest {
            val w = watch()
            assertNull(w.now.first().pump)
            Omnipod5Feed.wanted.value = true
            assertEquals(PumpSystem.Omnipod5, w.now.first().pump)
            Omnipod5Feed.wanted.value = false
            MiniMedFeed.wanted.value = true
            assertEquals(PumpSystem.MiniMed, w.now.first().pump)
        }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The listener as Android binds it, with [showing] up already. */
    private fun bound(vararg showing: StatusBarNotification): ServiceController<MiniMedListener> {
        val listener = Robolectric.buildService(MiniMedListener::class.java).create()
        showing.forEach { shadowOf(listener.get()).addActiveNotification(it) }
        listener.get().onListenerConnected()
        idle()
        return listener
    }

    /** From Android's callbacks to the chip and back: nothing else brings it back when the other app ends its Live Update. */
    @Test fun `the listener tells of a Live Update from its start to its end`() =
        runTest {
            settings.set(ChipHide.On, true)
            val w = watch()
            w.start(backgroundScope)
            runCurrent()
            val calling = post(PHONE, call(Notification.CallStyle.CALL_TYPE_ONGOING))
            val listener = bound(calling)
            try {
                assertEquals("one that was up before", ChipBeside.HIDES, w.beside.first())
                listener.get().onNotificationRemoved(calling)
                assertEquals(ChipBeside.ALONE, w.beside.first())
                listener.get().onNotificationPosted(post(MAPS))
                assertEquals(ChipBeside.HIDES, w.beside.first())
                listener.get().onNotificationRemoved(post(MAPS))
                assertEquals(ChipBeside.ALONE, w.beside.first())
            } finally {
                listener.destroy()
            }
        }

    /** The option turned on with the listener bound for a pump: its posts are asked for on the app's threads. */
    @Test fun `what shows is read on the main thread, whoever asks`() {
        val maps = post(MAPS)
        val listener = bound(maps)
        try {
            LiveUpdatesFeed.wanted.value = true
            thread { MiniMedFeed.reread!!.invoke() }.join()
            assertTrue("a list read there could be written after Maps ended", LiveUpdatesFeed.live.value.isEmpty())
            idle()
            assertEquals(mapOf(maps.key to MAPS), LiveUpdatesFeed.live.value)
        } finally {
            listener.destroy()
        }
    }

    /** *Hide the chip* binds the listener on phones where Sukrara reads no pump: what those apps say isn't its business then. */
    @Test fun `a pump app's notification is read only while it is the pump`() {
        val read = mutableListOf<String>()
        Omnipod5Feed.receiver =
            object : Omnipod5Feed.Receiver {
                override fun posted(
                    pkg: String,
                    key: String,
                    post: Omnipod5Post,
                ) {
                    read += pkg
                }

                override fun removed(key: String) = Unit

                override fun showing(keys: Set<String>) = Unit
            }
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

                // this test's MiniMed isn't Medtronic's: being asked about it is as far as a post of it gets
                override fun refused(pkg: String) {
                    read += pkg
                }

                override fun removed() = Unit

                override fun updated(pkg: String) = Unit
            }
        LiveUpdatesFeed.wanted.value = true
        val miniMed = MiniMedApp.packages.first()
        val omnipod = Omnipod5App.PACKAGE
        val listener = bound(post(miniMed, ongoing()), post(omnipod, ongoing()))

        fun asked(): List<String> {
            MiniMedFeed.reread!!.invoke()
            idle()
            shadowOf(MiniMedFeed.handler.looper).idle()
            return read.toList().also { read.clear() }
        }
        try {
            assertEquals(emptyList<String>(), asked())
            MiniMedFeed.wanted.value = true
            assertEquals(listOf(miniMed), asked())
            MiniMedFeed.wanted.value = false
            Omnipod5Feed.wanted.value = true
            assertEquals(listOf(omnipod), asked())
        } finally {
            Omnipod5Feed.receiver = null
            MiniMedFeed.receiver = null
            listener.destroy()
        }
    }

    private fun ongoing() = note { flags = flags or Notification.FLAG_ONGOING_EVENT }

    private companion object {
        const val PHONE = "com.example.phone"
        const val MAPS = "com.example.maps"
    }
}
