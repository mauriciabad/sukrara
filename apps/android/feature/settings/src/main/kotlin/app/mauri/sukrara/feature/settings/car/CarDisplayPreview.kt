// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withScale
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.designsystem.rows.PreviewTile
import app.mauri.sukrara.designsystem.rows.PreviewTiles
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.LocalExampleQuiet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.autoImage
import app.mauri.sukrara.graph.autoText
import app.mauri.sukrara.graph.fullAreaImage
import app.mauri.sukrara.core.designsystem.R as DsR

// The same app area next to Maps for both pictures, measured on the Desktop Head Unit at 240 dpi.
private const val WIDTH = 1155
private const val HEIGHT = 954
private val PANE = Modifier.fillMaxWidth().aspectRatio(WIDTH.toFloat() / HEIGHT).clip(RoundedCornerShape(4))

/** Both choices are visible, even on a phone where one cannot be used. Choosing Compact never changes the music cover. */
@Composable
internal fun CarDisplayPreview(
    scene: CoverScene,
    choices: CarChoices,
    supportsFullArea: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val resources = LocalResources.current
    val quiet = LocalExampleQuiet.current
    val config = scene.config
    val model = scene.own ?: remember(scene.pump, resources, quiet) { ExampleCard.carModel(scene.pump, CardWords.of(resources), quiet) }
    val surface = CardSurface.SETTINGS_EXAMPLE
    val line = model.autoText(config, surface)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    // Even when the display is off, show what turning it on would do.
    val layout = CarChoices(screen = true, large = choices.large)
    val context = LocalContext.current
    val full =
        remember(model, config, layout, dark, context) {
            // The persistent action occupies the host's top 130 pixels, including its margins.
            val bitmap = layout.fullAreaImage(model, config, WIDTH, HEIGHT, dark, Rect(0, 130, WIDTH, HEIGHT))
            val canvas = Canvas(bitmap)
            val action = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF242526.toInt() }
            canvas.drawCircle(1089f, 66f, 48f, action)
            context.getDrawable(DsR.drawable.ds_ic_water_drop)?.apply {
                setBounds(1062, 39, 1116, 93)
                draw(canvas)
            }
            bitmap.asImageBitmap()
        }
    val compact = remember(model, config, layout) { if (line.current) layout.autoImage(model, config) else null }

    // Both car layouts show the same reading. The phone's alert actions, treatments and chart window don't belong here.
    val reading = if (line.current) A11y.value(model, config.bands.sane(), surface, config.unit, badge = false) else line.text
    val spoken = if (scene.own == null) stringResource(R.string.st_preview_spoken, reading) else reading

    val selected = if (supportsFullArea && choices.fullArea) 0 else 1
    PreviewTiles(
        tiles =
            listOf(
                PreviewTile(
                    stringResource(R.string.st_car_full_area),
                    greyed = greyedUnless(supportsFullArea, stringResource(R.string.st_car_full_area_github)),
                    spoken = spoken,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Image(full, contentDescription = null, modifier = PANE)
                        Text(stringResource(R.string.st_car_full_area_what), style = MaterialTheme.typography.bodyMedium)
                    }
                },
                PreviewTile(stringResource(R.string.st_car_compact), spoken = spoken) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactPane(compact, line.text)
                        Text(stringResource(R.string.st_car_compact_what), style = MaterialTheme.typography.bodyMedium)
                    }
                },
            ),
        selected = selected,
        // Tapping the already selected Compact option in Play must not overwrite the GitHub preference.
        onSelect = { if (it != selected && supportsFullArea) onSelect(it == 0) },
        pictureHeight = null,
        perRow = 1,
    )
}

/**
 * Android Auto owns this layout. Show its measured text and image slots at the scale of the full area above.
 * The text and optional bitmap are the actual outputs the car receives. A different host may omit the image.
 */
@Composable
private fun CompactPane(
    image: Bitmap?,
    reading: String,
) {
    val app = stringResource(DsR.string.ds_source_short_sukrara)
    val glucose = stringResource(R.string.st_bar_glucose)
    Spacer(
        PANE.drawWithCache {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val slot = RectF(756f, 90f, 1131f, 465f)
            onDrawBehind {
                drawContext.canvas.nativeCanvas.withScale(size.width / WIDTH, size.height / HEIGHT) {
                    drawColor(0xFF242526.toInt())
                    paint.color = 0xFFE8EAED.toInt()
                    paint.textSize = 48f
                    drawText(app, 36f, 64f, paint)
                    paint.textSize = 42f
                    drawText(glucose, 42f, 152f, paint)
                    paint.color = 0xFFBDC1C6.toInt()
                    paint.textSize = 36f
                    drawText(reading, 42f, 204f, paint)
                    if (image != null) drawBitmap(image, null, slot, paint)
                }
            }
        },
    )
}
