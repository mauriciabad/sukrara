// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.integrations.garmin.NotLogged
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** *Not logged from your watch*: where its tap leads whoever has a Pebble, a Garmin or both. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NotLoggedNoticeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-12-26T10:00:00Z")
    private val pebbles = NotLogged("a", "rapid", "4.5", now.epochSecond - 7200, WatchKind.Pebble)
    private val garmins = NotLogged("b", "carbs", "30", now.epochSecond - 3600, WatchKind.Garmin)

    @Before fun channels() = Channels.create(context)

    /** The page that a tap on the notification opens, as the activity and the navigation read it. */
    private fun tap(
        all: List<NotLogged>,
        last: NotLogged,
        pebbleShown: Boolean = true,
    ): AppRoute {
        NotLoggedNotice.show(context, all, now, last)
        val nm = context.getSystemService(NotificationManager::class.java)
        val n = checkNotNull(shadowOf(nm).getNotification(NotificationIds.WATCH_NOT_LOGGED))
        val tapped = shadowOf(n.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, tapped.component?.className)
        assertTrue("a person's tap", tapped.getBooleanExtra(NavTargets.EXTRA_BY_PERSON, false))
        return watchPage(checkNotNull(askedWatch(tapped)), pebbleShown)
    }

    @Test
    fun `with only a Pebble its tap opens the Pebble page`() = assertEquals(PebbleRoute, tap(listOf(pebbles), pebbles))

    @Test
    fun `with only a Garmin its tap opens the Garmin page, whether this version has Pebble's or not`() {
        assertEquals(GarminRoute, tap(listOf(garmins), garmins))
        assertEquals(GarminRoute, tap(listOf(garmins), garmins, pebbleShown = false))
    }

    /** One notification for both: each new one leads to the page of the watch that has just sent something, whatever was taken last. */
    @Test
    fun `with both its tap opens the page of the one that sent the last`() {
        val both = listOf(garmins, pebbles)
        assertEquals(PebbleRoute, tap(both, last = pebbles))
        assertEquals(GarminRoute, tap(both, last = garmins))
        assertEquals(PebbleRoute, tap(both, last = pebbles))
    }

    /** Pebble turned off since, in a version that only shows its page while it is on: the Garmin page has the same list. */
    @Test
    fun `where the Pebble page is gone its tap still finds the list`() =
        assertEquals(GarminRoute, tap(listOf(pebbles), pebbles, pebbleShown = false))

    @Test
    fun `nothing else asks for a watch's page`() {
        assertNull(askedWatch(null))
        assertNull(askedWatch(Intent(Intent.ACTION_VIEW, Uri.parse(PEBBLE_CONNECT_URL))))
        assertNull(askedWatch(Intent(NavTargets.ACTION_WATCH_PAGE)))
        assertNull(askedWatch(Intent(NavTargets.ACTION_WATCH_PAGE).putExtra(NavTargets.EXTRA_WATCH, "Casio")))
    }
}
