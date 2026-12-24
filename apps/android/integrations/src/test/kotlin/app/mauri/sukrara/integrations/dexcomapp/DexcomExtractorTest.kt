// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.ArcShape
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomView
import app.mauri.sukrara.core.model.dexcomapp.DexcomWords
import app.mauri.sukrara.integrations.notifications.PostViews
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A Dexcom app's layout, as views, → what the reader decides on. The layout's traps are docs/56's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class DexcomExtractorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val layout = DexcomApps.QuickGlance

    /** A picture of its own shape: a slice of a circle, [sweep] degrees. */
    private fun picture(sweep: Int): Drawable =
        ShapeDrawable(ArcShape(0f, sweep.toFloat())).apply {
            paint.color = Color.BLACK
            intrinsicWidth = 24
            intrinsicHeight = 24
        }

    private val sweeps =
        layout.arrows.values
            .flatMap { it.keys }
            .withIndex()
            .associate { (i, name) -> name to 40 * (i + 1) }

    private val app =
        LoadedDexcom(
            pkg = "pkg",
            versionCode = 1,
            layout = layout,
            ids = layout.views.withIndex().associate { (i, name) -> name to 100 + i },
            words = DexcomWords(emptySet(), emptySet(), emptySet(), emptySet(), emptySet(), emptyMap()),
            masks = sweeps.mapValues { PostViews.mask(picture(it.value)) },
        )

    private fun <V : View> V.named(name: String): V = apply { id = app.ids.getValue(name) }

    private fun text(
        name: String,
        said: String,
    ) = TextView(context).named(name).apply { text = said }

    private fun arrow(
        name: String,
        drawable: Drawable?,
        shown: Boolean = true,
    ) = ImageView(context).named(name).apply {
        setImageDrawable(drawable)
        visibility = if (shown) View.VISIBLE else View.GONE
    }

    private fun read(vararg views: View): Map<String, DexcomView> =
        DexcomExtractor.views(FrameLayout(context).apply { views.forEach { addView(it) } }, app)

    @Test
    fun `texts, and an arrow by its picture`() {
        val got =
            read(
                text("glucose_value_text", "137"),
                arrow("arrow_icon", picture(sweeps.getValue("ic_trend_arrow_rising"))),
                // hidden with a picture on, as the app's own layout has it
                arrow("arrow_icon_double", picture(sweeps.getValue("ic_trend_arrow_rising_rapidly")), shown = false),
            )
        assertEquals(DexcomView(true, text = "137"), got["glucose_value_text"])
        assertEquals(DexcomView(true, drawable = "ic_trend_arrow_rising"), got["arrow_icon"])
        assertEquals(DexcomView(false, drawable = "ic_trend_arrow_rising_rapidly"), got["arrow_icon_double"])
        assertFalse("a view the layout lacks is left out", "glucose_unit_of_measure_text" in got)
    }

    @Test
    fun `a view in a hidden group is hidden`() {
        val group = FrameLayout(context).apply { addView(text("warning_info_label_text", "55 mg/dL")) }
        group.visibility = View.GONE
        assertEquals(DexcomView(false, text = "55 mg/dL"), read(group)["warning_info_label_text"])
    }

    @Test
    fun `no picture is no arrow, another view's or an unknown one is neither`() {
        assertNull(read(arrow("arrow_icon", null)).getValue("arrow_icon").drawable)
        val rapid = picture(sweeps.getValue("ic_trend_arrow_falling_rapidly"))
        assertEquals("the double arrow's", DexcomView.OTHER, read(arrow("arrow_icon", rapid)).getValue("arrow_icon").drawable)
        assertEquals(DexcomView.OTHER, read(arrow("arrow_icon", picture(355))).getValue("arrow_icon").drawable)
    }

    @After
    fun tearDown() {
        DexcomApp.standIn = null
        DexcomApp.standInLayout = DexcomApps.QuickGlance
    }

    @Test
    fun `each package has its layout, the stand-in the one it is told`() {
        assertEquals(DexcomApps.QuickGlance, DexcomApp.layout("com.dexcom.d1plus"))
        assertEquals(DexcomApps.Persistent, DexcomApp.layout("com.dexcom.g6"))
        assertNull("never read", DexcomApp.layout("com.dexcom.stelo"))
        assertNull(DexcomApp.layout(FAKE))
        DexcomApp.standIn = FAKE
        DexcomApp.standInLayout = DexcomApps.Persistent
        assertEquals(DexcomApps.Persistent, DexcomApp.layout(FAKE))
        assertEquals("Dexcom G7", DexcomApp.name("com.dexcom.g7"))
        assertFalse("pinned, and not signed so here", DexcomApp.trusted(context.packageManager, "com.dexcom.g7"))
    }

    private companion object {
        const val FAKE = "app.mauri.sukrara.fake.dexcom"
    }
}
