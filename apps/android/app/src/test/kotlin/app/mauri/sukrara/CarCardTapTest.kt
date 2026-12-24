// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.OpenedByPersonActivity.Companion.isByItself
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.monitor.notify.AppActivities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A tap on *Sukrara's card* in the car opens Sukrara *by itself*, which answers no alert (contracts/alerts/SPEC.md §4), and never
 * lends that mark to an intent of a notification or a widget: a tap on an alert must still answer it (#366, #372).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = Application::class)
class CarCardTapTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun saved(pending: PendingIntent): Intent = shadowOf(pending).savedIntent

    @Test fun `the car's tap opens the glucose, by itself`() {
        val intent = saved(carCardTap(app))
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(NavTargets.ACTION_GLUCOSE, intent.action)
        assertTrue(intent.isByItself)
    }

    @Test fun `no other intent that opens Sukrara gets the mark, before or after`() {
        val own = Intent(app, MainActivity::class.java)
        val others =
            listOf(
                // the glucose notification's, the alerts', the monitoring notices' and the widgets' (AppActivities, by any request code)
                AppActivities.launch(app),
                AppActivities.launch(app).setAction(NavTargets.ACTION_GLUCOSE),
                Intent(own).setAction(NavTargets.ACTION_GLUCOSE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(own).setAction(NavTargets.ACTION_ABOUT_PAGE),
                Intent(own).setAction(NavTargets.ACTION_INFUSION_SET),
                own,
            )
        val flags = listOf(PendingIntent.FLAG_IMMUTABLE, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun check() {
            for (i in others) {
                for (f in flags) {
                    val theirs = PendingIntent.getActivity(app, 0, i, f)
                    assertFalse("$i", saved(theirs).isByItself)
                    assertNotEquals("$i", theirs, carCardTap(app))
                }
            }
        }
        check()
        repeat(2) { carCardTap(app) }
        check()
        assertTrue("nor did theirs take it from ours", saved(carCardTap(app)).isByItself)
    }
}
