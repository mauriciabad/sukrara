// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of every card-guide picture (#303; `guide-<item>-<theme>`, `-es` in Spanish), each as the guide screen
 * draws it (surface `guide`, the default settings in mg/dL) on the card's ground. The website's guide shows copies of them
 * (website/src/assets/android/guide-*.webp, refreshed by `recordGoldens`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class GuideShotsTest {
    private val d = 3f
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    /** [item]'s picture on the [dark] or light card ground, as the screen draws it. */
    private fun picture(
        item: Guide.Item,
        dark: Boolean,
        words: CardWords,
    ): Bitmap {
        val (w, h) = Guide.size(item)
        val bmp = Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp).apply { drawColor(GraphPalette.of(dark).bg) }
        Guide.draw(cv, item, bmp.width.toFloat(), bmp.height.toFloat(), d, GraphConfig(), words, dark, CardSurface.GUIDE)
        return bmp
    }

    @Test
    fun everyItem() {
        val words = Scenes.words()
        for (item in Guide.ITEMS) {
            for (dark in listOf(false, true)) {
                picture(item, dark, words).captureRoboImage(
                    "build/goldens/guide-${item.id}-${if (dark) "dark" else "light"}.png",
                    roborazziOptions = GOLDEN,
                )
            }
        }
    }

    /** The same in Spanish with the 24-hour clock (the website's Spanish guide). */
    @Test
    fun everyItemInSpanish() {
        val words = Scenes.words(Locale.forLanguageTag("es-ES"))
        val saved = ClockText.hour24Source
        ClockText.hour24Source = { true }
        try {
            for (item in Guide.ITEMS) {
                for (dark in listOf(false, true)) {
                    picture(item, dark, words).captureRoboImage(
                        "build/goldens/guide-${item.id}-${if (dark) "dark" else "light"}-es.png",
                        roborazziOptions = GOLDEN,
                    )
                }
            }
        } finally {
            ClockText.hour24Source = saved
        }
    }

    /** One sheet of every picture, light beside dark (not a golden: for looking at them, `build/guide-sheet.png`). */
    @Test
    fun sheet() {
        val words = Scenes.words()
        val rows = Guide.ITEMS.map { listOf(picture(it, false, words), picture(it, true, words)) }
        val w = rows.maxOf { it[0].width } * 2 + 30
        val h = rows.sumOf { it[0].height + 15 }
        val sheet = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(sheet).apply { drawColor(0xFF808080.toInt()) }
        var y = 0f
        for (r in rows) {
            cv.drawBitmap(r[0], 0f, y, null)
            cv.drawBitmap(r[1], (w / 2 + 15).toFloat(), y, null)
            y += r[0].height + 15
        }
        File("build/guide-sheet.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
