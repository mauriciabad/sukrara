// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.graphics.Bitmap
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import kotlin.math.min
import app.mauri.sukrara.core.designsystem.R as DsR

/** Around the picture: always dark, like every photo editor, so its edges are seen. */
private val AROUND = Color(0xFF0E0F11)

/**
 * *Cover private parts* (#312): the picture on a dark page; a drag draws a black box, a box can be moved, resized by its
 * corners, deleted and undone. *Done* without boxes is fine too. [onDone] gets the boxes in the picture's own pixels:
 * the caller makes the new picture ([Pictures.covered]). TalkBack can't draw, so it is told what *Done* and *Close* do.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoverContent(
    picture: Bitmap,
    onClose: () -> Unit,
    onDone: (List<CoverBox>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = remember { runCatching { dynamicDarkColorScheme(context) }.getOrDefault(darkColorScheme()) }
    var boxes by remember(picture) { mutableStateOf(Boxes(picture.width.toFloat(), picture.height.toFloat())) }
    val haptics = rememberHaptics()
    val talkBack = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LightBars()
    MaterialTheme(colors, typography = MaterialTheme.typography) {
        Surface(modifier.fillMaxSize(), color = AROUND, contentColor = colors.onSurface) {
            Column(Modifier.safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClose) {
                        Icon(painterResource(DsR.drawable.ds_ic_close), contentDescription = stringResource(R.string.st_cover_close))
                    }
                    Text(
                        stringResource(R.string.st_cover_title),
                        Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                    Button({
                        haptics.confirm()
                        onDone(boxes.all)
                    }) { Text(stringResource(R.string.st_rep_done)) }
                }
                Editor(picture, boxes, { boxes = it }, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp))
                Text(
                    stringResource(if (talkBack) R.string.st_cover_spoken else R.string.st_cover_hint),
                    Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                ) {
                    Greyable(greyedUnless(boxes.canUndo, stringResource(R.string.st_cover_undo_none))) { usable ->
                        IconButton({
                            haptics.tick()
                            boxes = boxes.undo()
                        }, enabled = usable) {
                            Icon(painterResource(DsR.drawable.ds_ic_undo), contentDescription = stringResource(R.string.st_cover_undo))
                        }
                    }
                    Greyable(greyedUnless(boxes.chosen != null, stringResource(R.string.st_cover_delete_none))) { usable ->
                        IconButton({
                            haptics.tick()
                            boxes = boxes.deleteChosen()
                        }, enabled = usable) {
                            Icon(painterResource(DsR.drawable.ds_ic_delete), contentDescription = stringResource(R.string.st_cover_delete))
                        }
                    }
                }
            }
        }
    }
}

/** The status bar's clock and icons are light on this dark page, in the light theme too, and as they were after it. */
@Composable
private fun LightBars() {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, view) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

@Composable
private fun Editor(
    picture: Bitmap,
    boxes: Boxes,
    onChange: (Boxes) -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = remember(picture) { picture.asImageBitmap() }
    val now by rememberUpdatedState(boxes)
    val change by rememberUpdatedState(onChange)
    val described = stringResource(R.string.st_cover_picture, boxes.all.size)
    val accent = MaterialTheme.colorScheme.primary
    val edge = MaterialTheme.colorScheme.onPrimary
    val haptics = rememberHaptics()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        // the whole picture always shows: what isn't seen can't be judged private
        val scale = min(constraints.maxWidth / picture.width.toFloat(), constraints.maxHeight / picture.height.toFloat())
        val shown = IntSize((picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1))
        Canvas(
            Modifier
                .size(with(density) { DpSize(shown.width.toDp(), shown.height.toDp()) })
                .background(Color.White)
                .testTag("cover-picture")
                .semantics { contentDescription = described }
                .pointerInput(picture, scale) {
                    val reach = 28.dp.toPx() / scale
                    val least = 6.dp.toPx() / scale
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        // one state for the gesture: the recomposition may come a frame later than the next move
                        var b = now.down(down.position.x / scale, down.position.y / scale, reach)
                        change(b)
                        while (true) {
                            val event = awaitPointerEvent()
                            val at = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (at.position != at.previousPosition) {
                                at.consume()
                                b = b.move(at.position.x / scale, at.position.y / scale)
                                change(b)
                            }
                            if (!at.pressed) break
                        }
                        val left = b.up(least)
                        if (left.all.size != now.all.size || left.canUndo) haptics.tick()
                        change(left)
                    }
                },
        ) {
            drawImage(image, dstSize = shown)
            boxes.all.forEachIndexed { i, box ->
                val at = Offset(box.left * scale, box.top * scale)
                val size = Size((box.right - box.left) * scale, (box.bottom - box.top) * scale)
                drawRect(Color.Black, at, size)
                if (i == boxes.chosen) {
                    drawRect(accent, at, size, style = Stroke(2.dp.toPx()))
                    for (x in listOf(box.left, box.right)) {
                        for (y in listOf(box.top, box.bottom)) {
                            drawCircle(edge, 9.dp.toPx(), Offset(x * scale, y * scale))
                            drawCircle(accent, 7.dp.toPx(), Offset(x * scale, y * scale))
                        }
                    }
                }
            }
        }
    }
}
