// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import app.mauri.sukrara.core.model.TreatmentQuiet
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
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * Goldens of the song's cover ([GlucoseCover]) on made-up covers with made-up values, small, as sheets: every state in each
 * look (`cover-<look>`), and in the shapes for the older card (`cover-tall`, `cover-cropped`); every look on a busy, a dark
 * and a light cover and on none (`cover-looks`, `-tall`, `-cropped`); what the older card leaves of it (`cover-card`,
 * `-short`, `-ranges`); Spanish (`cover-es`); the settings' example.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class CoverShotsTest {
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

    /** [covers] in rows of [columns], 8 px apart. */
    private fun sheet(
        name: String,
        columns: Int,
        covers: List<Bitmap>,
    ) {
        val w = covers.first().width + 8
        val h = covers.first().height + 8
        val rows = (covers.size + columns - 1) / columns
        val out = Bitmap.createBitmap(w * columns + 8, h * rows + 8, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out).apply { drawColor(0xFF808080.toInt()) }
        covers.forEachIndexed { i, b -> cv.drawBitmap(b, 8f + (i % columns) * w, 8f + (i / columns) * h, null) }
        out.captureRoboImage("build/goldens/cover-$name.png", roborazziOptions = GOLDEN)
    }

    private fun states(
        name: String,
        options: CoverOptions,
        shape: CoverShape = CoverShape.WHOLE,
        words: CardWords = Scenes.words(),
    ) {
        val art = CoverScenes.night()
        val covers =
            CoverScenes.moments(words).map { m -> GlucoseCover.image(art, m.model, m.config, options, shape, SIDE) }
        sheet(name, 5, covers)
    }

    @Test
    fun everyStateInEveryLook() {
        for (look in CoverLook.entries) states(look.key, CoverOptions(look))
        states("number-one", CoverOptions(CoverLook.NUMBER, metrics = 1))
        states("labels", CoverOptions(CoverLook.MINI, labels = true))
    }

    @Test
    fun everyStateForTheOlderCard() {
        states("tall", CoverOptions(), CoverShape.TALL)
        states("cropped", CoverOptions(), CoverShape.CROPPED)
    }

    @Test
    fun everyLookOnEveryCover() {
        val m = CoverScenes.moments(Scenes.words()).first { it.name == "in-range" }
        val arts = listOf(CoverScenes.busy(), CoverScenes.night(), CoverScenes.WHITE, null)
        for (shape in CoverShape.entries) {
            val covers =
                CoverLook.entries.flatMap { look ->
                    arts.map { GlucoseCover.image(it, m.model, m.config, CoverOptions(look, metrics = 2), shape, SIDE) }
                }
            sheet("looks" + if (shape == CoverShape.WHOLE) "" else "-${shape.name.lowercase()}", arts.size, covers)
        }
    }

    /**
     * What is left of it on the older card, as measured there (bench, 24 December 2026): the cover fills the card, cut at its
     * sides, and 27.7 % of it stays under a flat grey. The tall one over the square for an unknown place, on the card of a
     * 1280 x 720 screen (`cover-card`) and on a short one (`cover-card-short`).
     */
    @Test
    fun onTheOlderCard() {
        val moments = CoverScenes.moments(Scenes.words()).filter { it.name in setOf("in-range", "very-low", "old", "no-readings") }
        for ((name, w, h) in listOf(Triple("card", 205, 350), Triple("card-short", 200, 240))) {
            val cards =
                listOf(CoverShape.TALL, CoverShape.CROPPED).flatMap { shape ->
                    moments.map { m -> veiled(GlucoseCover.image(CoverScenes.busy(), m.model, m.config, CoverOptions(), shape, 400), w, h) }
                }
            sheet(name, moments.size, cards)
        }
        // every range's colour under the veil, and the grey of an old value
        val ranges = CoverScenes.ranges(Scenes.words()) + moments.first { it.name == "old" }
        sheet(
            "card-ranges",
            4,
            ranges.map { m ->
                veiled(GlucoseCover.image(CoverScenes.busy(), m.model, m.config, CoverOptions(), CoverShape.TALL, 400), 205, 350)
            },
        )
    }

    private fun veiled(
        cover: Bitmap,
        w: Int,
        h: Int,
    ): Bitmap {
        val scale = max(w.toFloat() / cover.width, h.toFloat() / cover.height)
        val fill =
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - cover.width * scale) / 2, (h - cover.height * scale) / 2)
            }
        val veil = ColorMatrix().apply { setScale(0.277f, 0.277f, 0.277f, 1f) }
        for (row in 0..2) veil.array[row * 5 + 4] = 53.2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(veil) }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(cover, fill, paint) }
    }

    @Test
    fun spanish() {
        val es = Locale.forLanguageTag("es-ES")
        Locale.setDefault(es)
        val saved = ClockText.hour24Source
        ClockText.hour24Source = { true }
        try {
            states("es", CoverOptions(labels = true), words = Scenes.words(es))
        } finally {
            ClockText.hour24Source = saved
        }
    }

    /** The settings' picture of it, with and without a pump. */
    @Test
    fun example() {
        val covers =
            listOf(true, false).map { pump ->
                ExampleCard.cover(
                    CoverScenes.busy(),
                    pump,
                    CoverOptions(),
                    CoverShape.WHOLE,
                    SIDE,
                    GraphConfig(),
                    Scenes.words(),
                    CardSurface.SETTINGS_EXAMPLE,
                    TreatmentQuiet(),
                )
            }
        sheet("example", 2, covers)
    }

    private companion object {
        const val SIDE = 200
    }
}

@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
