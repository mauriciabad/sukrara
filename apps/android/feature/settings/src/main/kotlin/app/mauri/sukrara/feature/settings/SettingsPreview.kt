// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette

/**
 * *Example* or *Your data* on every page's preview: one choice for all of them while Settings is open (the app keeps it
 * as long as a settings page is on its back stack), never stored: Settings opens on the example.
 */
class PreviewChoice {
    var yours by mutableStateOf(false)
}

/**
 * What the app puts in the pages' previews: the note of a follower's page ([note]), and the person's own card, live, as
 * home draws it, without a ground ([yours]: the whole card, or with `all` its header with room for every metric). The
 * app gives them, as another feature draws them; nothing in tests. [choice]: null (a page alone) = the page keeps its own.
 */
class OwnPreview(
    val note: @Composable () -> Unit = {},
    val yours: @Composable (all: Boolean) -> Unit = {},
    val choice: PreviewChoice? = null,
) {
    /** The page's own, without the app's. */
    internal val ownChoice = PreviewChoice()
}

/**
 * THE preview of a settings page (#315, docs/SETTINGS.md "Previews are real"): what the page changes, by the renderer,
 * on the card's ground, with made-up data ([example], with [config]: the person's settings) or their own, one tap apart.
 * [yoursGreyed] = why there is nothing of theirs to show. [line] = one line under the picture, on its ground, for what the
 * picture can't say (the trend's rate). It keeps its height whatever the page below changes.
 */
@Composable
fun SettingsPreview(
    example: ExampleCard.Picture,
    config: GraphConfig,
    own: OwnPreview,
    modifier: Modifier = Modifier,
    yoursGreyed: Greyed? = null,
    line: (@Composable (yours: Boolean) -> String)? = null,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val header = example is ExampleCard.Header
    PreviewFrame(own, modifier, yoursGreyed, PaddingValues(horizontal = 12.dp, vertical = if (header) 20.dp else 12.dp)) { yours ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (yours) {
                own.yours(header)
            } else {
                val spoken =
                    stringResource(
                        R.string.st_preview_spoken,
                        ExampleCard.describe(example, config, words, CardSurface.SETTINGS_EXAMPLE, LocalExampleQuiet.current),
                    )
                ExamplePicture(
                    example,
                    config,
                    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
                )
            }
            line?.let { Text(it(yours), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
        }
    }
}

/** Whether a page's previews show the person's own data now ([SettingsPreview], [PreviewFrame]). */
@Composable
internal fun OwnPreview.showsYours(yoursGreyed: Greyed?): Boolean = (choice ?: ownChoice).yours && yoursGreyed == null

/** What [SettingsPreview] is made of, for a picture of another kind: the note, the ground (or [ground] false: it has its own) and the two buttons. */
@Composable
internal fun PreviewFrame(
    own: OwnPreview,
    modifier: Modifier = Modifier,
    yoursGreyed: Greyed? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    ground: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    content: @Composable (yours: Boolean) -> Unit,
) {
    val choice = own.choice ?: own.ownChoice
    val yours = own.showsYours(yoursGreyed)
    Column(modifier) {
        own.note()
        Column(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PreviewGround(Modifier.fillMaxWidth(), bare = !ground) {
                Box(Modifier.padding(if (ground) padding else PaddingValues())) { content(yours) }
            }
            ExampleOrYours(yours, yoursGreyed) { choice.yours = it }
        }
    }
}

/** M3 Expressive's connected buttons (what replaced segmented buttons) under the preview. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExampleOrYours(
    yours: Boolean,
    yoursGreyed: Greyed?,
    onChoose: (Boolean) -> Unit,
) {
    val haptics = rememberHaptics()
    val colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright)
    Row(
        Modifier.padding(top = 10.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        for (own in listOf(false, true)) {
            Greyable(yoursGreyed.takeIf { own }) { usable ->
                ToggleButton(
                    checked = yours == own,
                    onCheckedChange = {
                        if (yours != own) haptics.tick()
                        onChoose(own)
                    },
                    // a choice of two, as a radio button reads it
                    modifier = Modifier.semantics { role = Role.RadioButton },
                    enabled = usable,
                    shapes =
                        if (own) {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        },
                    colors = colors,
                ) { Text(stringResource(if (own) R.string.st_preview_yours else R.string.st_preview_example)) }
            }
        }
    }
}

/**
 * THE ground of a preview: white in light, as a widget's and what the renderer clears around its marks with; the page's
 * raised surface in dark. Outlined with Android's contrast at high: white on the light page is told apart by 1.2:1 only.
 * [bare]: none of it, for a picture that has its own.
 */
@Composable
internal fun PreviewGround(
    modifier: Modifier = Modifier,
    bare: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier,
        shape = if (bare) RectangleShape else RoundedCornerShape(28.dp),
        color = if (bare) Color.Transparent else previewGround(),
        border = if (highContrast() && !bare) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        content = content,
    )
}

/** [PreviewGround]'s colour, for a picture drawn on it. */
@Composable
internal fun previewGround(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.surface.luminance() < 0.5f) scheme.surfaceContainerHigh else Color(GraphPalette.of(false).bg)
}

/** Android's contrast set to medium or high (Settings › Accessibility › Colour contrast). */
@Composable
internal fun highContrast(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    val context = LocalContext.current
    return remember(context) { (context.getSystemService(UiModeManager::class.java)?.contrast ?: 0f) >= 0.5f }
}

/** One short line about the preview above it. */
@Composable
internal fun PreviewNote(
    text: String,
    modifier: Modifier = Modifier,
) = Text(
    text,
    modifier.padding(horizontal = 32.dp, vertical = 8.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
