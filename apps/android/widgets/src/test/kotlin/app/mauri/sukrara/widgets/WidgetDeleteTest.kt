// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import androidx.glance.appwidget.AppWidgetId
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Removing a widget forgets its placement's settings inside Glance's own deletion work ([CardWidget.onDelete]), so the
 * receiver never calls `goAsync` a second time (that returned null and crashed the process, the monitoring with it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = WidgetDeleteTest.HostApp::class)
class WidgetDeleteTest {
    class HostApp :
        Application(),
        WidgetsHost {
        val scope = CoroutineScope(SupervisorJob())
        val store = InMemoryStateStore(WidgetPlacements(mapOf(7 to WidgetOverrides(hours = 3), 8 to WidgetOverrides(slots = 1))))
        override val widgets by lazy {
            WidgetsModule(
                this,
                scope,
                FakeClock(),
                emptyFlow<GlucoseState>(),
                flowOf(emptyList()),
                flowOf(GraphConfig()),
                flowOf(emptyList()),
                emptyFlow(),
                store,
                flowOf(LockLook()),
            )
        }
        var readyAwaited = false

        /** The app's start fails (nothing a widget is drawn from can come). */
        var broken = false

        override suspend fun awaitReady() {
            if (broken) error("no storage")
            readyAwaited = true
        }
    }

    private val app: HostApp = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() = app.scope.cancel()

    @Test
    fun `a removed placement's settings are forgotten once storage is ready, the others kept`() =
        runTest {
            GraphWidget().onDelete(app, AppWidgetId(7))
            assertEquals(true, app.readyAwaited)
            assertEquals(
                mapOf(8 to WidgetOverrides(slots = 1)),
                app.store.data
                    .first()
                    .byId,
            )
        }

    @Test
    fun `the receiver leaves deletion to Glance (no second goAsync)`() {
        val overrides = CardWidgetReceiver::class.java.declaredMethods.filter { it.name == "onDeleted" }
        assertEquals("CardWidgetReceiver must not override onDeleted", emptyList<Any>(), overrides)
    }

    /** #315: a widget that can't be redrawn goes empty, and a tap on it opens the app: never an old value as if now. */
    @Test
    fun `a redraw that fails empties the widget and is tried again`() {
        val widgets = AppWidgetManager.getInstance(app)
        // bound, not created: the test framework's create calls Glance's receiver itself, without a broadcast to finish
        val id = 5
        val provider = ComponentName(app, ValueWidgetReceiver::class.java)
        shadowOf(widgets).addInstalledProvider(AppWidgetProviderInfo().apply { this.provider = provider })
        shadowOf(widgets).setAllowedToBindAppWidgets(true)
        assertTrue(widgets.bindAppWidgetIdIfAllowed(id, provider))
        widgets.updateAppWidget(id, RemoteViews(app.packageName, android.R.layout.simple_list_item_1))
        assertNull(shadowOf(widgets).getViewFor(id).findViewById<View>(R.id.probe_root))
        app.broken = true
        app.sendBroadcast(Intent(app, WidgetRedrawReceiver::class.java).setAction(WidgetRedrawReceiver.ACTION))
        val until = System.currentTimeMillis() + 10_000
        while (shadowOf(widgets).getViewFor(id).findViewById<View>(R.id.probe_root) == null && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val empty = shadowOf(widgets).getViewFor(id).findViewById<View>(R.id.probe_root)
        assertTrue("empty, and a tap opens the app", empty.hasOnClickListeners())
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        while (alarms.scheduledAlarms.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals(1, alarms.scheduledAlarms.size)
    }
}
