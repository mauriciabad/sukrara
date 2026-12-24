// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.motion

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * THE number-change animation: a value goes from its old text to its new one and nothing in between (the old dose
 * count stepped 0 → 0.5 → 1 → 1.5, its width and its decimal jumping); digits keep their place across values, so a
 * change of the same format keeps every slot and its width; TalkBack hears only the final text; reduced motion shows it
 * at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RollingNumberTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun slots(
        text: String,
        whole: Int = 3,
        fraction: Int = 2,
    ) = NumberText.of(text).slots(whole, fraction)

    @Test fun aTextSplitsAroundItsFirstNumber() {
        assertEquals(NumberText("", "8", ".5", "u logged"), NumberText.of("8.5u logged"))
        assertEquals(NumberText("From pen · ", "12", "", "u primed"), NumberText.of("From pen · 12u primed"))
        assertEquals(NumberText("", "4", ",5", "u Rápida"), NumberText.of("4,5u Rápida"))
        assertEquals(NumberText("Nothing injected", "", "", ""), NumberText.of("Nothing injected"))
        assertEquals(4.5, NumberText.of("4,5u").value!!, 0.0)
        assertEquals(null, NumberText.of("Nothing").value)
    }

    @Test fun aSameFormatChangeKeepsItsSeparator() {
        // same format: the separator never moves or blinks, only the digits that differ roll
        val a = slots("8.5u").toMap()
        val b = slots("9.5u").toMap()
        assertEquals('.', a["f0"])
        assertEquals('.', b["f0"])
        assertEquals(listOf("w0"), a.keys.filter { a[it] != b[it] })
    }

    @Test fun digitsLineUpOnTheSeparator() {
        // 4 → 4.5: the 4 stays put (it was rolling into the 5 when digits were counted from the right)
        val a = slots("4u").toMap()
        val b = slots("4.5u").toMap()
        assertEquals('4', a["w0"])
        assertEquals('4', b["w0"])
        assertEquals(listOf("f0", "f1"), a.keys.filter { a[it] != b[it] })
        // 9.5 → 10: the tens roll in, the decimal rolls out, nothing else is touched
        val c = slots("9.5u").toMap()
        val d = slots("10u").toMap()
        assertEquals(listOf("w1", "w0", "f0", "f1"), c.keys.filter { c[it] != d[it] })
    }

    @Test fun aRollShowsTheFinalTextToTalkBackAndKeepsItsWidth() {
        var text by mutableStateOf("8.5u")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme { RollingNumber(text, MaterialTheme.typography.titleLarge, Modifier.testTag("n")) }
        }
        compose.mainClock.advanceTimeBy(1_000)
        val width =
            compose
                .onNodeWithTag("n")
                .fetchSemanticsNode()
                .size.width
        compose.runOnUiThread {
            text = "9.5u"
            Snapshot.sendApplyNotifications()
        }
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val node = compose.onNodeWithTag("n").fetchSemanticsNode()
            assertEquals(listOf("9.5u"), node.config[SemanticsProperties.ContentDescription])
            assertEquals("same format, same width in every frame", width, node.size.width)
        }
    }

    @Test fun reducedMotionShowsTheFinalTextAtOnce() {
        var text by mutableStateOf("8.5u")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                MaterialTheme { RollingNumber(text, MaterialTheme.typography.titleLarge, Modifier.testTag("n"), rollIn = true) }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.runOnUiThread {
            text = "12u"
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val node = compose.onNodeWithTag("n").fetchSemanticsNode()
        assertEquals(listOf("12u"), node.config[SemanticsProperties.ContentDescription])
        // one plain text: nothing rolls
        assertTrue(node.children.isEmpty())
    }
}
