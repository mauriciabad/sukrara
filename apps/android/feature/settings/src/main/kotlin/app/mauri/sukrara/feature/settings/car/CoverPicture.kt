// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.mauri.sukrara.feature.settings.LocalExampleQuiet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.CarCover
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.CoverShape
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GlucoseCover
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.WheelTitle
import app.mauri.sukrara.graph.wheel
import kotlin.math.roundToInt

/** Whose glucose the page's covers have: the example's ([pump]: with a pump's active insulin), or the person's own card ([own]). */
@Immutable
internal data class CoverScene(
    val config: GraphConfig,
    val pump: Boolean,
    val own: CardModel? = null,
)

/** Android Auto's older side card, its width over its height, as the bench measured it (docs/58). */
private const val CARD_ASPECT = 410f / 700f

/** How a [CoverPicture] shows the cover. */
internal enum class CoverView {
    /** Whole, as cars with the redesign do. */
    WHOLE,

    /** On the older side card, which cuts it, dims it and writes the title over it; drawn here with bars for its words. */
    CARD,

    /** The square of it with the glucose, as wide as that card's cut: a look is told from another at a glance. */
    CLOSE,
}

/**
 * The cover of an example song with [scene]'s glucose as [cover] draws it: the car's own drawing ([GlucoseCover]), seen as
 * [view] says. Decorative: what is around it says it.
 */
@Composable
internal fun CoverPicture(
    scene: CoverScene,
    cover: CarCover,
    modifier: Modifier = Modifier,
    view: CoverView = CoverView.WHOLE,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val quiet = LocalExampleQuiet.current
    val art = remember { exampleArt() }
    val inCard = view == CoverView.CARD
    // the hairline keeps the dark card apart from a dark page
    val line = MaterialTheme.colorScheme.outlineVariant
    Spacer(
        modifier
            .aspectRatio(
                when (view) {
                    CoverView.WHOLE -> 1f / cover.shape.aspect
                    CoverView.CARD -> CARD_ASPECT
                    CoverView.CLOSE -> 1f
                },
            ).drawWithCache {
                val wide =
                    when (view) {
                        CoverView.WHOLE -> size.width
                        CoverView.CARD -> size.height / cover.shape.aspect
                        CoverView.CLOSE -> size.width / closeShare(cover.shape)
                    }
                val px = wide.roundToInt().coerceAtLeast(1)
                val config = scene.config
                val surface = CardSurface.SETTINGS_EXAMPLE
                val picture =
                    if (scene.own != null) {
                        GlucoseCover.image(art, scene.own, config, cover.options, cover.shape, px, surface)
                    } else {
                        ExampleCard.cover(art, scene.pump, cover.options, cover.shape, px, config, words, surface, quiet)
                    }.asImageBitmap()
                val accent =
                    if (!inCard) {
                        null
                    } else if (scene.own != null) {
                        GlucoseCover.accent(scene.own, config)
                    } else {
                        ExampleCard.coverAccent(scene.pump, config, words, quiet)
                    }
                val round = CornerRadius(minOf(size.width, size.height) * CORNER)
                val edge = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), round)) }
                val left = (size.width - picture.width) / 2f
                val top = if (view == CoverView.CLOSE) size.height / 2 - picture.height * closeMiddle(cover.shape) else 0f
                onDrawBehind {
                    clipPath(edge) {
                        drawImage(picture, Offset(left, top))
                        if (inCard) drawCard(accent?.let(::Color) ?: PLAIN_PLAY)
                    }
                    if (inCard) drawPath(edge, line, style = Stroke(1.dp.toPx()))
                }
            },
    )
}

/**
 * What a car shows behind the wheel with *Glucose behind the wheel*, about as large as there: the small cover as the car gets it beside
 * [cover] on the card, and under it the example song's title with [scene]'s reading's time and date.
 */
