// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** #315: MiniMed's posts are read on a looper of their own; an error thrown there ends the process, at every post again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class MiniMedFeedTest {
    @Test
    fun `a post that can't be read never stops the next one`() {
        val next = CountDownLatch(1)
        MiniMedFeed.post { error("a layout nothing expected") }
        MiniMedFeed.post { next.countDown() }
        shadowOf(MiniMedFeed.handler.looper).idle()
        assertTrue(next.await(5, TimeUnit.SECONDS))
        assertTrue(MiniMedFeed.handler.looper.thread.isAlive)
    }
}
