// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplayManager
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * The widgets on a car's screen (#366): Android Auto shows the phone's own, from Android 17 on. The car picks the day's or the
 * night's picture, a tap does nothing, the phone's own widgets stay as they are, and Android Auto is asked whether it is there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37], qualifiers = "w411dp-h891dp-xxhdpi")
class CarWidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-10-27T08:00:00Z")

    private fun frame(
        car: Boolean,
        dark: Boolean = false,
    ): WidgetFrame {
        val readings = (36 downTo 0).map { i -> Reading(now.minusSeconds(60 + i * 300L), 128 - i, 0.4, SourceId("synthetic")) }
        val g =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = readings.last(),
                recent = readings,
                sensor = SensorState.Active(now.plus(Duration.ofDays(6))),
            )
        return WidgetFrame(g, emptyList(), GraphConfig(), WidgetPlacements(), now, dark, car = car)
    }

    /** What a host says of a widget on display [id] (null: nothing, as before Android 17). */
    private fun on(id: Int?) = Bundle().apply { if (id != null) putInt(AppWidgetManager.OPTION_APPWIDGET_DISPLAY_ID, id) }

    /** The placed widget as its host lays it out: a square card, by [night] or by day. */
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun shown(
        frame: WidgetFrame,
        options: Bundle,
        night: Boolean,
    ): List<View> {
        val views =
            runBlocking {
                GlanceRemoteViews()
                    .compose(context, DpSize(SIDE.dp, SIDE.dp), null, options) { WidgetContent(WidgetKind.COMBINED, frame, 7) }
                    .remoteViews
            }
        val config = Configuration(context.resources.configuration)
        val mode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
        val host = context.createConfigurationContext(config)
        return views.apply(host, FrameLayout(host)).andInside()
    }

    private fun View.andInside(): List<View> {
        val inside = (this as? ViewGroup)?.let { g -> (0 until g.childCount).map(g::getChildAt) }.orEmpty()
        return listOf(this) + inside.flatMap { it.andInside() }
    }

    private fun List<View>.picture(): Bitmap = firstNotNullOf { ((it as? ImageView)?.drawable as? BitmapDrawable)?.bitmap }

    private fun List<View>.ground(): Int = firstNotNullOf { (it.background as? ColorDrawable)?.color }

    private fun drawn(
        frame: WidgetFrame,
        screen: WidgetScreen,
        dark: Boolean,
    ) = renderWidget(context, WidgetKind.COMBINED, SIDE, SIDE, frame, WidgetOverrides(), screen, dark)

    @Test
    fun `a widget knows the phone's screen, a monitor and the car's, which no app can see`() {
        val monitor = ShadowDisplayManager.addDisplay("w1280dp-h720dp-mdpi")
        val car = WidgetScreen(WidgetScreen.CAR_DENSITY, car = true)
        for (inCar in listOf(false, true)) {
            assertEquals("a host that says nothing", WidgetScreen.PHONE, WidgetScreen.of(context, on(null), inCar))
            assertEquals(WidgetScreen.PHONE, WidgetScreen.of(context, on(Display.DEFAULT_DISPLAY), inCar))
        }
        assertEquals(WidgetScreen(1f), WidgetScreen.of(context, on(monitor), inCar = false))
        assertEquals("Android Auto's displays are private", car, WidgetScreen.of(context, on(PRIVATE), inCar = true))
        assertEquals("the car is gone", WidgetScreen.PHONE, WidgetScreen.of(context, on(PRIVATE), inCar = false))
        assertEquals(listOf(true, true, false), listOf(0, monitor, PRIVATE).map { WidgetScreen.seen(context, on(it)) })
    }

    @Test
    fun `the car's own day or night picks the picture, whatever the phone's look is`() {
        val screen = WidgetScreen(WidgetScreen.CAR_DENSITY, car = true)
        for (phoneDark in listOf(false, true)) {
            val f = frame(car = true, dark = phoneDark)
            for (night in listOf(false, true)) {
                val seen = shown(f, on(PRIVATE), night)
                assertTrue("phone dark $phoneDark, car night $night", seen.picture().sameAs(drawn(f, screen, night)))
                assertEquals(widgetPalette(context, night).bg, seen.ground())
            }
        }
        assertFalse(drawn(frame(true), screen, true).sameAs(drawn(frame(true), screen, false)))
    }

    @Test
    fun `one reading on the phone and in the car at once, each its own picture, and only the phone's opens something`() {
        val f = frame(car = true)
        val phone = shown(f, on(Display.DEFAULT_DISPLAY), night = false)
        val car = shown(f, on(PRIVATE), night = false)
        assertTrue("the phone's as ever", phone.picture().sameAs(drawn(f, WidgetScreen.PHONE, false)))
        assertEquals((SIDE * 3).toInt(), phone.picture().width)
        assertEquals((SIDE * WidgetScreen.CAR_DENSITY).toInt(), car.picture().width)
        assertTrue(phone.any { it.hasOnClickListeners() })
        assertFalse("nothing opens while driving", car.any { it.hasOnClickListeners() })
        val said = { views: List<View> -> views.firstNotNullOf { it.contentDescription?.toString() } }
        assertEquals("TalkBack hears the same", said(phone), said(car))
    }

    /** Android 17 refuses a widget whose pictures pass 1.5 phone screens; a host may ask for two sizes, each by day and by night. */
    @Test
    fun `a car's large panel stays inside Android's limit`() {
        val metrics = context.resources.displayMetrics
        val one = renderWidget(context, WidgetKind.COMBINED, 900f, 700f, frame(true), WidgetOverrides(), WidgetScreen(2f, car = true))
        assertTrue(one.allocationByteCount * 4L < 6L * metrics.widthPixels * metrics.heightPixels)
    }

    @Test
    fun `a widget in the car is never blanked to measure it, and never holds up the others`() {
        val widgets = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, CombinedWidgetReceiver::class.java)
        shadowOf(widgets).addInstalledProvider(AppWidgetProviderInfo().apply { this.provider = provider })
        shadowOf(widgets).setAllowedToBindAppWidgets(true)
        for ((id, display) in listOf(5 to Display.DEFAULT_DISPLAY, 6 to PRIVATE)) {
            val options = on(display)
            options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(SIDE, SIDE)))
            assertTrue(widgets.bindAppWidgetIdIfAllowed(id, provider, options))
        }
        val probe = WidgetProbe(context, WidgetSettingsStore(InMemoryStateStore(WidgetPlacements())))
        assertEquals(listOf(5), probe.unmeasured(WidgetPlacements()))
    }

    /** A value that turns old while the phone sleeps: the car's screen is on, so the phone wakes to strike it through. */
    @Test
    fun `the redraw alarm wakes the phone only in a car`() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        var car = false
        val alarm = WidgetRedrawAlarm(context, lockHosted = { true }, inCar = { car })
        alarm.set(Instant.now().plusSeconds(60))
        assertEquals(listOf(AlarmManager.RTC), alarms.scheduledAlarms.map { it.getType() })
        car = true
        alarm.set(Instant.now().plusSeconds(60))
        assertEquals(listOf(AlarmManager.RTC_WAKEUP), alarms.scheduledAlarms.map { it.getType() })
    }

    /** Android Auto as other apps see it. */
    class Auto : ContentProvider() {
        @Volatile var state = 0
        val asked = AtomicInteger()

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor {
            asked.incrementAndGet()
            return MatrixCursor(arrayOf("CarConnectionState")).apply { addRow(arrayOf(state)) }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0
    }

    private fun waitFor(
        what: String,
        until: () -> Boolean,
    ) {
        val end = System.currentTimeMillis() + 10_000
        while (!until() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(what, until())
    }

    @Test
    fun `Android Auto says when the phone is in a car, and a goodbye that never came is noticed`() {
        val auto = Robolectric.setupContentProvider(Auto::class.java, "androidx.car.app.connection")
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val car = CarConnection(context)
            scope.launch { car.watch() }
            waitFor("asked as it starts") { auto.asked.get() == 1 }
            assertFalse(car.connected.value)
            // out of a car the phone's screen asks nothing: it would start Android Auto each time
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            auto.state = 2
            context.sendBroadcast(Intent("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"))
            waitFor("in the car") { car.connected.value }
            assertEquals(2, auto.asked.get())
            auto.state = 0
            context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            waitFor("out of it, without a word from Android Auto") { !car.connected.value }
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Config(sdk = [36])
    fun `before Android 17 a car shows no widgets, so nobody asks`() {
        val auto = Robolectric.setupContentProvider(Auto::class.java, "androidx.car.app.connection")
        auto.state = 2
        val car = CarConnection(context)
        runBlocking { car.watch() }
        assertFalse(car.connected.value)
        assertEquals(0, auto.asked.get())
        assertEquals(WidgetScreen.PHONE, WidgetScreen.of(context, Bundle().apply { putInt("appWidgetDisplayId", PRIVATE) }, inCar = true))
    }

    private companion object {
        /** The card beside the map: 330 to 390 dp (docs/12). */
        const val SIDE = 340f

        /** A display that this app isn't let see, as Android Auto's. */
        const val PRIVATE = 99
    }
}
