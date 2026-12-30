// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.descendants
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.PaneLook
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import app.mauri.sukrara.integrations.localserver.LocalHttpServer
import app.mauri.sukrara.integrations.localserver.XdripEndpoint
import dev.spike.auto.carapp.LiveFeed.Mode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
class LiveTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val main = shadowOf(Looper.getMainLooper())
    private val now get() = System.currentTimeMillis() / 1000
    private val requests = AtomicInteger()
    private val listen: () -> Unit = {}
    private val car: () -> Unit = {}

    @Volatile private var reply: (HttpRequest) -> HttpAnswer = { answer(it, 117) }
    private val server =
        LocalHttpServer(XdripEndpoint.PORT, { req ->
            requests.incrementAndGet()
            reply(req)
        })

    private fun answer(req: HttpRequest, value: Int, age: Long = 2L): HttpAnswer {
        val at = Instant.ofEpochSecond(now - age)
        val rows =
            (0..minOf(287, (86400 - age).toInt() / 300)).map {
                val trend = if (it == 0) ReadingTrend(-1.1, 0, TrendFrom.Readings, null) else null
                val sgv = if (it == 0) value else 120 + (25 * sin(it * 0.3)).toInt()
                Reading(at.minusSeconds(300L * it), sgv, null, SourceId.Libre3, trend)
            }
        return XdripEndpoint.route(req, rows, null, Instant.ofEpochSecond(now), ZoneOffset.UTC)
    }

    private val req = HttpRequest("GET", "sgv.json", mapOf("count" to "321"), emptyMap())
    private val phoneFrame get() = Readings.frame(now, inCar = false)
    private val carFrame get() = Readings.frame(now, inCar = true)

    private fun tick(ms: Long = 0) = main.idleFor(Duration.ofMillis(ms))

    private fun await(what: String, ok: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (!ok() && System.nanoTime() < deadline) {
            Thread.sleep(10)
            main.idle()
        }
        assertTrue("$what, requests=$requests, state=${phoneFrame.notice?.let(app::getString)}", ok())
    }

    @Before fun init() {
        Choices.init(app)
        Choices.store
            .edit()
            .clear()
            .commit()
        assertTrue("the test must own the endpoint before any request", server.bind())
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "app.mauri.sukrara"
                applicationInfo =
                    ApplicationInfo().apply {
                        packageName = "app.mauri.sukrara"
                        enabled = true
                    }
            },
        )
    }

    @After fun close() {
        Readings.change(Mode.OFF)
        Readings.forget(listen)
        Readings.forget(car)
        server.stop()
    }

    @Test fun wire() {
        val body = answer(req, 118).body
        val rows = Xdrip.parse(body, now)
        assertEquals(288, rows.size)
        assertEquals(118, rows.last().sgv)
        assertEquals(-1.1, rows.last().rate!!, 0.00001)
        assertEquals("keep Sukrara’s held band", 0, rows.last().band)
        assertNull(rows.first().rate)
        assertNull(rows.first().band)
        assertTrue(Xdrip.parse("[]", now).isEmpty())
        val changes =
            listOf(
                body.replaceFirst("\"device\":\"Sukrara\"", "\"device\":\"Other\""),
                body.replace("mgdl", "mmol"),
                body.replaceFirst("\"sgv\":118", "\"sgv\":0"),
                body.replaceFirst("\"sgv\":118", "\"sgv\":118.5"),
                body.replaceFirst("Flat", "unknown"),
                body.replaceFirst("Flat", "DoubleUp"),
                body.replaceFirst("-5.500", "1e999"),
                body.replaceFirst("-5.500", "null"),
                answer(req, 118, -120).body,
                answer(req.copy(query = mapOf("brief_mode" to "Y")), 118).body,
                "not JSON",
            )
        for ((i, bad) in changes.withIndex()) assertTrue("case $i", runCatching { Xdrip.parse(bad, now) }.isFailure)
    }

    @Test fun previewSharingRevocationAndRestart() {
        Choices.store
            .edit()
            .putBoolean("real", true)
            .putBoolean("guides", true)
            .putString("wheel", "trace")
            .commit()
        assertFalse(BuildConfig.DEBUG)
        assertFalse(Choices.guides)
        for (choice in Show.entries) {
            Choices.choose(Place.WHEEL, choice)
            Choices.next(Place.WHEEL)
            assertEquals(Show.LETTERS, Choices.show(Place.WHEEL))
        }
        Readings.listen(car)
        Readings.change(Mode.CAR)
        assertEquals(Mode.OFF, Readings.mode)
        Readings.change(Mode.PHONE)
        assertEquals(R.string.off, carFrame.notice)
        assertEquals(0, requests.get())
        Readings.listen(listen, phone = true)
        await("preview") { phoneFrame.points.lastOrNull()?.sgv == 117 }
        assertTrue(carFrame.points.isEmpty())
        assertEquals("mg/dL", phoneFrame.mark)
        assertEquals(
            86_400L,
            phoneFrame.config.slots!!
                .single()
                .windowS,
        )
        Readings.change(Mode.CAR)
        await("centre") { carFrame.points.isNotEmpty() }
        Readings.forget(listen)
        reply = { answer(it, 165) }
        tick(15_000)
        await("update") { carFrame.points.lastOrNull()?.sgv == 165 }
        Readings.forget(car)
        assertTrue(carFrame.points.isEmpty())
        reply = { HttpAnswer("200 OK", "[]") }
        Readings.listen(car)
        assertTrue(carFrame.points.isEmpty())
        await("empty") { carFrame.notice == R.string.empty }
        Readings.change(Mode.OFF)
        assertEquals(R.string.off, carFrame.notice)
        val count = requests.get()
        tick(60_000)
        assertEquals(count, requests.get())
    }

    @Test fun wrongServerFailureAndRecovery() {
        Readings.listen(listen, phone = true)
        Readings.change(Mode.PHONE)
        await("preview") { phoneFrame.points.isNotEmpty() }
        Readings.change(Mode.CAR)
        await("valid") { carFrame.points.isNotEmpty() }
        reply = { HttpAnswer("200 OK", answer(it, 99).body.replace("Sukrara", "Juggluco")) }
        tick(15_000)
        await("foreign") { carFrame.notice == R.string.invalid }
        assertTrue(carFrame.points.isEmpty())
        reply = { HttpAnswer("302 Found", "", headers = mapOf("Location" to "http://127.0.0.1:17580/other")) }
        val count = requests.get()
        tick(15_000)
        await("redirect") { carFrame.notice == R.string.unavailable }
        assertEquals(count + 1, requests.get())
        reply = { HttpAnswer("200 OK", " ".repeat(270_000)) }
        tick(15_000)
        await("oversized") { carFrame.notice == R.string.invalid }
        reply = { answer(it, 133) }
        tick(15_000)
        await("recovered") { carFrame.points.lastOrNull()?.sgv == 133 }
        server.stop()
        tick(15_000)
        await("lost server") { carFrame.notice == R.string.unavailable }
        assertTrue(carFrame.points.isEmpty())
    }

    @Test fun oldReadingDoesNotBecomeCurrentOnSuccess() {
        reply = { answer(it, 115, 301) }
        Readings.listen(listen, phone = true)
        Readings.change(Mode.PHONE)
        await("old") { phoneFrame.points.isNotEmpty() }
        val p = phoneFrame.points.last()
        assertFalse(Readings.canShare(now))
        Readings.change(Mode.CAR)
        assertEquals(Mode.PHONE, Readings.mode)
        assertEquals(Freshness.STALE, Freshness.of(p, now))
        assertEquals(Freshness.OLD, Freshness.of(p, p.t + 1201))
        assertTrue(Readings.frame(p.t - 1, inCar = false).points.isEmpty())
    }

    @Test fun lateAnswerAfterReopening() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        reply = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            answer(it, 83)
        }
        Readings.listen(listen, phone = true)
        Readings.change(Mode.PHONE)
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        Readings.change(Mode.OFF)
        reply = { answer(it, 143) }
        Readings.change(Mode.PHONE)
        await("new session") { phoneFrame.points.lastOrNull()?.sgv == 143 }
        release.countDown()
        tick(500)
        assertEquals(143, phoneFrame.points.last().sgv)
    }

    @Test fun onlyMainGetsGlucose() {
        for (service in listOf(SukraraCarService(), WheelCarService())) {
            assertEquals(Place.CENTRE, service.placeFor(androidx.car.app.SessionInfo.DISPLAY_TYPE_MAIN))
            assertEquals(Place.WHEEL, service.placeFor(androidx.car.app.SessionInfo.DISPLAY_TYPE_CLUSTER))
            assertEquals(Place.WHEEL, service.placeFor(-7))
        }
        assertEquals(500L, paintDelay(false, null, now))
        assertNull(paintDelay(true, null, now))
    }

    @Test fun grantExpires() {
        Readings.listen(listen, phone = true)
        Readings.change(Mode.PHONE)
        await("preview") { phoneFrame.points.isNotEmpty() }
        Readings.change(Mode.CAR)
        await("sent") { carFrame.points.isNotEmpty() }
        assertEquals(Mode.OFF, LiveFeed().mode)
        tick(20 * 60_000L)
        assertEquals(Mode.OFF, Readings.mode)
        assertTrue(carFrame.points.isEmpty())
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-notnight-xhdpi")
    fun phoneDay() = walk("en-day")

    @Test
    @Config(qualifiers = "es-rES-w360dp-h800dp-night-xhdpi")
    fun phoneNight() = walk("es-night")

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-xhdpi")
    fun phoneEnglishNight() = walk("en-night")

    @Test
    @Config(qualifiers = "es-rES-w411dp-h891dp-notnight-xhdpi")
    fun phoneSpanishDay() = walk("es-day")

    private fun walk(name: String) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val page = (root.getChildAt(0) as ScrollView).getChildAt(0) as ViewGroup

        fun tap(id: Int) =
            page.descendants
                .filterIsInstance<TextView>()
                .single {
                    it.text.toString() ==
                        activity.getString(
                            id,
                        )
                }.performClick()

        fun snapshot(state: String) {
            page.descendants.forEach { it.jumpDrawablesToCurrentState() }
            val width = (activity.resources.configuration.screenWidthDp * activity.resources.displayMetrics.density).toInt()
            page.measure(
                View.MeasureSpec.makeMeasureSpec(width - 72, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            page.layout(0, 0, page.measuredWidth, page.measuredHeight)
            val folder = System.getProperty("pictures") ?: return
            val bitmap = Bitmap.createBitmap(width, page.height + 80, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(if (activity.resources.configuration.isNightModeActive) 0xff101311.toInt() else 0xfff0f4f1.toInt())
                translate(36f, 40f)
                page.draw(this)
            }
            File(folder).mkdirs()
            File(folder, "$name-$state.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        try {
            snapshot("setup")
            tap(R.string.connect)
            await("phone") { phoneFrame.points.isNotEmpty() }
            val image = page.descendants.filterIsInstance<ImageView>().single()
            assertTrue(image.contentDescription.toString().contains("117"))
            snapshot("preview")
            tap(R.string.trace)
            assertEquals(Show.TRACE, Choices.show(Place.CENTRE))
            assertTrue(activity.findViewById<android.widget.RadioButton>(R.id.large).isChecked)
            assertFalse(activity.findViewById<android.widget.RadioButton>(R.id.whole).isChecked)
            val sharing = page.descendants.filterIsInstance<Switch>().single()
            sharing.toggle()
            await("shared") { carFrame.points.isNotEmpty() }
            assertTrue(sharing.isChecked)
            snapshot("sharing")
            val at = phoneFrame.points.last().t
            assertTrue(image.contentDescription.toString().contains(Freshness.timeText(at, now)))
            reply = { answer(it, 142) }
            tick(15_000)
            await("next") { image.contentDescription.toString().contains("142") }
            sharing.toggle()
            assertEquals(Mode.PHONE, Readings.mode)
            assertTrue(carFrame.points.isEmpty())
            await("back to phone") { phoneFrame.points.isNotEmpty() }
            sharing.toggle()
            await("shared again") { carFrame.points.isNotEmpty() }
            tap(R.string.disconnect)
            assertEquals(Mode.OFF, Readings.mode)
            assertFalse(sharing.isChecked)
            assertNull(image.drawable)
            reply = { HttpAnswer("200 OK", "[]") }
            tap(R.string.connect)
            await("empty preview") { phoneFrame.notice == R.string.empty }
            snapshot("empty")
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun liveCentreInsetsAndRevocation() {
        Readings.listen(listen, phone = true)
        Readings.change(Mode.PHONE)
        await("preview") { phoneFrame.points.isNotEmpty() }
        Readings.change(Mode.CAR)
        val pictures = Pictures(app)
        val time = now
        for (width in listOf(615, 1155, 1785)) {
            val bitmap = Bitmap.createBitmap(width, 954, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bitmap)
            val free = android.graphics.Rect(0, 130, width, 954)
            for (look in listOf(PaneLook.CARD, PaneLook.TRACE)) {
                for (dark in listOf(false, true)) {
                    val next = pictures.glucose(cv, width, 954, free, Place.CENTRE, look, dark, time, carFrame)
                    assertEquals(carFrame.points.last().t + 91, next)
                    val pixels = IntArray(width * 130)
                    bitmap.getPixels(pixels, 0, width, 0, 0, width, 130)
                    assertTrue("host inset", pixels.all { it == pixels.first() })
                    // On the wide layout the space between the value and arrow can span a whole column.
                    val visible = IntArray(width * free.height())
                    bitmap.getPixels(visible, 0, width, 0, free.top, width, free.height())
                    val ink = visible.count { android.graphics.Color.green(it) - android.graphics.Color.red(it) > 80 }
                    assertTrue("$width $look: missing green glucose", ink > 1500)
                    System.getProperty("pictures")?.let { dir ->
                        File(dir).mkdirs()
                        File(dir, "centre-$width-$look-${if (dark) "night" else "day"}.png").outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    }
                }
            }
            bitmap.recycle()
        }
        val bitmap = Bitmap.createBitmap(615, 954, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bitmap)

        fun paint() = pictures.glucose(cv, 615, 954, null, Place.CENTRE, PaneLook.CARD, true, time, carFrame)
        paint()
        Readings.change(Mode.PHONE)
        assertNull(paint())
        val blank = Bitmap.createBitmap(615, 954, Bitmap.Config.ARGB_8888)
        pictures.glucose(Canvas(blank), 615, 954, null, Place.CENTRE, PaneLook.CARD, true, time, carFrame)
        assertTrue("the off notice clears all previous pixels", blank.sameAs(bitmap))
    }
}
