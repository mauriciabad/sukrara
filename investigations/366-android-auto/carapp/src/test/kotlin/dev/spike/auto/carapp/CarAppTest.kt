// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.RemoteViews
import android.widget.TextView
import androidx.car.app.navigation.model.NavigationTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class CarAppTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun pass(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun `Android Auto goes by who started the install, and by who installed it only after the system's installer`() {
        val play = "com.android.vending"
        val installer = "com.google.android.packageinstaller"
        assertTrue(Record(play, play).accepted)
        assertTrue(Record(installer, play).accepted)
        // adb install, also with -i com.android.vending; a file opened on the phone
        assertFalse(Record("com.android.shell", null).accepted)
        assertFalse(Record("com.android.shell", play).accepted)
        assertFalse(Record(installer, "com.google.android.documentsui").accepted)
        assertFalse(Record(null, null).accepted)
    }

    private fun listed(vararg categories: String) =
        app.packageManager
            .queryIntentServices(
                Intent("androidx.car.app.CarAppService").setPackage(app.packageName).also { i -> categories.forEach { i.addCategory("androidx.car.app.category.$it") } },
                PackageManager.ResolveInfoFlags.of(0),
            ).map { it.serviceInfo.name }

    @Test fun `a weather app beside the map, a navigation app behind the wheel, and nothing of Sukrara's is asked for`() {
        assertEquals(listOf(SukraraCarService::class.java.name), listed("WEATHER"))
        assertEquals(listOf(WheelCarService::class.java.name), listed("NAVIGATION", "FEATURE_CLUSTER"))
        val asks = app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())).requestedPermissions.orEmpty()
        assertEquals(
            setOf("androidx.car.app.ACCESS_SURFACE", "androidx.car.app.NAVIGATION_TEMPLATES", "android.permission.INTERNET"),
            asks.filterNot { "DYNAMIC_RECEIVER" in it }.toSet(),
        )
        // and Sukrara still has that widget, by that name
        assertTrue("widgets.CombinedWidgetReceiver" in File("../../../apps/android/widgets/src/main/AndroidManifest.xml").readText())
    }

    @Test fun `each place has its two layouts and its default, and the letters stay out of the car's button`() {
        Choices.init(app)
        assertEquals("the whole card beside the map", Show.CARD, Choices.show(Place.CENTRE))
        assertEquals("the large number behind the wheel", Show.TRACE, Choices.show(Place.WHEEL))
        Choices.choose(Place.WHEEL, Show.CARD)
        assertEquals("not offered there", Show.TRACE, Choices.show(Place.WHEEL))
        Choices.next(Place.CENTRE)
        assertEquals("each place has its own", listOf(Show.TRACE, Show.TRACE), Place.entries.map(Choices::show))
        Choices.next(Place.WHEEL)
        assertEquals(Show.NUMBER, Choices.show(Place.WHEEL))
        Choices.next(Place.WHEEL)
        assertEquals("round and round, never the letters", Show.TRACE, Choices.show(Place.WHEEL))
        Choices.choose(Place.WHEEL, Show.LETTERS)
        assertEquals(Show.LETTERS, Choices.show(Place.WHEEL))
        Choices.next(Place.WHEEL)
        assertEquals("out of the test", Show.TRACE, Choices.show(Place.WHEEL))
    }

    @Test fun `Sukrara's answer is read as it is written, also without a trend`() {
        val p =
            Readings.parse(
                """[{"date":1766700300000,"sgv":118,"delta":-6.500,"direction":"FortyFiveDown","noise":1,"units_hint":"mgdl"},
                {"date":1766700000000,"sgv":125,"direction":"NONE","noise":1}]""",
            )
        assertEquals(listOf(125, 118), p.map { it.sgv })
        assertEquals(-1.3, p.last().rate!!, 1e-9)
        assertNull(p.first().rate)
    }

    @Test fun `the template is one the car takes`() {
        assertTrue(GlucoseScreen.template(app) {} is NavigationTemplate)
    }

    @Test fun `each pane is about as wide as the widget looks best`() {
        // the Ora 5's pane, the bench's
        for (width in listOf(1170, 770)) assertEquals(400f, width * 160f / OnSurface.dpi(width), 2f)
    }

    private fun surface() = Surface(SurfaceTexture(0).apply { setDefaultBufferSize(1170, 984) })

    /** The window that is on the car's surface. */
    private fun onTheCar(): ViewGroup =
        WindowInspector
            .getGlobalWindowViews()
            // the only one here; the stand-in's window doesn't say on which display it is
            .single()
            .findViewById<ViewGroup>(android.R.id.content)
            .getChildAt(0) as ViewGroup

    private fun texts() = onTheCar().let { g -> (0 until g.childCount).map(g::getChildAt) }.filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() }

    private val widgets = shadowOf(AppWidgetManager.getInstance(app))
    private val sukraras =
        AppWidgetProviderInfo().apply {
            provider = ComponentName(SUKRARA, "$SUKRARA.widgets.CombinedWidgetReceiver")
            // what Android fills in, for its owner's profile
            AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, ActivityInfo().also { it.applicationInfo = ApplicationInfo(app.applicationInfo) })
        }

    /** The person said yes to placement 7. The stand-in gives out no numbers, and doesn't link the two by itself. */
    private fun allowed() {
        widgets.addInstalledProvider(sukraras)
        widgets.addBoundWidget(7, sukraras)
        SukraraWidget.answered(app, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 7), yes = true)
        assertEquals(7, SukraraWidget.id(app))
        assertNull("never a second one", SukraraWidget.place(app))
    }

    @Test fun `without Sukrara, and before its widget is allowed, the pane says what to do`() {
        val car = OnSurface(app, surface(), 1170, 984)
        car.show(dark = true, area = null)
        assertEquals(listOf("Sukrara isn't on this phone"), texts())
        widgets.addInstalledProvider(sukraras)
        car.show(dark = false, area = null)
        assertTrue(texts().single(), texts().single().startsWith("Open Sukrara car lab"))
        car.close()
        assertTrue(WindowInspector.getGlobalWindowViews().isEmpty())
        assertTrue(app.getSystemService(DisplayManager::class.java).displays.none { it.name == "Sukrara" })
    }

    @Test fun `Android asks the person once, and a no leaves nothing behind`() {
        widgets.addInstalledProvider(sukraras)
        val asks = SukraraWidget.place(app)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, asks!!.action)
        SukraraWidget.answered(app, asks, yes = false)
        assertNull(SukraraWidget.id(app))
        allowed()
    }

    @Test fun `the widget fills what the car leaves free, by day and by night`() {
        allowed()
        val car = OnSurface(app, surface(), 1170, 984)
        car.show(dark = true, area = Rect(0, 90, 1170, 984))
        val root = onTheCar()
        assertEquals(90, root.paddingTop)
        val night = root.getChildAt(0) as WidgetView
        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES, night.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
        car.show(dark = false, area = null)
        assertEquals(0, root.paddingTop)
        val day = root.getChildAt(0) as WidgetView
        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_NO, day.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
        car.close()
    }

    @Test fun `a widget that Sukrara stops drawing fades and says so, until the next picture`() {
        allowed()
        val car = OnSurface(app, surface(), 1170, 984)
        car.show(dark = true, area = null)
        val widget = onTheCar().getChildAt(0) as WidgetView
        val picture = RemoteViews(app.packageName, android.R.layout.simple_list_item_1)
        widget.updateAppWidget(picture)
        pass(WidgetView.SILENT_MS - 1_000)
        assertEquals(1f, widget.alpha)
        assertEquals(emptyList<String>(), texts())
        pass(2_000)
        assertEquals(WidgetView.FADED, widget.alpha)
        assertEquals(1, texts().size)
        widget.updateAppWidget(picture)
        assertEquals(1f, widget.alpha)
        assertEquals(emptyList<String>(), texts())
        car.close()
    }
}
