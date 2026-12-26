// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.core.model.LibreAppHere
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.designsystem.rows.groupsBackground
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.sensor.libreview.LibreViewSignInContent
import app.mauri.sukrara.feature.sensor.libreview.SignInError
import app.mauri.sukrara.feature.sensor.libreview.SignInUi
import app.mauri.sukrara.feature.sensor.move.KeepHerePage
import app.mauri.sukrara.feature.sensor.move.KeepHereUi
import app.mauri.sukrara.feature.sensor.move.MoveBackPage
import app.mauri.sukrara.feature.sensor.move.MoveBackUi
import app.mauri.sukrara.feature.sensor.newsensor.NewSensorContent
import app.mauri.sukrara.feature.sensor.newsensor.NewSensorStep
import app.mauri.sukrara.feature.sensor.newsensor.Steps
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every new-sensor step, the LibreView sign-in states and the way back to the Libre app for the UX review (synthetic only): light + dark × default +
 * largest font, one phone size, plus Spanish. Images go to build/outputs/roborazzi (no goldens are committed).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SensorGallery {
    @get:Rule val compose = createComposeRule()

    /** The two screens closing themselves show for a frame at most: not reviewed. */
    private val steps = Steps.all.filter { it.second != NewSensorStep.LeftRunning && it.second != NewSensorStep.Cancelled }

    private val signIn =
        listOf(
            "loading" to SignInUi.Loading,
            "signed-out" to SignInUi.SignedOut(),
            "working" to SignInUi.Working,
            "wrong-password" to SignInUi.SignedOut(SignInError.WrongPassword),
            "accept-terms" to SignInUi.SignedOut(SignInError.AcceptTerms),
            "failed" to SignInUi.SignedOut(SignInError.Failed),
            // LibreView no longer accepts the saved password (the upload found out): the email is filled in
            "again" to SignInUi.SignedOut(email = "ana@example.com", again = true),
            "signed-in" to SignInUi.SignedIn("ana@example.com"),
        )

    /** The way back to the Libre app (#272) and *Keep it in Sukrara*: before the tap, midway, done. */
    private val moving = MoveProgress(at = 1, address = "AA", viaLlu = true, signIn = true, email = "ana@example.com")
    private val moves =
        listOf(
            "move-before-llu" to MoveBackUi(llu = true, signIn = true, email = "ana@example.com"),
            "move-before-alone-low" to MoveBackUi(llu = false, waitFirst = true, app = LibreAppHere.LibreNew),
            "move-midway" to MoveBackUi(progress = moving, appPackage = "x"),
            "move-scanned" to MoveBackUi(progress = moving.copy(scannedAt = 2), appPackage = "x"),
            "move-done-alone" to MoveBackUi(progress = moving.copy(viaLlu = false, signIn = false, scannedAt = 2), appPackage = "x"),
            "move-not-installed" to MoveBackUi(progress = moving.copy(viaLlu = false), app = LibreAppHere.None),
        )
    private val libreApp = OtherApp("com.freestylelibre3.app.es", "FreeStyle Libre 3", official = true, stopped = false)
    private val juggluco = OtherApp("tk.glucodata", "Juggluco", official = false, stopped = false)
    private val keeps =
        listOf(
            "keep-libre" to (KeepHereUi(OtherReader.LibreApp) to listOf(libreApp)),
            "keep-stopped" to (KeepHereUi(OtherReader.LibreApp, connected = true) to listOf(libreApp.copy(stopped = true))),
            // two reader apps here: each its own row (the conflict names none)
            "keep-two-apps" to (KeepHereUi(OtherReader.Unknown) to listOf(libreApp.copy(stopped = true), juggluco)),
            "keep-back" to (KeepHereUi(OtherReader.Juggluco, connected = true, readingsBack = true) to listOf(juggluco)),
            // the other app is on another phone: nothing to open here
            "keep-elsewhere" to (KeepHereUi(OtherReader.LibreApp) to emptyList()),
        )

    @Composable
    private fun Frame(dark: Boolean, fontScale: Float, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            SukraraTheme(dark = dark, dynamic = false) {
                // the app gives the flow this ground (BareScreen), and the screens their content colour
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.groupsBackground) { content() }
            }
        }
    }

    private fun gallery(dark: Boolean, fontScale: Float, prefix: String = "", only: Set<String>? = null) {
        val theme = if (dark) "dark" else "light"
        val font = if (fontScale > 1f) "font2x" else "font1x"
        var step by mutableStateOf(steps.first().second)
        var ui by mutableStateOf<SignInUi>(SignInUi.SignedOut())
        var showSignIn by mutableStateOf(false)
        var move by mutableStateOf<MoveBackUi?>(null)
        var keep by mutableStateOf<Pair<KeepHereUi, List<OtherApp>>?>(null)
        compose.mainClock.autoAdvance = true
        compose.setContent {
            Frame(dark, fontScale) {
                val m = move
                val k = keep
                if (m != null) {
                    MoveBackPage(m, {}, {}, {}, onOpenLibreApp = {}, onSeeHere = {})
                } else if (k != null) {
                    KeepHerePage(k.first, k.second, {}, onOpenAppInfo = {}, onScan = {})
                } else if (showSignIn) {
                    LibreViewSignInContent(ui, canSubmit = { _, _ -> true }, onSignIn = { _, _ -> }, onSignOut = {}, onBack = {})
                } else {
                    // the Sensor ready page draws its first reading with the card renderer (surface sensor-ready)
                    NewSensorContent(step, Steps.NOW, firstReading = Reading(Steps.NOW.minusSeconds(40), 112, 0.6, SourceId.Libre3)) {}
                }
            }
        }
        steps.filter { only == null || it.first in only }.forEach { (name, s) ->
            step = s
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/newsensor-$prefix$name-$theme-$font.png")
        }
        showSignIn = true
        signIn.filter { only == null || it.first in only }.forEach { (name, s) ->
            ui = s
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/libreview-$prefix$name-$theme-$font.png")
        }
        moves.filter { only == null || it.first in only }.forEach { (name, s) ->
            move = s
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/$prefix$name-$theme-$font.png")
        }
        move = null
        keeps.filter { only == null || it.first in only }.forEach { (name, s) ->
            keep = s
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/$prefix$name-$theme-$font.png")
        }
    }

    @Test fun lightDefault() = gallery(dark = false, fontScale = 1f)

    @Test fun darkDefault() = gallery(dark = true, fontScale = 1f)

    @Test fun lightLargest() = gallery(dark = false, fontScale = 2f)

    @Test fun darkLargest() = gallery(dark = true, fontScale = 2f)

    @Test
    @Config(qualifiers = "+es")
    fun spanish() =
        gallery(
            dark = true,
            fontScale = 1f,
            prefix = "es-",
            only =
                setOf(
                    "needs-libreview",
                    "takeover-from-libre-app",
                    "stop-other-apps-one-left",
                    "takeover-failed",
                    "still-working",
                    "still-working-juggluco",
                    "still-working-past-end",
                    "warming-up",
                    "accept-terms",
                    "again",
                    "signed-in",
                    "move-before-llu",
                    "move-midway",
                    "keep-libre",
                ),
        )
}
