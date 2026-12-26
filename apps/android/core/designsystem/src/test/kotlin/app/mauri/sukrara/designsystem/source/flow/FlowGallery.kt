// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import android.app.Application
import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.designsystem.rows.groupCard
import app.mauri.sukrara.designsystem.source.DirectReadExplainer
import app.mauri.sukrara.designsystem.source.MiniMedLanes
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.fontScale
import com.github.takahirom.roborazzi.size
import com.github.takahirom.roborazzi.uiMode
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every map of contracts/sources/flow.json on sheets, for the review (build/outputs/roborazzi); never compared. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class FlowGallery {
    /** Sukrara's own icon (a library's tests have none), whole: one drawable for every place that shows it. */
    @Before
    fun icons() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val art = BitmapFactory.decodeFile("../../../../assets/brand/sukrara/android/play-store-512.png").toDrawable(ctx.resources)
        shadowOf(ctx.packageManager).addDrawableResolution(ctx.packageName, ctx.applicationInfo.icon, art)
    }

    @Test fun english() = sheets("en")

    @Test
    @Config(qualifiers = "es-rES-w411dp-h891dp-xxhdpi")
    fun spanish() = sheets("es")

    @Test fun motion() {
        val steps = listOf(0f, 100f, 200f, 300f, 500f, 800f)
        val changes =
            listOf(
                "a break" to ("MiniMed 780G" to "MiniMed 780G: the notification isn't read"),
                "a repair" to ("MiniMed 780G: the notification isn't read" to "MiniMed 780G"),
                "a new way" to ("Libre 3, no pump, no to the clinic" to "Omnipod 5 + a Libre 3 it doesn't use"),
                "another sensor" to ("Omnipod 5 + a Libre 3 it doesn't use" to "Omnipod 5 + Dexcom G7"),
                "the clinic set up" to ("Libre 3, no pump: LibreView could be set up" to "Libre 3, no pump: LibreView set up"),
            )
        sheet(
            "motion",
            6,
            5 * 210,
            false,
            1f,
            312,
            changes.flatMap { (what, c) ->
                steps.map { Cell("$what, ${it.toInt()} ms", c.second, it, c.first) }
            },
        )
        val open = listOf(0f, 250f, 500f, 900f, 1300f, 1700f)
        sheet(
            "motion-open",
            6,
            2 * 210,
            false,
            1f,
            312,
            listOf("Omnipod 5 + Dexcom G7", "MiniMed 780G: CareLink signed out").flatMap { n ->
                open.map { Cell("$n, ${it.toInt()} ms", n, it) }
            },
        )
    }

    private class Cell(
        val title: String,
        val case: String,
        val at: Float = 100_000f,
        val before: String? = null,
    )

    /** The comparisons made of the same stops and ways: setup's *Read your sensor directly?* and MiniMed's two ways. */
    private fun lanes(lang: String) {
        for (text in listOf(1f, 2f)) {
            for (dark in listOf(false, true)) {
                val options =
                    RoborazziComposeOptions {
                        size(widthDp = 720, heightDp = if (text == 1f) 620 else 1700)
                        uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                        fontScale(text)
                    }
                val name = "lanes-$lang" + (if (text == 1f) "" else "-2x") + if (dark) "-dark" else ""
                captureRoboImage("build/outputs/roborazzi/$name.png", roborazziComposeOptions = options) {
                    SukraraTheme(dark = dark, dynamic = false) {
                        CompositionLocalProvider(LocalInspectionMode provides true) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    DirectReadExplainer(Modifier.width(336.dp), stillAt = 360f)
                                    MiniMedLanes(Modifier.width(336.dp), stillAt = 1_600f)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun sheets(lang: String) {
        lanes(lang)
        val cells = FlowCases.all.keys.map { Cell(it, it) }
        cells.chunked(32).forEachIndexed { i, part ->
            val n = i + 1
            for (dark in listOf(false, true)) sheet("flow-$lang-$n" + if (dark) "-dark" else "", 4, 2100, dark, 1f, 312, part)
            if (lang == "es") sheet("flow-320-$n", 4, 2100, false, 1f, 272, part)
            if (lang == "en") sheet("flow-contrast-$n", 4, 2100, false, 1f, 312, part, strong = true)
        }
        cells.chunked(21).forEachIndexed { i, part -> sheet("flow-2x-$lang-${i + 1}", 7, 2100, false, 2f, 312, part) }
    }

    private fun sheet(
        name: String,
        columns: Int,
        height: Int,
        dark: Boolean,
        text: Float,
        width: Int,
        cells: List<Cell>,
        strong: Boolean = false,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = columns * (width + 16 + 12) + 12, heightDp = height)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                fontScale(text)
            }
        captureRoboImage("build/outputs/roborazzi/$name.png", roborazziComposeOptions = options) {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    Surface(
                        Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) { Grid(cells, columns, width, strong) }
                }
            }
        }
    }

    @Composable
    private fun Grid(
        cells: List<Cell>,
        columns: Int,
        width: Int,
        strong: Boolean,
    ) = Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in cells.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (c in row) {
                    Column(Modifier.width((width + 16).dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(c.title, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(
                                    MaterialTheme.shapes.large,
                                ).background(MaterialTheme.colorScheme.groupCard)
                                .padding(horizontal = 8.dp),
                        ) { FlowLine(FlowCases[c.case], stillAt = c.at, before = c.before?.let(FlowCases::get), strong = strong) }
                    }
                }
            }
        }
    }
}
