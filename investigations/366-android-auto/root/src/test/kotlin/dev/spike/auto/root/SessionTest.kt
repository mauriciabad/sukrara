// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDisplayManager
import java.io.File
import java.time.Duration

/**
 * The whole drive in a stand-in Android Auto: this test's own process, with displays that have the car's names and a
 * window on each, as Android Auto has them. The sizes are those reported for a 1280 x 720 head unit.
 */
@RunWith(RobolectricTestRunner::class)
class SessionTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val said = ArrayList<String>()
    private val cover = Cover { said += it }
    private val prefs = app.getSharedPreferences("s", 0)
    private var hellos = 0
    private val displays = HashMap<String, Int>()

    private fun set(vararg of: Pair<String, Any>) {
        val e = prefs.edit()
        for ((k, v) in of) {
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Float -> e.putFloat(k, v)
                is Int -> e.putInt(k, v)
                else -> e.putString(k, v.toString())
            }
        }
        e.commit()
    }

    @Before fun clean() {
        prefs.edit().clear().commit()
    }

    private fun session() = Session(app, Handler(Looper.getMainLooper()), cover, { Setup(prefs) }, { hellos++ }, { said += it }).also { it.watch() }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** A region of the car's screen, and Android Auto's window on it. */
    private fun region(
        name: String,
        w: Int,
        h: Int,
        window: Boolean = true,
    ): Presentation? {
        val id = ShadowDisplayManager.addDisplay("w${w}dp-h${h}dp-mdpi", name)
        displays[name] = id
        val d = app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(id)
        shadowOf(d).setFlags(Display.FLAG_PRIVATE or Display.FLAG_PRESENTATION)
        assertEquals(name, d.name)
        if (!window) return null
        return object : Presentation(app, d) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                setContentView(FrameLayout(context).apply { setBackgroundColor(Color.DKGRAY) }, ViewGroup.LayoutParams(-1, -1))
                getWindow()!!.setLayout(w, h)
            }
        }.also { it.show() }
    }

    private fun ours(root: View): List<View> =
        (root as ViewGroup).let { g -> (0 until g.childCount).map(g::getChildAt) }.filter { it is GlucoseView || it.javaClass.simpleName == "Dragged" }

    private fun picture(
        root: View,
        name: String,
    ) {
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(b))
        save(b, name)
    }

    @Test fun `without a car nothing happens`() {
        set(Setup.ON to true, Setup.BAR to true, Setup.CARD to true, Setup.COVER to true)
        session()
        pass(60_000)
        assertEquals(0, hellos)
        assertEquals(emptyList<String>(), said)
        assertEquals(0, shadowOf(app as android.app.Application).registeredReceivers.count { r -> r.intentFilter.hasAction(Wire.READINGS) })
    }

    @Test fun `with every part off a car changes nothing`() {
        set(Setup.ON to true)
        val bar = region(Session.BAR, 80, 720)!!
        session()
        pass(10_000)
        assertEquals(0, hellos)
        assertTrue(ours(bar.window!!.decorView).isEmpty())
    }

    @Test fun `the taskbar gives the value a piece of its own, and gets it back`() {
        set(Setup.ON to true, Setup.BAR to true)
        val bar = region(Session.BAR, 80, 720)!!
        val root = bar.window!!.decorView
        session()
        pass(3_000)
        assertEquals(said.toString(), 1, ours(root).size)
        val content = root.findViewById<View>(android.R.id.content)
        assertEquals(80, content.paddingTop)
        pass(1_000)
        assertEquals(80, ours(root)[0].width)
        // the test's window has an opaque ground of its own, as Android's are by default: covered in black
        assertNotNull(ours(root)[0].background)
        picture(root, "bar-tall")
        // looked at again every few seconds: still one
        pass(60_000)
        assertEquals(1, ours(root).size)
        assertEquals(1, hellos)
        set(Setup.BAR to false)
        pass(6_000)
        assertTrue(ours(root).isEmpty())
        assertEquals(0, content.paddingTop)
    }

    @Test fun `a new window of the taskbar gets it again`() {
        set(Setup.ON to true, Setup.BAR to true)
        val first = region(Session.BAR, 720, 80)!!
        session()
        pass(3_000)
        assertEquals(80, first.window!!.decorView.findViewById<View>(android.R.id.content).run { paddingRight * 80 / 136 })
        picture(first.window!!.decorView, "bar-wide")
        first.dismiss()
        val again =
            object : Presentation(app, first.display) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(FrameLayout(context))
                    getWindow()!!.setLayout(720, 80)
                }
            }
        again.show()
        pass(6_000)
        assertEquals(1, ours(again.window!!.decorView).size)
    }

    @Test fun `the card goes inside the display's window, where the settings say`() {
        set(Setup.ON to true, Setup.CARD to true, Setup.CARD_X to 1f, Setup.CARD_Y to 0f)
        val dash = region("Dashboard", 410, 700)!!
        session()
        pass(3_000)
        val view = ours(dash.window!!.decorView).single()
        assertEquals(410f - 200f, view.translationX, 1f)
        pass(1_000)
        picture(dash.window!!.decorView, "card-inside")
    }

    @Test fun `on a display without a window it brings its own`() {
        set(Setup.ON to true, Setup.CARD to true, Setup.CARD_DISPLAY to "TemplateCarFragment")
        region("TemplateCarFragment", 1190, 700, window = false)
        session()
        pass(3_000)
        val own = WindowInspector.getGlobalWindowViews().single { it.display?.displayId == displays["TemplateCarFragment"] }
        assertEquals(200, own.layoutParams.width)
        assertTrue(said.toString(), said.any { it.startsWith("card: shown in its own window on TemplateCarFragment") })
        ShadowDisplayManager.removeDisplay(displays.getValue("TemplateCarFragment"))
        pass(6_000)
        assertTrue(said.contains("car: gone"))
        assertTrue(WindowInspector.getGlobalWindowViews().none { it === own })
    }

    // --- the cover --------------------------------------------------------------------------------------------------

    private fun song(cover: Boolean = true) =
        MediaMetadata
            .Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "A song")
            .putString(MediaMetadata.METADATA_KEY_ART_URI, "https://example.com/cover")
            .apply { if (cover) putBitmap(MediaMetadata.METADATA_KEY_ART, art()) }
            .build()

    private fun art() =
        Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).also { b ->
            val cv = Canvas(b)
            cv.drawColor(0xFF6C4AB6.toInt())
            cv.drawCircle(150f, 150f, 110f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7C548.toInt() })
        }

    @Test fun `the cover changes only in a car, and only with the switch on`() {
        val song = song()
        assertSame(song, cover.dress("com.spotify.music", song))
        set(Setup.ON to true, Setup.COVER to true)
        region("Dashboard", 410, 700)
        session()
        pass(3_000)
        val dressed = cover.dress("com.spotify.music", song)!!
        assertNotSame(song, dressed)
        assertEquals("A song", dressed.getString(MediaMetadata.METADATA_KEY_TITLE))
        assertNull(dressed.getString(MediaMetadata.METADATA_KEY_ART_URI))
        assertNotNull(dressed.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
        save(dressed.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)!!, "cover-full")
        // told twice about the same song: never drawn on itself
        assertSame(dressed, cover.dress("com.spotify.music", dressed))
        assertSame(song, cover.dress("dev.spike.auto", song))
        assertNull(cover.dress("com.spotify.music", null))
        save(cover.dress("com.spotify.music", song(cover = false))!!.getBitmap(MediaMetadata.METADATA_KEY_ART)!!, "cover-none")
        set(Setup.COVER_LOOK to "BAND")
        save(cover.dress("com.spotify.music", song)!!.getBitmap(MediaMetadata.METADATA_KEY_ART)!!, "cover-band")
        set(Setup.COVER to false)
        assertSame(song, cover.dress("com.spotify.music", song))
    }

    @Test fun `a player's listener is told again when the reading changes`() {
        val hooks = FakeHooks()
        cover.install(hooks)
        val heard = ArrayList<MediaMetadata?>()
        val callback =
            object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    heard += metadata
                }
            }
        val controller = MediaController(app, MediaSession(app, "t").sessionToken)
        shadowOf(controller).setMetadata(song())
        hooks.before.entries.single { it.key.name == "registerCallback" }.value(controller, listOf(callback, Handler(Looper.getMainLooper())))
        assertTrue(hooks.before.keys.any { it.name == "onMetadataChanged" && it.declaringClass == callback.javaClass })
        set(Setup.ON to true, Setup.COVER to true, Setup.DEMO to "MOVING")
        region("Dashboard", 410, 700)
        session()
        pass(3_000)
        val before = heard.size
        assertTrue(before > 0)
        pass(30_000)
        assertEquals("the same reading: not told again", before, heard.size)
        // the clock stands still here: another made-up value is the new reading
        set(Setup.DEMO to "LOW")
        pass(6_000)
        assertEquals(before + 1, heard.size)
        hooks.before.entries.single { it.key.name == "unregisterCallback" }.value(controller, listOf(callback))
        val after = heard.size
        set(Setup.DEMO to "HIGH")
        pass(6_000)
        assertEquals(after, heard.size)
    }
}

