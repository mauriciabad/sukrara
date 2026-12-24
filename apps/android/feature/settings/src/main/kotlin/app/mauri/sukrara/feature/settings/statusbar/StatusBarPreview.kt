// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.content.Context
import android.graphics.Paint
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.designsystem.icons.NotificationAppIcon
import app.mauri.sukrara.feature.settings.LocalExampleQuiet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ChipFace
import app.mauri.sukrara.graph.ChipRoom
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.NotificationArt
import app.mauri.sukrara.graph.NotificationCard
import app.mauri.sukrara.graph.NotificationPicture
import app.mauri.sukrara.graph.RangeState
import app.mauri.sukrara.graph.StatusInk
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.ValueGlyphs
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.core.graph.R as GraphR

/**
 * What the status bar shows in the page's pictures: the made-up high and rising glucose, or the person's own now. The
 * words ([BarParts]), their colours ([StatusInk]) and the icons ([ValueGlyphs]) are the ones the chip, the System UI
 * module and the notification use.
 */
data class BarScene(
    /** The glucose as the card says it; null = none yet. */
    val look: GlucoseLook?,
    val mgdl: Int?,
    /** The pump's active insulin; null = none sent. */
    val insulin: BarInsulin?,
    val config: GraphConfig,
    /** When the reading is from and when it is looked at (epoch s): an old one's time is what the chip shows. */
    val at: Long = 0,
    val now: Long = at,
    /** The end of the warm-up the notification counts down to (epoch s): its chip is the timer; null = none. */
    val warmupEnd: Long? = null,
) {
    val arrows: ArrowStyle get() = config.arrows
    val unit: GlucoseUnit get() = config.unit

    /** The words as [shows] orders them. */
    fun parts(shows: BarText): BarParts? = look?.let { BarParts.of(it, insulin, shows, arrows) }

    /** The chip as the notification posts it with [shows] ([ChipFace], the notification's own); null = none (no value). */
    fun chip(shows: BarText): ChipFace? = look?.let { ChipFace.of(it, at, insulin, shows, unit) }

    /** The arrow alone, as the chip's icon is. */
    val rate: Double? get() = look?.rate?.takeIf { look.trend == TrendMark.ARROW }
    val band: Int? get() = look?.band?.takeIf { look.trend == TrendMark.ARROW }

    companion object {
        /** The example's, with the person's settings ([config]); [pump]: with active insulin. */
        fun example(
            config: GraphConfig,
            pump: Boolean,
        ) = BarScene(
            ExampleCard.highLook(CardSurface.NOTIFICATION_ICON_PREVIEW, config.unit),
            ExampleCard.HIGH_MGDL,
            BarInsulin(ExampleCard.INSULIN).takeIf { pump },
            config,
        )
    }
}

/**
 * Android's Live Update chip with Sukrara's icon and text in it: System UI draws it (`OngoingActivityChip`: 24 dp, the
 * small icon in a 22 dp box, labelLargeEmphasized; surfaceDim, onSurface, a 2 px outlineVariant), so only the icon and
 * the text are ours, never a colour, and the icon is always first. Both are [ChipFace]'s, as the notification posts them
 * with [shows] on this phone; nothing without a value, as there. [beside] another app's chip Android leaves only its icon:
 * the arrow, or the number while *Hide the chip* knows of the other one ([ChipBeside.SHARES]). Checked by eye on each
 * Android version.
 */
