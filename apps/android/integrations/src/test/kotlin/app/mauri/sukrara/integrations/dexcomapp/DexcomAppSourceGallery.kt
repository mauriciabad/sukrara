// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.notifications.AppCheckRecord
import app.mauri.sukrara.integrations.notifications.AppChecking
import app.mauri.sukrara.integrations.repeatedRowIcons
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * Settings › Source's Dexcom app rows for the UX review (synthetic state only): each health, light + dark, plus Spanish and
 * large text. Images go to build/outputs/roborazzi (no goldens).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class DexcomAppSourceGallery {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T12:00:00Z")
    private val g7 = DexcomOnPhone("com.dexcom.g7", "Dexcom G7", "2.10.1")
    private val g6 = DexcomOnPhone("com.dexcom.g6", "Dexcom G6", "1.15.0")
    private val live =
        DexcomAppPage(
            access = true,
            connected = true,
            apps = listOf(g7),
            app = g7,
            check = AppCheck.Passed,
            result = AppCheckRecord(g7.pkg, 1, g7.version, AppCheck.Passed.id, 412, 412, emptyList()),
            health = DexcomHealth.Live,
            lastReading = now.minusSeconds(130),
            settingName = "Quick Glance",
        )
    private val sensor = NsSensor("", now.minusSeconds(3 * 86400), wearMin = 10 * 1440, manual = true)

    private fun rows(
        page: DexcomAppPage,
        sensor: NsSensor? = this.sensor,
    ): @Composable () -> Unit = { DexcomAppSourceRows(page, sensor, now, DexcomAppSourceActions()) }

    private val pages: List<Pair<String, @Composable () -> Unit>> =
        listOf(
            "live" to rows(live),
            "sensor-not-set" to rows(live, sensor = null),
            "g6" to rows(live.copy(apps = listOf(g6), app = g6, settingName = null)),
            "same" to rows(live.copy(health = DexcomHealth.Unchanged, lastReading = now.minusSeconds(1500))),
            "same-low" to
                rows(
                    live.copy(
                        health = DexcomHealth.Unchanged,
                        lastReading = now.minusSeconds(1500),
                        repeats = DexcomRepeats(steady = false, bound = UndatedNumber(now.minusSeconds(1500), 39)),
                    ),
                ),
            "same-slanted" to
                rows(
                    live.copy(
                        health = DexcomHealth.Unchanged,
                        lastReading = now.minusSeconds(1500),
                        repeats = DexcomRepeats(steady = false),
                    ),
                ),
            "waiting" to rows(live.copy(health = DexcomHealth.Waiting, lastReading = null)),
            "unsure" to rows(live.copy(health = DexcomHealth.Waiting, lastReading = null, shows = UndatedNumber(now, 142))),
            "warming-up" to rows(live.copy(health = DexcomHealth.WarmingUp)),
            "ended" to rows(live.copy(health = DexcomHealth.SensorEnded)),
            "no-reading" to rows(live.copy(health = DexcomHealth.NoReading)),
            "quick-glance-off" to rows(live.copy(health = DexcomHealth.QuickGlanceOff)),
            "not-posting" to rows(live.copy(health = DexcomHealth.NotPosting)),
            "access-off" to rows(live.copy(access = false, health = DexcomHealth.AccessNeeded)),
            "access-restricted" to
                rows(live.copy(access = false, restriction = AccessRestriction.Restricted, health = DexcomHealth.AccessNeeded)),
            "checking" to rows(live.copy(check = AppCheck.Checking, checking = AppChecking(g7.pkg, 1, g7.version, 80, 412))),
            "changed" to rows(live.copy(check = AppCheck.Failed, health = DexcomHealth.AppChanged)),
            "several" to rows(live.copy(apps = listOf(g7, g6))),
            "choose" to rows(live.copy(apps = listOf(g7, g6), app = null, check = null, health = DexcomHealth.AppMissing)),
            "choose-left" to rows(live.copy(apps = listOf(g6), app = null, check = null, health = DexcomHealth.AppMissing)),
            "missing" to rows(DexcomAppPage(access = true, health = DexcomHealth.AppMissing), sensor = null),
        )

    private fun gallery(
        dark: Boolean,
        prefix: String = "",
    ) {
        var current by mutableStateOf(pages.first().second)
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { current() }
                    }
                }
            }
        }
        val theme = if (dark) "dark" else "light"
        val repeats = mutableListOf<String>()
        pages.forEach { (name, page) ->
            current = page
            compose.waitForIdle()
            if (!dark && prefix.isEmpty()) compose.repeatedRowIcons().takeIf { it.isNotEmpty() }?.let { repeats += "$name repeats $it" }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/dexcomapp-source-$prefix$name-$theme.png")
        }
        assertTrue(repeats.joinToString("\n"), repeats.isEmpty())
    }

    @Test fun light() = gallery(dark = false)

    @Test fun dark() = gallery(dark = true)

    @Test
    @Config(qualifiers = "es")
    fun spanish() = gallery(dark = false, prefix = "es-")

    @Test
    fun largeText() {
        RuntimeEnvironment.setFontScale(2f)
        gallery(dark = false, prefix = "large-")
    }
}