/** Kept for a look: build/pictures. */
fun save(
    b: Bitmap,
    name: String,
) {
    val dir = File(System.getProperty("pictures") ?: return).apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@RunWith(RobolectricTestRunner::class)
class SnapTest {
    private val now = 1_790_000_000_000L

    @Test fun `a reading is current for ten minutes, and never from the future`() {
        fun snap(age: Long) = Snap(listOf(Point(now - age, 120)), Trend.FLAT, demo = false)
        assertEquals(false, snap(0).old(now))
        assertEquals(false, snap(10 * 60_000L).old(now))
        assertEquals(true, snap(10 * 60_000L + 1).old(now))
        assertEquals(true, snap(-61_000).old(now))
        assertEquals(true, Snap(emptyList(), null, demo = false).old(now))
    }

    @Test fun `readings cross between the two processes unchanged`() {
        val s = Snap(listOf(Point(now - 60_000, 101), Point(now, 99)), Trend.DOWN45, demo = false)
        assertEquals(s, Readings.read(Intent().also { Readings.write(it, s) }))
        assertNull(Readings.read(Intent()))
    }

    @Test fun `every made-up kind is as old as it says`() {
        for (kind in DemoKind.entries) assertEquals(kind == DemoKind.OLD, Demo.at(now, kind).old(now))
        assertTrue(DemoKind.entries.all { Demo.at(now, it).demo })
    }

    @Test fun pictures() {
        val draw = Draw.of(RuntimeEnvironment.getApplication())
        for (kind in DemoKind.entries) {
            val s = Demo.at(now, kind)

            fun paint(
                w: Int,
                h: Int,
                name: String,
                what: (Canvas) -> Unit,
            ) = save(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { what(Canvas(it).apply { drawColor(Color.BLACK) }) }, "$name-${kind.name.lowercase()}")
            paint(320, 320, "tall") { draw.bar(it, 320f, 320f, s, now) }
            paint(544, 320, "wide") { draw.bar(it, 544f, 320f, s, now) }
            paint(600, 360, "card") { draw.card(it, 600f, 360f, s, now) }
            save(draw.cover(null, s, now, CoverLook.FULL), "cover-${kind.name.lowercase()}")
        }
        val real = Snap(Demo.at(now, DemoKind.MOVING).points, Trend.FLAT, demo = false)
        save(Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).also { draw.bar(Canvas(it), 320f, 320f, real, now) }, "tall-real")
    }
}
