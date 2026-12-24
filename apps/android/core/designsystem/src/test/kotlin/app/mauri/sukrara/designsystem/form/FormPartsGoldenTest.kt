// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import android.app.UiModeManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * The parts of a form (#315): the moment, the infusion set and what they mean, as a sheet on a 411 dp phone has them and
 * in 280 dp (a floating dialog on a 360 dp phone) up to the largest font. Drawn into build/goldens on every run;
 * `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h640dp-xhdpi", shadows = [SetToday::class])
class FormPartsGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val savedLocale = Locale.getDefault()
    private val now = Instant.parse("2026-12-16T14:00:00Z")
    private val monday = Moment.At(LocalDate.of(2026, 12, 14), 20 * 60 + 14)
    private val yesterday = monday.on(LocalDate.of(2026, 12, 15))

    @Before
    fun setUp() = Locale.setDefault(Locale.UK)

    @After
    fun tearDown() = Locale.setDefault(savedLocale)

    /** A stand-in for a set's drawing: a disc on its tape. */
    private class Disc(
        private val color: Color,
    ) : Painter() {
        override val intrinsicSize = Size.Unspecified

        override fun DrawScope.onDraw() {
            drawCircle(color.copy(alpha = 0.3f), size.minDimension * 0.4f)
            drawCircle(color, size.minDimension * 0.22f)
        }
    }

    private fun set(
        name: String,
        days: Int,
        color: Long,
    ) = SetCard(name, Disc(Color(color)), name, days)

    private fun shot(
        name: String,
        moment: Moment,
        dark: Boolean = false,
        narrow: Boolean = false,
        hour24: Boolean = true,
        calendar: Boolean = false,
        sets: Int = 3,
        outlined: Boolean = false,
        ago: Boolean = false,
        beyond: Boolean = false,
    ) {
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                // at rest: no animation half way in a picture
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    val side = 24.dp
                    val c = MaterialTheme.colorScheme
                    Surface(
                        Modifier.width((if (narrow) 280.dp else 363.dp) + side * 2),
                        color = if (narrow) c.surfaceContainerHigh else c.surfaceContainerLow,
                    ) {
                        Column(Modifier.padding(side), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val state = rememberMomentState(moment).also { if (calendar) it.calendar = true }
                            // a form whose other inputs look different passes its own style
                            val corners = RoundedCornerShape(12.dp)
                            val look = { s: PartStyle ->
                                if (outlined) {
                                    s.copy(
                                        container = Color.Transparent,
                                        shape = corners,
                                        outline = BorderStroke(1.dp, c.outline),
                                    )
                                } else {
                                    s
                                }
                            }
                            MomentPicker(
                                state,
                                now,
                                zone = ZoneOffset.UTC,
                                is24Hour = hour24,
                                edge = if (beyond) side else 0.dp,
                                ago = ago,
                                days = look(PartStyles.days),
                                time = look(PartStyles.time),
                            )
                            if (!state.calendar) {
                                val all =
                                    listOf(
                                        set("Extended", 7, 0xFF2F6FDE),
                                        set("Mio Advance", 3, 0xFF7A8AA0),
                                        set("Sure-T", 2, 0xFF9AA5B1),
                                        set("Quick-set", 3, 0xFF2F6FDE),
                                        set("Silhouette", 3, 0xFF7A8AA0),
                                    )
                                SetCards(all.take(sets), "Extended", {}, onAdd = {}, edge = side, style = look(PartStyles.cards))
                                val day = state.instant(now, ZoneOffset.UTC)?.atZone(ZoneOffset.UTC)?.toLocalDate()
                                val res = LocalContext.current.resources
                                ResultLine(day?.takeIf { sets > 0 }?.let { ResultText.nextChange(res, it.plusDays(7)) })
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    @Test fun now() = shot("form-now", Moment.Now)

    @Test fun yesterdayDark() = shot("form-yesterday-dark", yesterday, dark = true, sets = 5)

    @Test fun calendar() = shot("form-calendar", yesterday, calendar = true)

    @Test fun future() = shot("form-future", Moment.At(LocalDate.of(2026, 12, 16), 15 * 60 + 30), hour24 = false, sets = 1)

    @Test fun outlined() = shot("form-outlined", yesterday, outlined = true)

    @Test fun minutesAgo() = shot("form-ago", Moment.Now, ago = true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun minutesAgoNarrowSpanishLarge() = es { shot("form-ago-es-130", Moment.Ago(20), narrow = true, ago = true, sets = 1) }

    /** In a dialog on a 360 dp phone the calendar takes some of its margin: 44 dp a day. */
    @Test fun calendarInTheMargin() = shot("form-calendar-margin", yesterday, narrow = true, calendar = true, beyond = true)

    /** With Android's contrast set high every box has an edge, and the chosen card's still stands out. */
    @Test
    fun highContrast() {
        shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(UiModeManager::class.java)).setContrast(0.5f)
        shot("form-high-contrast", yesterday)
    }

    @Test fun noSet() = shot("form-no-set", Moment.Now, sets = 0)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h640dp-xhdpi")
    fun otherDaySpanish() = es { shot("form-other-day-es", monday) }

    @Test fun narrow() = shot("form-narrow", monday, narrow = true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi", fontScale = 1.3f)
    fun narrowSpanishLarge() = es { shot("form-narrow-es-130", monday, narrow = true, hour24 = false) }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h900dp-xhdpi", fontScale = 2f)
    fun narrowLargestDark() = shot("form-narrow-200-dark", monday, dark = true, narrow = true, sets = 1)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi", fontScale = 2f)
    fun narrowCalendarSpanishLargest() = es { shot("form-narrow-calendar-es-200", monday, narrow = true, calendar = true) }

    private fun es(draw: () -> Unit) {
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        draw()
    }
}

/**
 * M3's calendar rings the device's own today (`LocalDate.now()`, no parameter), so its pictures changed every day. Here
 * its today is always the day they were recorded.
 */
@Implements(className = "androidx.compose.material3.internal.CalendarModelImpl", isInAndroidSdk = false)
class SetToday {
    /** M3's own `CalendarDate`, internal there. */
    @Implementation
    fun getToday(): Any {
        val millis = TODAY.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val int = Int::class.javaPrimitiveType
        return Class
            .forName("androidx.compose.material3.internal.CalendarDate")
            .getConstructor(int, int, int, Long::class.javaPrimitiveType)
            .newInstance(TODAY.year, TODAY.monthValue, TODAY.dayOfMonth, millis)
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 12, 17)
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
