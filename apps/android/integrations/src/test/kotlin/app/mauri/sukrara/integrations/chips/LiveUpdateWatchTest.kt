// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.chips

import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.ChipHide
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.integrations.minimed.ListenerAccess
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    private companion object {
        const val MAPS = "com.example.maps"
    }
}
