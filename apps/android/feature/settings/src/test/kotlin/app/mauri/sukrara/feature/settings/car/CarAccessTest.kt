// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.content.Context
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.RestrictedPhase
import app.mauri.sukrara.feature.settings.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The way to the notification access, and past Android's refusal for an app installed from a file (docs/51). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarAccessTest {
    @get:Rule val compose = createComposeRule()

    private fun step(
        restriction: AccessRestriction,
        phase: RestrictedPhase = RestrictedPhase.Start,
        access: Boolean = false,
        had: Boolean = false,
    ) = CarAccess.of(CarState(access = access, restriction = restriction), phase, had)

    @Test fun `only a file's install is refused first, another installer's once it was`() {
        for (phase in RestrictedPhase.entries) assertEquals(CarAccess.Off, step(AccessRestriction.None, phase))
        assertEquals(CarAccess.RefusedOnce, step(AccessRestriction.Restricted))
        assertEquals(CarAccess.MaybeRefused, step(AccessRestriction.Restricted, RestrictedPhase.Refused))
        assertEquals(CarAccess.Off, step(AccessRestriction.Restricted, RestrictedPhase.Allowed))
        assertEquals(CarAccess.Off, step(AccessRestriction.Unsure))
        assertEquals(CarAccess.MaybeRefused, step(AccessRestriction.Unsure, RestrictedPhase.Refused))
        for (r in AccessRestriction.entries) assertEquals(CarAccess.Allowed, step(r, RestrictedPhase.Refused, access = true))
        for (r in AccessRestriction.entries) {
            for (p in RestrictedPhase.entries) assertEquals("Android refuses it no more", CarAccess.Off, step(r, p, had = true))
        }
    }

    /** Android tells no app that it refused: the look found "Blocked" after the page was only looked at, or the access turned off. */
    @Test
    @Config(qualifiers = "en")
    fun `back without the access the row says what to do if Android refused it, never that it did`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val said = context.getString(R.string.st_car_access_maybe_refused)
        assertTrue(said, said.startsWith("Off. ") && "if Android refused it, ⋮ › Allow restricted settings is there" in said)
    }

    @Test
    @Config(sdk = [33, 36], qualifiers = "en")
    fun `the refusal names the button of this Android's dialog`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val button = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) "ap OK " else "ap Close "
        for (text in listOf(RefusalTexts.row, RefusalTexts.question)) assertTrue(button in context.getString(text))
    }

    private class Owner : LifecycleOwner {
        override val lifecycle: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
    }

    /** The page with [car], and a tap on its row; [opened] = where that led. */
    private inner class Walk(
        car: CarState,
    ) {
        private val owner = Owner().apply { lifecycle.currentState = Lifecycle.State.RESUMED }
        val opened = mutableListOf<String>()
        var car by mutableStateOf(car)
        var step: CarAccess? = null

        init {
            compose.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    val walk = rememberAccessWalk(this.car, { opened += "access" }, { opened += "app info" })
                    step = walk.step
                    TextButton(walk.go, Modifier.testTag("go")) { Text("Go") }
                }
            }
            compose.waitForIdle()
        }

        fun tap() = compose.onNodeWithTag("go").performClick()

        /** Away on Android's page, where [there] happens, and back. */
        fun awayAndBack(there: () -> Unit = {}) {
            compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
            compose.waitForIdle()
            compose.runOnUiThread {
                there()
                owner.lifecycle.currentState = Lifecycle.State.RESUMED
            }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
    }

    @Test fun `refused, then App info, then the access page opens by itself`() {
        val walk = Walk(CarState(restriction = AccessRestriction.Restricted))
        assertEquals(CarAccess.RefusedOnce, walk.step)
        walk.tap()
        walk.awayAndBack()
        assertEquals(CarAccess.MaybeRefused, walk.step)
        walk.tap()
        walk.awayAndBack()
        assertEquals("back from App info", listOf("access", "app info", "access"), walk.opened)
        assertEquals(CarAccess.Off, walk.step)
        walk.awayAndBack { walk.car = walk.car.copy(access = true) }
        assertEquals(CarAccess.Allowed, walk.step)
        // another return changes nothing
        walk.awayAndBack()
        assertEquals(3, walk.opened.size)
    }

    @Test fun `turned off on Android's page it is off, and one tap brings it back`() {
        val walk = Walk(CarState(access = true, restriction = AccessRestriction.Restricted))
        walk.tap()
        walk.awayAndBack { walk.car = walk.car.copy(access = false) }
        assertEquals(CarAccess.Off, walk.step)
        walk.tap()
        walk.awayAndBack()
        assertEquals("only looked at", CarAccess.Off, walk.step)
        assertEquals("never App info", listOf("access", "access"), walk.opened)
    }
}
