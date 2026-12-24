// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the module knows of the car, and that nothing of it runs without one or with the switch off (#366). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarModuleTest {
    /** Android Auto's side of `CarConnection`. */
    class Auto : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sort: String?,
        ): Cursor {
            asked++
            if (broken) error("an Android Auto that fails")
            return MatrixCursor(arrayOf(AndroidCarLink.STATE)).apply { addRow(arrayOf(screen)) }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            args: Array<out String>?,
        ) = 0

        override fun delete(
            uri: Uri,
            selection: String?,
            args: Array<out String>?,
        ) = 0
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val choices = MutableStateFlow(CarChoices())
    private val record = InMemoryStateStore(CarRecord())
    private val log = mutableListOf<String>()
    private var looked = 0
    private var allowed = false
    private val access =
        object : MusicAccess {
            override val listener = ComponentName(app, "Listener")

            override fun granted(): Boolean {
                looked++
                return allowed
            }

            override fun restriction() = AccessRestriction.Restricted

            override fun openPage() = Unit

            override fun openAppInfo() = Unit
        }

    @Before fun setUp() {
        asked = 0
        screen = 0
        broken = false
        Robolectric.setupContentProvider(Auto::class.java, AndroidCarLink.AUTHORITY)
    }

    private fun TestScope.module() =
        CarModule(
            context = app,
            scope = backgroundScope,
            dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler)),
            clock = FakeClock(),
            from =
                CarInflow(
                    choices = choices,
                    glucose = MutableStateFlow(GlucoseState.Initial),
                    treatments = flowOf(emptyList()),
                    config = flowOf(GraphConfig()),
                    stored = emptyFlow(),
                    older = emptyFlow(),
                    pump = flowOf(PumpState.None),
                    ticks = emptyFlow(),
                ),
            record = record,
            access = access,
            ownTap = { null },
            log = { log += it },
        ).also {
            it.start()
            runCurrent()
        }

    /** Android Auto says that something changed, then what. */
    private fun TestScope.screen(now: Int) {
        screen = now
        app.sendBroadcast(Intent(AndroidCarLink.UPDATED))
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
    }

    @Test fun `a car that connects and goes is known, and remembered`() =
        runTest {
            val port = module().port
            assertFalse(port.state.value.connected || port.state.value.everConnected)
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected && port.state.value.everConnected)
            assertTrue(record.data.first().seen)
            screen(0)
            assertFalse(port.state.value.connected)
            assertTrue("home's tip shows now", port.state.value.everConnected)
            screen(1)
            assertFalse("a car's own Android is no phone in a car", port.state.value.connected)
        }

    @Test fun `an Android Auto that fails is no car`() =
        runTest {
            broken = true
            val port = module().port
            screen(AndroidCarLink.PROJECTION)
            assertFalse(port.state.value.connected)
            broken = false
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected)
        }

    @Test fun `switched off, a connected car is all that is looked at`() =
        runTest {
            val port = module().port
            screen(AndroidCarLink.PROJECTION)
            val before = looked
            val questions = asked
            testScheduler.advanceTimeBy(3_600_000)
            runCurrent()
            assertEquals("the access", before, looked)
            assertEquals("Android Auto", questions, asked)
            assertFalse(port.state.value.ownCard)
        }

    @Test fun `the access is read again when a page comes back`() =
        runTest {
            val port = module().port
            assertEquals(false to AccessRestriction.Restricted, port.state.value.let { it.access to it.restriction })
            allowed = true
            port.refresh()
            runCurrent()
            assertTrue(port.state.value.access)
            assertFalse("no Android Auto on this phone", port.state.value.installed)
        }

    private companion object {
        var asked = 0
        var screen = 0
        var broken = false
    }
}