@Composable
internal fun WheelPicture(
    scene: CoverScene,
    cover: CarCover,
) {
    // an own number that isn't current never goes there
    val own = scene.own?.takeIf { GlucoseCover.accent(it, scene.config) != null }
    val title = WheelTitle.of(stringResource(R.string.st_car_wheel_song), WheelTitle.stamp(own?.latest?.t ?: ExampleCard.coverTime))
    val spoken = stringResource(R.string.st_car_wheel_spoken, title)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CoverPicture(scene.copy(own = own), cover.wheel(), Modifier.height(WHEEL))
        Text(title, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** The cover behind the wheel, some 2 cm in a real car, a bit smaller on the phone that is nearer. */
private val WHEEL = 88.dp

/** The share of the cover's width that [CoverView.CLOSE] shows, and where its glucose has its middle, down the height. */
private fun closeShare(shape: CoverShape) = if (shape == CoverShape.CROPPED) CARD_ASPECT else 1f

private fun closeMiddle(shape: CoverShape) = if (shape == CoverShape.CROPPED) 0.32f else 0.5f

/** What Android Auto puts over the cover on its side card: the grey veil, the song's words, its progress and the buttons. */
private fun DrawScope.drawCard(play: Color) {
    val w = size.width
    val h = size.height
    drawRect(VEIL)

    fun bar(
        x: Float,
        y: Float,
        wide: Float,
        high: Float,
        color: Color,
    ) = drawRoundRect(color, Offset(x * w, y * h), Size(wide * w, high * h), CornerRadius(high * h / 2))
    bar(0.04f, 0.755f, 0.5f, 0.024f, Color.White)
    bar(0.04f, 0.805f, 0.7f, 0.018f, Color.White.copy(alpha = 0.7f))
    bar(0.04f, 0.86f, 0.56f, 0.007f, play)
    bar(0.62f, 0.86f, 0.34f, 0.007f, Color.White.copy(alpha = 0.3f))
    bar(0.04f, 0.89f, 0.3f, 0.085f, play)
    val middle = 0.9325f * h
    for (x in listOf(0.165f, 0.2f)) {
        drawRect(Color.Black, Offset(x * w, middle - 0.018f * h), Size(0.018f * w, 0.036f * h))
    }
    skip(0.575f * w, middle, next = false)
    skip(0.885f * w, middle, next = true)
}

/** The *previous* or *next* sign around [x], [y]. */
private fun DrawScope.skip(
    x: Float,
    y: Float,
    next: Boolean,
) {
    val r = 0.017f * size.height
    val way = if (next) 1 else -1
    val arrow =
        Path().apply {
            moveTo(x + way * r * 0.5f, y)
            lineTo(x - way * r, y - r)
            lineTo(x - way * r, y + r)
            close()
        }
    drawPath(arrow, Color.White)
    val bar = r * 0.35f
    drawRect(Color.White, Offset(x + way * r * 0.8f - bar / 2, y - r), Size(bar, 2 * r))
}

/** What the older card leaves of the cover, measured from two known colours (docs/58): 27 % of it under this grey. */
private val VEIL = Color(0xFF4A4B53).copy(alpha = 0.73f)

/** The play button while no value is current. */
private val PLAIN_PLAY = Color(0xFFDADAE0)

private const val CORNER = 0.07f

/** The example song's cover: a sun over the hills, light and dark parts as a real one has, without a word on it. */
private fun exampleArt(): Bitmap {
    val side = ART.toFloat()
    val bitmap = createBitmap(ART, ART)
    val cv = android.graphics.Canvas(bitmap)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, side, 0xFF3D5A80.toInt(), 0xFFF4A261.toInt(), Shader.TileMode.CLAMP)
    cv.drawRect(0f, 0f, side, side, p)
    p.shader = null
    p.color = 0xFFFFE3B3.toInt()
    cv.drawCircle(side * 0.62f, side * 0.46f, side * 0.24f, p)

    fun hill(
        color: Int,
        left: Float,
        top: Float,
        right: Float,
    ) {
        p.color = color
        val path = android.graphics.Path()
        path.moveTo(0f, side * left)
        path.quadTo(side * 0.45f, side * top, side, side * right)
        path.lineTo(side, side)
        path.lineTo(0f, side)
        path.close()
        cv.drawPath(path, p)
    }
    hill(0xFFE07A5F.toInt(), 0.62f, 0.42f, 0.78f)
    hill(0xFF81604F.toInt(), 0.92f, 0.66f, 0.66f)
    hill(0xFF2F3E46.toInt(), 0.8f, 1.02f, 0.84f)
    return bitmap
}

private const val ART = 480
