// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.support.ReportDraft
import app.mauri.sukrara.core.data.support.SupportFacts
import app.mauri.sukrara.core.model.support.ActivitySpan
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.Distribution
import app.mauri.sukrara.feature.settings.R
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * Help and feedback for the review beside its drawings (#312, synthetic data only): each page in English light, Spanish
 * dark and the largest font. Images go to build/outputs/roborazzi; no goldens are committed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HelpGallery {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.parse("2026-12-16T03:20:00Z")

    private fun picture(): Bitmap {
        val b = Bitmap.createBitmap(540, 1_000, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(246, 247, 252))
        val ink = Paint().apply { color = Color.rgb(60, 64, 72) }
        for (row in 0 until 9) {
            c.drawRoundRect(24f, 30f + row * 106, 516f, 120f + row * 106, 24f, 24f, Paint().apply { color = Color.WHITE })
            c.drawCircle(76f, 75f + row * 106, 26f, Paint().apply { color = Color.rgb(90, 160, 190) })
            c.drawRect(124f, 56f + row * 106, 260f + row * 12, 72f + row * 106, ink)
        }
        return b
    }

    private val facts =
        SupportFacts(source = "sensor", sensor = "Libre 3", missing = listOf("AlertChannel"), watches = listOf("Garmin Venu X1"))

    private fun report(
        draft: ReportDraft = ReportDraft(context.getString(R.string.st_rep_what_hint)),
        kind: ReportKind = ReportKind.Problem,
        phone: SupportFacts = facts,
        change: (ReportUi) -> ReportUi = { it },
    ): @Composable () -> Unit =
        {
            val about = AboutPhone(context, phone, Distribution.GitHub, draft.place)
            val covered = Pictures.covered(picture(), listOf(CoverBox(118f, 48f, 300f, 82f))).asImageBitmap()
            ReportContent(
                change(
                    ReportUi(
                        kind,
                        draft,
                        if (kind == ReportKind.Idea) context.getString(R.string.st_idea_version_android, about.app) else about.summary,
                        pictures = mapOf("a" to covered),
                    ),
                ),
                ReportActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
            )
        }

    private val lines =
        listOf(
            "2026-12-16 03:11:58 sensor authorized",
            "2026-12-16 03:12:05 alerts low: rang (alarm volume 0 of 7, notification volume 5 of 7, phone not on silent)",
            "2026-12-16 03:12:05 integrations libreview: earlier glucose goes up",
            "2026-12-16 03:17:05 alerts low: rang (alarm volume 0 of 7, notification volume 5 of 7, phone not on silent)",
            "2026-12-16 03:19:31 app opened",
            "2026-12-16 03:19:33 alerts low: muted for 3600 s",
        )

    private val pages: Map<String, @Composable () -> Unit> by lazy {
        mapOf(
            "help" to { HelpContent(null, null, HelpActions({}, {}, {}, {}), now) {} },
            "help-draft" to
                { HelpContent(DraftRow(now, false), DraftRow(now.minusSeconds(90_000), true), HelpActions({}, {}, {}, {}), now) {} },
            "report" to report(),
            "report-picture" to report(ReportDraft(pictures = listOf("a")), change = { it }),
            "report-crash" to
                report(ReportDraft(), change = { it.copy(crashAt = whenWords(context, now.minusSeconds(480), now, start = true)) }),
            "report-follower" to
                report(
                    ReportDraft(),
                    phone = facts.copy(source = "sukrara", follower = true),
                    change = { it.copy(follower = true, followed = "Ana") },
                ),
            "report-watch" to report(ReportDraft(place = ReportPlace.Watch)),
            "report-no-email" to report(ReportDraft(), change = { it.copy(email = false) }),
            "idea" to report(ReportDraft(), ReportKind.Idea),
            "activity" to { ActivityContent(lines, ActivitySpan.TwoDays, {}, true, {}, {}) },
            "about" to
                {
                    AboutPhoneContent(
                        context.getString(R.string.st_rep_about),
                        AboutPhone(context, facts, Distribution.GitHub, ReportPlace.App).lines,
                        true,
                        {},
                    ) {}
                },
            "sent" to { CheckSentContent(ReportKind.Problem, email = true, {}, {}, {}) },
            "sent-other" to { CheckSentContent(ReportKind.Problem, email = false, {}, {}, {}) },
            "cover" to { CoverContent(picture(), {}, {}) },
            "cannot-open" to { CannotOpenContent(follower = false, full = false, CannotOpenActions({}, {}, {}, {})) },
            "cannot-open-full" to { CannotOpenContent(follower = false, full = true, CannotOpenActions({}, {}, {}, {})) },
            "cannot-open-follower" to { CannotOpenContent(follower = true, full = false, CannotOpenActions({}, {}, {}, {})) },
        )
    }

    private fun shoot(
        name: String,
        dark: Boolean,
        font: Float = 1f,
    ) {
        var page by mutableStateOf(pages.keys.first())
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = dark, dynamic = false) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, font),
                    ) { key(page) { pages.getValue(page)() } }
                }
            }
        }
        for (p in pages.keys) {
            page = p
            compose.waitForIdle()
            if (p == "cover") {
                // two names covered: the second box is the chosen one
                for ((from, to) in listOf(Offset(0.2f, 0.04f) to Offset(0.62f, 0.09f), Offset(0.2f, 0.35f) to Offset(0.72f, 0.42f))) {
                    compose.onNodeWithTag("cover-picture").performTouchInput {
                        swipe(Offset(width * from.x, height * from.y), Offset(width * to.x, height * to.y))
                    }
                }
                compose.waitForIdle()
            }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/help-$p-$name.png")
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w411dp-h1100dp-xhdpi")
    fun english() = shoot("en-light", dark = false)

    @Test
    @Config(sdk = [36], qualifiers = "es-w411dp-h1100dp-night-xhdpi")
    fun spanish() = shoot("es-dark", dark = true)

    @Test
    @Config(sdk = [36], qualifiers = "es-w411dp-h2200dp-xhdpi")
    fun largest() = shoot("es-font2x", dark = false, font = 2f)
}
