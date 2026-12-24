// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.field

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * THE text field (#315): the same box for text held as a `String` and as a `TextFieldState`, one height whatever it
 * holds and whoever has the focus, its label read as its name, its error said. `pictures` writes the look to
 * `build/outputs/fields` for a person to see (not compared).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SukraraTextFieldTest {
    @get:Rule val compose = createComposeRule()

    private fun pixels(tag: String): Bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()

    @Test
    fun `both kinds draw the same box`() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp).width(160.dp)) {
                    SukraraTextField("45", {}, { Text("Carbs") }, Modifier.testTag("text"), suffix = { Text("g") })
                    SukraraTextField(TextFieldState("45"), { Text("Carbs") }, Modifier.testTag("state"), suffix = { Text("g") })
                }
            }
        }
        assertTrue(pixels("text").sameAs(pixels("state")))
    }

    @Test
    fun `its height never moves with the focus or the text`() {
        var text by mutableStateOf("")
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column {
                    SukraraTextField(text, { text = it }, { Text("Name") }, Modifier.testTag("field"), placeholder = { Text("Anna") })
                    SukraraTextField("", {}, { Text("Other") }, Modifier.testTag("other"))
                }
            }
        }

        fun height() =
            compose
                .onNodeWithTag("field")
                .getUnclippedBoundsInRoot()
                .height.value
        val rest = height()
        assertEquals(56f, rest, 0.5f)
        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()
        assertEquals(rest, height(), 0.01f)
        compose.onNodeWithTag("field").performTextInput("Berta")
        assertEquals("Berta", text)
        assertEquals(rest, height(), 0.01f)
        compose.onNodeWithTag("other").performClick()
        compose.waitForIdle()
        assertEquals(rest, height(), 0.01f)
    }

    @Test
    fun `a screen reader gets one field named by its label, and its error`() {
        var wrong by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                SukraraTextField("120", {}, { Text("Rapid") }, isError = wrong, suffix = { Text("u") })
            }
        }
        compose.onNodeWithText("Rapid").assertTextContains("120")
        compose.onNodeWithText("Rapid").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        wrong = true
        compose.onNodeWithText("Rapid").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Not valid"))
    }

    @Test
    fun `a state's filter runs before the text shows`() {
        val state = TextFieldState()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                SukraraTextField(
                    state,
                    { Text("Units") },
                    Modifier.testTag("field"),
                    inputTransformation = InputTransformation.byValue { _, new -> new.filter(Char::isDigit) },
                )
            }
        }
        compose.onNodeWithTag("field").performTextInput("4a5")
        assertEquals("45", state.text.toString())
    }

    @Test
    fun pictures() {
        var dark by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Column(
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((name, text, unit) in listOf(
                            Triple("Rapid", "4.5", "u"),
                            Triple("Long", "", "u"),
                            Triple("Carbs", "45", "g"),
                        )) {
                            SukraraTextField(
                                text,
                                {},
                                { Text(name) },
                                Modifier.weight(1f),
                                suffix = { Text(unit) },
                                textStyle = MaterialTheme.typography.titleLarge,
                            )
                        }
                    }
                    SukraraTextField("anna@example.com", {}, { Text("Email") }, Modifier.fillMaxWidth().testTag("email"))
                    SukraraTextField(
                        "secret",
                        {},
                        { Text("Password") },
                        Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                        supportingText = { Text("Stored on this phone only") },
                    )
                    SukraraTextField(
                        "ht!tp",
                        {},
                        { Text("Address") },
                        Modifier.fillMaxWidth(),
                        isError = true,
                        supportingText = { Text("This isn't a web address") },
                    )
                    SukraraTextField(
                        "",
                        {},
                        { Text("Site address") },
                        Modifier.fillMaxWidth(),
                        placeholder = { Text("https://example.com") },
                    )
                    SukraraTextField("Anna", {}, { Text("Name") }, Modifier.fillMaxWidth(), greyed = Greyed("One moment…"))
                }
            }
        }
        compose.onNodeWithTag("email").performClick()
        for (d in listOf(false, true)) {
            dark = d
            compose.waitForIdle()
            val out = File("build/outputs/fields").apply { mkdirs() }
            File(out, "fields-${if (d) "dark" else "light"}.png").outputStream().use {
                compose
                    .onRoot()
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
