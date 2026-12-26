// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomshare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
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
 * Settings › Source's Dexcom Share rows for the UX review (synthetic state only): each health, light + dark, plus Spanish and
 * large text. Images go to build/outputs/roborazzi (no goldens).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class DexcomShareSourceGallery {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-18T12:00:00Z")
    private val ana =
        DexcomShareView(
            region = DexcomRegion.Elsewhere,
            name = "ana.example",
            signedIn = true,
            health = OnlineHealth.Live,
            newest = now.minusSeconds(130),
            sensor = NsSensor("", now.minusSeconds(3 * 86400), wearMin = 10 * 1440, manual = true),
        )

    private fun rows(
        view: DexcomShareView,
        person: Person = Person.Yours,
    ): @Composable () -> Unit = {
        DexcomShareSourceRows(view, person, now, DexcomShareSourceActions())
    }

    private val pages: List<Pair<String, @Composable () -> Unit>> =
        listOf(
            "live" to rows(ana),
            "theirs" to rows(ana.copy(sensor = null), Person.Theirs),
            "sensor-not-set" to rows(ana.copy(sensor = null)),
            "silent" to rows(ana.copy(health = OnlineHealth.NoNewReadings, newest = now.minusSeconds(2400))),
            "no-glucose" to rows(ana.copy(health = OnlineHealth.NoNewReadings, newest = null, sensor = null)),
            "warming-up" to
                rows(
                    ana.copy(health = OnlineHealth.WarmingUp, sensor = NsSensor("", now.minusSeconds(20 * 60), manual = true)),
                ),
            "signed-out" to rows(ana.copy(signedIn = false, signInAgain = true, health = OnlineHealth.SignedOut)),
            "not-signed-in" to rows(DexcomShareView(health = OnlineHealth.Connecting)),
            "unreachable" to rows(ana.copy(health = OnlineHealth.Unreachable, newest = now.minusSeconds(1500))),
            "offline" to rows(ana.copy(health = OnlineHealth.Offline)),
            "rate-limited" to rows(ana.copy(health = OnlineHealth.RateLimited)),
            "stopped" to rows(ana.copy(health = OnlineHealth.Stopped)),
        )

    private fun gallery(
        dark: Boolean,
        prefix: String = "",
    ) {
        var current by mutableStateOf(pages.first().second)
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = dark, dynamic = false) {
                    Column(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).verticalScroll(rememberScrollState()),
                    ) {
                        current()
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
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/dexcomshare-source-$prefix$name-$theme.png")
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