@Composable
internal fun ChipPicture(
    scene: BarScene,
    shows: BarText,
    modifier: Modifier = Modifier,
    beside: ChipBeside? = null,
) {
    val c = MaterialTheme.colorScheme
    val look = scene.look ?: return
    val face = scene.chip(shows) ?: return
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val text = remember(context, configuration, face, scene.now, beside) { if (beside == null) face.fit(context, scene.now) else null }
    val line = with(LocalDensity.current) { 2f.toDp() }
    Row(
        modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(c.surfaceDim)
            .border(line, c.outlineVariant, CircleShape)
            .padding(start = 2.dp, end = if (text == null) 2.dp else 8.dp)
            .clearAndSetSemantics { this[ChipShown] = listOfNotNull(face.mark.name, text) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (text == null && beside != ChipBeside.ALONE) {
                val number = remember(look, scene.arrows) { ChipRoom.icon(look, scene.arrows).asImageBitmap() }
                Image(number, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(c.onSurface))
            } else {
                BarSign(scene, face.mark, c.onSurface, Modifier.size(15.dp))
            }
        }
        if (text != null) {
            Text(
                text,
                color = c.onSurface,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Another app's chip, as directions show it: the turn, and the time to it while Android leaves the chip its text. */
@Composable
private fun OtherChipPicture(whole: Boolean) {
    val c = MaterialTheme.colorScheme
    val line = with(LocalDensity.current) { 2f.toDp() }
    Row(
        Modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(c.surfaceDim)
            .border(line, c.outlineVariant, CircleShape)
            .padding(start = 5.dp, end = if (whole) 8.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SystemIcon(TURN, c.onSurface)
        if (whole) {
            val time = "4 min" // i18n-ok: the same in both languages
            Text(time, color = c.onSurface, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** The chip while a new sensor warms up: the timer to [BarScene.warmupEnd], its icon alone once that is over. */
@Composable
private fun WarmupChipPicture(left: Long) {
    val c = MaterialTheme.colorScheme
    val line = with(LocalDensity.current) { 2f.toDp() }
    val text = left.takeIf { it > 0 }?.let(DateUtils::formatElapsedTime)
    Row(
        Modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(c.surfaceDim)
            .border(line, c.outlineVariant, CircleShape)
            .padding(start = 5.dp, end = if (text == null) 5.dp else 8.dp)
            .clearAndSetSemantics { this[ChipShown] = listOfNotNull("WARMUP", text) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(painterResource(DsR.drawable.ds_ic_timer), null, Modifier.size(16.dp), tint = c.onSurface)
        text?.let { Text(it, color = c.onSurface, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

/** What a [ChipPicture] shows, its icon first, for the tests that hold it to the posted chip (no screen reader reads it). */
internal val ChipShown = SemanticsPropertyKey<List<String>>("ChipShown")

/** The status bar text as the System UI module writes it ([BarParts]), the glucose in its range's colour on this bar ([colour]). */
@Composable
internal fun BarTextPicture(
    scene: BarScene,
    shows: BarText,
    colour: Boolean,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val parts = scene.parts(shows) ?: BarParts(listOf(BarParts.Sign(BarParts.Mark.NO_READINGS)))
    val struck = scene.look?.strike == true
    val range = scene.mgdl?.takeIf { colour && !struck }?.let { StatusInk.of(it, scene.config.bands, ink.toArgb()) }
    val glucose = (range?.let { Color(it) } ?: ink).copy(alpha = if (struck) 0.5f else 1f)
    val text =
        buildAnnotatedString {
            for (p in parts.pieces()) {
                when (val part = p.part) {
                    is BarParts.Word -> {
                        val color = if (part.insulin) ink.copy(alpha = if (part.struck) 0.5f else 1f) else glucose
                        withStyle(SpanStyle(color = color, textDecoration = TextDecoration.LineThrough.takeIf { part.struck })) {
                            append(part.text)
                        }
                    }

                    is BarParts.Sign -> {
                        appendInlineContent(SIGN, p.text)
                    }

                    null -> {
                        append(p.text)
                    }
                }
            }
        }
    val mark = parts.parts.firstNotNullOfOrNull { (it as? BarParts.Sign)?.mark }
    Text(
        text,
        modifier.clearAndSetSemantics {},
        fontSize = BAR_TEXT,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        inlineContent =
            if (mark == null) {
                emptyMap()
            } else {
                mapOf(
                    SIGN to
                        InlineTextContent(Placeholder(0.95.em, 0.95.em, PlaceholderVerticalAlign.TextCenter)) {
                            BarSign(scene, mark, glucose, Modifier.fillMaxSize())
                        },
                )
            },
    )
}

private const val SIGN = "sign"
private val BAR_TEXT = 15.sp

/** [mark] as the status bar draws it: the arrow in the person's look, the ring, or a state's icon. */
@Composable
private fun BarSign(
    scene: BarScene,
    mark: BarParts.Mark,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    when (mark) {
        BarParts.Mark.ARROW, BarParts.Mark.RING -> {
            Canvas(modifier) {
                val arrow = mark == BarParts.Mark.ARROW
                drawIntoCanvas {
                    val cv = it.nativeCanvas
                    cv.save()
                    cv.translate(size.width / 2, size.height / 2)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink.toArgb() }
                    ValueGlyphs.mark(
                        cv,
                        scene.rate.takeIf { arrow },
                        scene.band.takeIf { arrow },
                        scene.arrows,
                        size.width,
                        p,
                        length = size.width,
                    )
                    cv.restore()
                }
            }
        }

        BarParts.Mark.NO_READINGS, BarParts.Mark.ENDED -> {
            val sign = if (mark == BarParts.Mark.ENDED) GraphR.drawable.monitor_ic_sensor_ended else GraphR.drawable.monitor_ic_no_readings
            Icon(painterResource(sign), null, modifier, tint = ink)
        }
    }
}

/** The glucose notification's icon as it is posted ([NotificationIconPreview.bitmap]), [size] square. */
@Composable
internal fun IconPicture(
    icon: NotificationIcon,
    scene: BarScene,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val m = modifier.size(size).clearAndSetSemantics {}
    val tint = ColorFilter.tint(MaterialTheme.colorScheme.onSurface)
    val look = scene.look
    when {
        icon == NotificationIcon.App -> {
            Image(painterResource(DsR.drawable.ds_ic_status_sukrara), null, m, colorFilter = tint)
        }

        look != null && icon != NotificationIcon.None -> {
            val bitmap =
                remember(icon, look, scene.arrows, scene.insulin) {
                    NotificationIconPreview.bitmap(icon, look, scene.arrows, scene.insulin)
                }
            bitmap?.let { Image(it.asImageBitmap(), null, m, colorFilter = tint) }
        }
    }
}

/** The notification's icon without a value, as it is posted. */
@Composable
private fun StateIcon(
    look: GlucoseLook?,
    ink: Color,
) {
    val sign =
        when (look?.state) {
            GlucoseLook.State.NO_READINGS -> GraphR.drawable.monitor_ic_no_readings
            GlucoseLook.State.ENDED -> GraphR.drawable.monitor_ic_sensor_ended
            else -> DsR.drawable.ds_ic_status_sukrara
        }
    Icon(painterResource(sign), null, Modifier.size(16.dp), tint = ink)
}

/** What the pictures of the phone's top show: the choices of the page. */
data class BarChoice(
    val style: NotificationStyle,
    val shows: BarText = BarText.GLUCOSE,
    val icon: NotificationIcon = NotificationIcon.DEFAULT,
    val position: String = HookPosition.DEFAULT,
    val colour: Boolean = true,
)

/**
 * A phone's status bar: the clock, what [choice] puts there, the system icons. [all]: with the VPN and Bluetooth icons the
 * placements are named after, and without the notification's icon. [other]: beside another app's Live Update, with what
 * Sukrara's chip does then ([ChipBeside.ALONE]: nothing, *Hide the chip* is off). Android shows no notification's icon then.
 */
@Composable
internal fun StatusBarStrip(
    choice: BarChoice,
    scene: BarScene,
    modifier: Modifier = Modifier,
    all: Boolean = false,
    other: ChipBeside? = null,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val inText = choice.style == NotificationStyle.Text
    val at: @Composable (String) -> Unit = { if (inText && choice.position == it) BarTextPicture(scene, choice.shows, choice.colour) }
    Row(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(horizontal = 16.dp)
            .clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        at(HookPosition.BEFORE_CLOCK)
        Text("19:00", color = ink, fontSize = BAR_TEXT, lineHeight = 20.sp, fontWeight = FontWeight.Medium) // i18n-ok: a clock
        at(HookPosition.AFTER_CLOCK)
        // the warm-up's countdown is a chip whatever the choice (#344)
        val warmup = scene.warmupEnd?.takeIf { scene.look?.state == GlucoseLook.State.WARMING_UP }
        if (other != null) {
            OtherChipPicture(whole = other == ChipBeside.HIDES || scene.chip(choice.shows) == null)
            if (other != ChipBeside.HIDES) ChipPicture(scene, choice.shows, beside = other)
        }
        if (warmup != null && other == null) WarmupChipPicture(warmup - scene.now)
        if (warmup == null && other == null && choice.style == NotificationStyle.Chip) {
            // no value, no chip: the notification's icon alone
            if (scene.chip(choice.shows) == null) StateIcon(scene.look, ink) else ChipPicture(scene, choice.shows)
        }
        if (warmup == null && !all && (choice.style == NotificationStyle.Icon || inText) && choice.icon != NotificationIcon.None) {
            if (scene.look?.shown == false) StateIcon(scene.look, ink) else IconPicture(choice.icon, scene, 16.dp)
        }
        Spacer(Modifier.weight(1f))
        at(HookPosition.LEFT_OF_ICONS)
        at(HookPosition.SLOT_PREFIX)
        if (all) Icon(painterResource(DsR.drawable.ds_ic_key), null, Modifier.size(15.dp), tint = ink)
        at("${HookPosition.SLOT_PREFIX}vpn")
        if (all) Icon(painterResource(DsR.drawable.ds_ic_bluetooth), null, Modifier.size(15.dp), tint = ink)
        at("${HookPosition.SLOT_PREFIX}bluetooth")
        at(HookPosition.DEFAULT)
        SystemIcon(SIGNAL, ink)
        at("${HookPosition.SLOT_PREFIX}mobile")
        SystemIcon(WIFI, ink)
        at("${HookPosition.SLOT_PREFIX}wifi")
        Battery(ink)
    }
}

private const val WIFI =
    "M12.01 21.49L23.64 7c-.45-.34-4.93-4-11.64-4C5.28 3 .81 6.66.36 7l11.63 14.49.01.01.01-.01z"
private const val SIGNAL = "M2 22h20V2z"
private const val TURN = "M17.17 11l-1.59 1.59L17 14l4-4-4-4-1.41 1.41L17.17 9H9c-1.1 0-2 .9-2 2v9h2v-9z"

@Composable
private fun SystemIcon(
    path: String,
    ink: Color,
) {
    val shape = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(Modifier.size(15.dp)) { scale(size.width / 24f, Offset.Zero) { drawPath(shape, ink) } }
}

@Composable
private fun Battery(ink: Color) =
    Canvas(Modifier.size(22.dp, 12.dp)) {
        val w = size.width - 2.5.dp.toPx()
        val corner = CornerRadius(3.5.dp.toPx())
        val faint = ink.copy(alpha = 0.35f)
        drawRoundRect(faint, size = Size(w, size.height), cornerRadius = corner)
        drawRoundRect(ink, size = Size(w * 0.8f, size.height), cornerRadius = corner)
        drawRoundRect(
            faint,
            Offset(w + 1.dp.toPx(), size.height * 0.3f),
            Size(1.5.dp.toPx(), size.height * 0.4f),
            CornerRadius(1.dp.toPx()),
        )
    }

/**
 * The top of the phone with the choice made: the status bar, and the notification that comes with it. With the chip it is
 * Android's own (a Live Update, matched to the Android 17 emulator's); else Sukrara's card ([notification], by the renderer).
 * Always as tall as with the notification's graph, so choosing below never moves the page. Its texts don't follow the
 * text size: it is a picture.
 */
@Composable
internal fun PhoneTop(
    choice: BarChoice,
    scene: BarScene,
    coloured: Boolean,
    notification: @Composable () -> NotificationPicture?,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < 0.5f
    val d = LocalDensity.current
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (dark) c.surfaceContainerLowest else c.surfaceContainerHighest)
            .border(1.dp, c.outlineVariant, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.TopCenter,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(d.density * PICTURE, 1f)) {
            Column(Modifier.height(306.dp).padding(top = 4.dp, bottom = 12.dp)) {
                StatusBarStrip(choice, scene)
                Spacer(Modifier.height(4.dp))
                when (choice.style) {
                    NotificationStyle.Off -> NoNotification()
                    NotificationStyle.Chip -> NotificationGround(null) { LiveUpdate(scene, notification()?.live.orEmpty()) }
                    else -> NotificationGround(scene.takeIf { coloured }) { ink -> CardNotification(ink, notification()?.card) }
                }
            }
        }
    }
}

/** How much smaller than on the phone the picture is. */
private const val PICTURE = 0.84f

@Composable
private fun NoNotification() {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(76.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                c.outline.copy(alpha = 0.6f),
                cornerRadius = CornerRadius(24.dp.toPx()),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
        Text(stringResource(R.string.st_bar_no_notification), color = c.onSurfaceVariant, fontSize = 14.sp)
    }
}

/** A notification as the shade draws it: the app's icon and its content; [coloured] = on that glucose's range colour. */
@Composable
private fun NotificationGround(
    coloured: BarScene?,
    content: @Composable (ink: Color) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val bg = coloured?.let { s -> s.look?.let { l -> s.mgdl?.let { NotificationCard.background(l, it, s.config) } } }
    val ink = bg?.let { Color(NotificationCard.ink(it)) } ?: c.onSurface
    val ground = bg?.let { Color(it) } ?: if (c.surface.luminance() < 0.5f) c.surfaceContainer else c.surfaceBright
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(ground)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
    ) {
        NotificationAppIcon()
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f)) { content(ink) }
    }
}

/** Android 17's Live Update: the range's word, then the glucose and the card's other [metrics] (value to label). */
@Composable
private fun LiveUpdate(
    scene: BarScene,
    metrics: List<Pair<String, String>>,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < 0.5f
    val range = scene.mgdl?.let { RangeState.of(it, scene.config.bands) }
    Column {
        Text(
            range?.let(words::range) ?: stringResource(R.string.st_bar_in_range),
            color = c.onSurface,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric(
                words.trendLabel(scene.band),
                listOfNotNull(scene.look?.text ?: BarParts.NO_DATA, scene.look?.arrowText).joinToString(" "),
                // Android's caution, not the range's colour
                if (range == null) {
                    c.onSurface
                } else if (dark) {
                    Color(0xFFE3C04B)
                } else {
                    Color(0xFF7C5F00)
                },
            )
            for ((value, label) in metrics) Metric(label, value)
        }
    }
}

@Composable
private fun RowScope.Metric(
    label: String,
    value: String,
    ink: Color = MaterialTheme.colorScheme.onSurface,
) = Column(Modifier.weight(1f)) {
    Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
    Text(value, color = ink, fontSize = 26.sp, lineHeight = 34.sp, maxLines = 1, softWrap = false)
}

/** Sukrara's own notification: its name, the way to fold it, and the card as the renderer draws it there. */
@Composable
private fun CardNotification(
    ink: Color,
    card: NotificationArt?,
) = Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sukrara", Modifier.weight(1f), color = ink, fontSize = 13.sp, lineHeight = 18.sp) // i18n-ok: the app's name
        Box(
            Modifier.size(28.dp, 20.dp).clip(CircleShape).background(ink.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(DsR.drawable.ds_ic_chevron_right), null, Modifier.size(14.dp).rotate(-90f), tint = ink)
        }
    }
    Spacer(Modifier.height(6.dp))
    card?.let {
        Image(it.header.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        Spacer(Modifier.height(4.dp))
        it.graph?.let { g -> Image(g.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) }
    }
}

/** The example's notification at the picture's width, drawn again only when what it shows changes. */
@Composable
internal fun exampleNotification(
    config: GraphConfig,
    pump: Boolean,
    coloured: Boolean,
): NotificationPicture {
    val context: Context = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val quiet = LocalExampleQuiet.current
    return remember(context, config, pump, coloured, dark, quiet) {
        ExampleCard.notification(context, pump, config, coloured, dark, CARD_DP, quiet)
    }
}

/** The notification card's column on a phone 411 dp wide. */
private const val CARD_DP = 291f
