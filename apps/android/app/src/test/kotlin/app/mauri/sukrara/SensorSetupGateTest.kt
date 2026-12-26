// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.OpenedByPersonActivity.Companion.isByItself
import app.mauri.sukrara.OpenedByPersonActivity.Companion.isByPerson
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.pairing.Pairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** Only Sukrara's own PendingIntents open the new-sensor flow; another app's intent to the main activity just opens it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SensorSetupGateTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val main = ComponentName(app.packageName, MainActivity::class.java.name)

    @Test fun `another app's intent with the action is ignored`() {
        val external =
            Intent(NavTargets.ACTION_SENSOR_SETUP)
                .setComponent(main)
                .putExtra(NavTargets.EXTRA_FROM_SENSOR_TAP, true)
                .putExtra("app.mauri.sukrara.extra.SENSOR_SETUP_TOKEN", "guess")
        assertNull(SensorSetupGate.request(external))
        assertNull(SensorSetupGate.request(Intent(NavTargets.ACTION_SENSOR_SETUP).setComponent(main)))
        assertNull(SensorSetupGate.request(null))
    }

    @Test fun `the trampoline opens the main activity with a signed request`() {
        val controller =
            Robolectric.buildActivity(
                SensorSetupActivity::class.java,
                Intent(NavTargets.ACTION_SENSOR_SETUP)
                    .setClassName(app.packageName, NavTargets.SENSOR_SETUP_ACTIVITY)
                    .putExtra(NavTargets.EXTRA_FROM_SENSOR_TAP, true),
            )
        val activity = controller.create().get()

        val started = shadowOf(app).nextStartedActivity
        assertEquals(main, started.component)
        assertEquals(NewSensorRequest(fromSensorTap = true), SensorSetupGate.request(started))
        assertTrue("the phone may just lie against the sensor (#372)", started.isByItself)
        assertFalse(started.isByPerson)
        assertTrue(activity.isFinishing)

        Robolectric
            .buildActivity(
                SensorSetupActivity::class.java,
                Intent(NavTargets.ACTION_SENSOR_SETUP).setClassName(app.packageName, NavTargets.SENSOR_SETUP_ACTIVITY),
            ).create()
        val tapped = shadowOf(app).nextStartedActivity
        assertTrue("a notification's or a widget's tap", tapped.isByPerson && !tapped.isByItself)
    }

    @Test fun `the trampoline's class is the one other modules name`() {
        assertEquals(NavTargets.SENSOR_SETUP_ACTIVITY, SensorSetupActivity::class.java.name)
    }

    /** #343: once the readings stop at the end, the paired sensor counts as over, though it never said that it ended. */
    @Test fun `a tap opens the pairing only when the paired sensor isn't read any more`() {
        val end = Instant.ofEpochSecond(2_000_000_000)
        val paired =
            Pairing(
                serial = "3MH01",
                address = "AA:BB:CC:DD:EE:FF",
                startEpoch = end.epochSecond - 14 * 86_400,
                securityVersion = 0,
                wearMin = 20_160,
                warmupMin = 60,
                pin = ByteArray(4),
                kAuth = null,
            )
        for (read in listOf(
            SensorState.WarmingUp(end),
            SensorState.Active(end, "3MH01"),
            SensorState.PastEnd(end, "3MH01"),
            SensorState.None,
        )) {
            assertFalse("still its sensor: $read", SensorSetupGate.tapOpensPairing(paired, read))
        }
        val started = SensorState.PastEnd(end, "3MH01", sourceStart = end.plusSeconds(3_600))
        assertFalse("its source has just started", SensorSetupGate.tapOpensPairing(paired, started))
        assertFalse("nothing is being read", SensorSetupGate.tapOpensPairing(paired, null))
        assertTrue("its readings stopped", SensorSetupGate.tapOpensPairing(paired, SensorState.Ended))
        assertTrue("it said that it ended", SensorSetupGate.tapOpensPairing(paired.copy(ended = true), SensorState.Active(end)))
        assertTrue("its pairing failed", SensorSetupGate.tapOpensPairing(paired.copy(failed = FailReason.Refused), SensorState.None))
        assertTrue("none paired", SensorSetupGate.tapOpensPairing(null, SensorState.None))
    }
}
