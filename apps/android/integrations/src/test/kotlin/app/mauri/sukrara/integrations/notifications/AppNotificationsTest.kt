// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** #315: the posts are read on a looper of their own; an error thrown there ends the process, at every post again. */
@RunWith(RobolectricTestRunner::class)
class AppNotificationsTest {
    @Test
    fun `a post that can't be read never stops the next one`() {
        val next = CountDownLatch(1)
        AppNotifications.post { error("a layout nothing expected") }
        AppNotifications.post { next.countDown() }
        shadowOf(AppNotifications.handler.looper).idle()
        assertTrue(next.await(5, TimeUnit.SECONDS))
        assertTrue(AppNotifications.handler.looper.thread.isAlive)
    }
}
