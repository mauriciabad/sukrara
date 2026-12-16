// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.app.Activity
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * What a crash leaves behind (#312): Sukrara always tries again by itself, the page only where the person is looking, the
 * notification from the third on, and nothing that decides whether Sukrara starts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StartGuardTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private var ended = 0

    @Before
    fun channels() = Channels.create(app)

    private fun crash() = StartGuard.crashed(app) { ended++ }

    private fun notice() = shadowOf(nm).getNotification(NotificationIds.KEEPS_STOPPING)

    @Test
    fun `one crash is Android's, and Sukrara tries again by itself`() {
        assertFalse("Android's own handling goes on", crash())
        assertEquals(0, ended)
        assertNotNull(shadowOf(alarms).peekNextScheduledAlarm())
        assertNull(notice())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `again in the background it ends quietly, and the third time the notification says so`() {
        crash()
        assertTrue(crash())
        assertEquals(1, ended)
        assertNull("nobody is looking: no page over what the person does", shadowOf(app).nextStartedActivity)
        assertNull(notice())
        crash()
        assertNotNull(notice())
        assertEquals(2, ended)
        assertNotNull("and it goes on trying", shadowOf(alarms).peekNextScheduledAlarm())
    }

    @Test
    fun `with Sukrara in front the page opens at the second`() {
        StartGuard.watch(app)
        val screen = Robolectric.buildActivity(Activity::class.java).setup()
        crash()
        assertNull(shadowOf(app).nextStartedActivity)
        crash()
        val page = checkNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(HelpActivity.ACTION_CANNOT_OPEN, page.action)
        assertEquals(HelpActivity::class.java.name, page.component?.className)
        screen.pause().stop().destroy()
    }

    @Test
    fun `working again takes the notification away and starts the count over`() {
        repeat(3) { crash() }
        // asked from the help process, with Sukrara's own gone
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(emptyList())
        assertTrue(StartGuard.stopping(app))
        StartGuard.works(app)
        assertFalse(StartGuard.stopping(app))
        assertNull(notice())
        assertFalse("the next one is a first one again", crash())
    }

    /** The icon's shortcut and App info right after it came back, before it counts as working: Sukrara opens, not the page. */
    @Test
    fun `while it runs nobody is told that it can't open`() {
        repeat(3) { crash() }
        val running = ActivityManager.RunningAppProcessInfo(app.packageName, 1, null)
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(listOf(running))
        assertFalse(StartGuard.stopping(app))
    }

    /** The crash page left open: it gives way only to a Sukrara that really came back, never to one that just crashed. */
    @Test
    fun `it is mended once it runs and its last crash is past`() {
        val manager = shadowOf(app.getSystemService(ActivityManager::class.java))
        manager.setProcesses(listOf(ActivityManager.RunningAppProcessInfo(app.packageName, 1, null)))
        repeat(3) { crash() }
        assertFalse("still ending", StartGuard.mended(app))
        StartGuard.count(app).clear()
        StartGuard.count(app).add(Instant.now().minusSeconds(60))
        assertTrue(StartGuard.mended(app))
        manager.setProcesses(emptyList())
        assertFalse("gone", StartGuard.mended(app))
    }

    /** A process Android had started for the service, with the icon tapped meanwhile. */
    @Test
    fun `a tap counts as looking, whatever the process was started for`() {
        val top = ActivityManager.RunningAppProcessInfo(app.packageName, android.os.Process.myPid(), null)
        top.importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(listOf(top))
        repeat(2) { crash() }
        assertEquals(HelpActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }

    /** A fault in here must leave what there was before it: Android's own handling. */
    @Test
    fun `a guard that fails leaves the crash to Android`() {
        // a plain file where its folder goes: nothing can be counted
        val dir = CrashRecord.dir(app)
        dir.deleteRecursively()
        dir.parentFile?.mkdirs()
        dir.writeText("")
        repeat(3) { assertFalse(crash()) }
        assertEquals(0, ended)
        assertFalse(StartGuard.stopping(app))
        dir.delete()
    }
}
