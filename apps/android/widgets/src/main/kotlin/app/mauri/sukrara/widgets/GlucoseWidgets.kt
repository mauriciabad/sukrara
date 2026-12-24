// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.graph.CardStyle
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.SensorBadge
import app.mauri.sukrara.graph.cardModelOf
import app.mauri.sukrara.graph.widgetCardStyle
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * The three home-screen widgets: registered card surfaces (contracts/graph/surfaces/surfaces.json) that draw the one
 * card ([GlucoseCard]) into a bitmap at each placement's real size: the size Glance composes for ([SizeMode.Exact] →
 * [LocalSize]) is the one the launcher reports, which can be wrong, so the measured one ([WidgetProbe]) wins, and the
 * picture is shown at its own aspect ratio, never stretched. The background and the text take the phone's dynamic
 * colours ([widgetPalette]), as in the PoC. A widget only chooses its size, its place's settings ([widgetCardStyle] with
 * the placement's overrides) and the part; its words for TalkBack come from the renderer ([describeCard]).
 */

/** The widget kinds and their registered card surfaces. */
enum class WidgetKind(
    val surface: CardSurface,
) {
    VALUE(CardSurface.WIDGET_VALUE),
    GRAPH(CardSurface.WIDGET_GRAPH),
    COMBINED(CardSurface.WIDGET_COMBINED),
    ;

    fun widget(): GlanceAppWidget =
        when (this) {
            VALUE -> ValueWidget()
            GRAPH -> GraphWidget()
            COMBINED -> CombinedWidget()
        }

    /** Its receiver (the launcher's broadcasts; the redraw alarm asks whether one is placed). */
    val receiver: Class<out CardWidgetReceiver>
        get() =
            when (this) {
                VALUE -> ValueWidgetReceiver::class.java
                GRAPH -> GraphWidgetReceiver::class.java
                COMBINED -> CombinedWidgetReceiver::class.java
            }
}

/** The margin inside the widget around the card: a ring's laurel or crown shows there instead of being cut. */
private const val MARGIN_DP = 10f

/**
 * The share of the RemoteViews bitmap limit (screen width × height × 4 × 1.5 bytes) one picture may use: Glance keeps
 * one bitmap per reported size (portrait + landscape), so each stays under a third with room to spare.
 */
private const val SHARE_OF_LIMIT = 1.5f / 3f

/**
 * The home-screen widgets' colours (#181, as in the PoC): the phone's dynamic colours (Material You) for the background
 * and the text, Sukrara's range colours for the values. The background is Glance's own widget background
 * (`glance_colorWidgetBackground`: system_accent2_50 / system_accent2_800), so what the card erases around its marks
 * matches what is behind it.
 */
fun widgetPalette(
    context: Context,
    dark: Boolean,
): GraphPalette {
    fun c(
        light: Int,
        night: Int,
    ) = context.getColor(if (dark) night else light)
    return GraphPalette.of(dark).copy(
        bg = c(android.R.color.system_accent2_50, android.R.color.system_accent2_800),
        ink = c(android.R.color.system_on_surface_light, android.R.color.system_on_surface_dark),
        inkSoft = c(android.R.color.system_on_surface_variant_light, android.R.color.system_on_surface_variant_dark),
        grid = c(android.R.color.system_outline_variant_light, android.R.color.system_outline_variant_dark),
    )
}

/** The card's model for [frame] (the phone's language), a pump card's with the pump hub's state at the frame's time. */
fun widgetModel(
    context: Context,
    frame: WidgetFrame,
): CardModel = cardModelOf(frame.glucose, frame.treatments, frame.now, CardWords.of(context.resources), frame.slots, frame.pumpCard)

/** The card style of [kind] for the placement with [overrides]. */
fun widgetStyle(
    kind: WidgetKind,
    frame: WidgetFrame,
    overrides: WidgetOverrides,
): CardStyle = widgetCardStyle(kind.surface, frame.config, overrides.toPlace())

/**
 * A widget's picture, the one entry every home-screen widget draws through: the card for [kind] at [wDp] × [hDp] dp of
 * widget (margins included), drawn at the density of the [screen] it is on unless that would pass [SHARE_OF_LIMIT] of the
 * limit, in the night palette when [dark].
 */
fun renderWidget(
    context: Context,
    kind: WidgetKind,
    wDp: Float,
    hDp: Float,
    frame: WidgetFrame,
    overrides: WidgetOverrides,
    screen: WidgetScreen = WidgetScreen.PHONE,
    dark: Boolean = frame.dark,
): Bitmap {
    RoundedFont.init(context)
    val metrics = context.resources.displayMetrics
    val density = screen.density ?: metrics.density
    // the limit counts the phone's pixels, whatever screen the widget is on; a car's day and night pictures share it
    val maxPixels = metrics.widthPixels.toFloat() * metrics.heightPixels * SHARE_OF_LIMIT / if (screen.car) 2 else 1
    val d = density * min(1f, sqrt(maxPixels / (wDp * density * hDp * density)))
    val pad = MARGIN_DP * d
    val bmp =
        Bitmap.createBitmap(
            (wDp * d).roundToInt().coerceAtLeast(16),
            (hDp * d).roundToInt().coerceAtLeast(16),
            Bitmap.Config.ARGB_8888,
        )
    val canvas = Canvas(bmp).apply { translate(pad, pad) }
    val w = (bmp.width - 2 * pad).coerceAtLeast(1f)
    val h = (bmp.height - 2 * pad).coerceAtLeast(1f)
    val model = widgetModel(context, frame)
    val style = widgetStyle(kind, frame, overrides)
    // the chart's words follow the system font size (the renderer caps it)
    val fontScale = context.resources.configuration.fontScale
    GlucoseCard.draw(canvas, w, h, model, style, widgetPalette(context, dark), d, kind.surface, CardPart.ALL, fontScale = fontScale)
    return bmp
}

/** The renderer's decision about the value a widget shows (the description and the tap follow it). */
fun widgetLook(
    model: CardModel,
    unit: GlucoseUnit,
): GlucoseLook {
    val latest = model.latest
    val sensor = SensorBadge.look(model.sensor, model.nowS, latest?.t, model.words)
    return GlucoseCard.face(latest, model.nowS, sensor, CardSurface.WIDGET_DESCRIPTION, unit, model.words.locale)
}

/**
 * What a widget says to TalkBack: the card's one sentence ([A11y.card]: the value, its alert, the slots, the chart
 * summary; a graph-only widget how old its chart is). A follower's widget starts with the wearer's name.
 */
fun describeCard(
    context: Context,
    kind: WidgetKind,
    frame: WidgetFrame,
    overrides: WidgetOverrides,
): String {
    val model = widgetModel(context, frame)
    val style = widgetStyle(kind, frame, overrides)
    val sentence = A11y.card(model, style, CardSurface.WIDGET_DESCRIPTION)
    val name =
        frame.glucose.name
            ?.takeIf { frame.glucose.spec?.theirs == true }
    return if (name != null) context.getString(R.string.widget_desc_follower, name, sentence) else sentence
}

/** What a tap on the widget for [frame] does ([WidgetTap]). */
fun widgetTap(
    context: Context,
    frame: WidgetFrame,
): WidgetTap {
    val model = widgetModel(context, frame)
    return WidgetTap.of(spec = frame.glucose.spec, look = widgetLook(model, frame.config.unit))
}

/** One widget kind as a Glance widget: composes the updater's frame at the placement's size. */
abstract class CardWidget(
    private val kind: WidgetKind,
) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val host = context.widgetsHost
        host.awaitReady()
        val updater = host.widgets.updater
        val first = updater.current()
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val frame by updater.frame.collectAsState()
            WidgetContent(kind, frame ?: first, appWidgetId)
        }
    }

    /** The picker's and the pin dialog's picture: the same card over a sample day ([previewFrame]), at each size. */
    override val previewSizeMode = SizeMode.Responsive(kind.previewSizes)

    override suspend fun providePreview(
        context: Context,
        widgetCategory: Int,
    ) {
        val frame = previewFrame(java.time.Instant.now(), isDark(context))
        provideContent { PreviewContent(kind, frame) }
    }

    /**
     * A placement was removed: forget its settings and recheck the home banner. Glance runs this inside the
     * receiver's own `goAsync`, so the process stays up until it's done (the receiver must not call `goAsync` again).
     */
    override suspend fun onDelete(
        context: Context,
        glanceId: GlanceId,
    ) {
        val host = context.widgetsHost
        host.awaitReady()
        host.widgets.forget(GlanceAppWidgetManager(context).getAppWidgetId(glanceId))
    }
}

@Composable
internal fun WidgetContent(
    kind: WidgetKind,
    frame: WidgetFrame,
    appWidgetId: Int,
) {
    val context = LocalContext.current
    val reported: DpSize = LocalSize.current
    val overrides = frame.placements[appWidgetId]
    // the launcher's reported size can be wrong (Pixel Launcher): draw for the measured one
    val (w, h) = frame.placements.realSize(appWidgetId, reported.width.value, reported.height.value)
    val options = LocalAppWidgetOptions.current
    val screen = remember(options, frame) { WidgetScreen.of(context, options, frame.car) }
    val description = remember(frame, overrides) { describeCard(context, kind, frame, overrides) }
    if (screen.car) {
        CarContent(kind, frame, overrides, DpSize(w.dp, h.dp), screen, description)
    } else {
        ScreenContent(kind, frame, overrides, DpSize(w.dp, h.dp), screen, description)
    }
}

/** On the phone, or on a monitor: in the phone's own light or dark look; a tap is [WidgetTap]. */
@Composable
private fun ScreenContent(
    kind: WidgetKind,
    frame: WidgetFrame,
    overrides: WidgetOverrides,
    size: DpSize,
    screen: WidgetScreen,
    description: String,
) {
    val context = LocalContext.current
    val bitmap =
        remember(frame, size, overrides, screen) {
            renderWidget(context, kind, size.width.value, size.height.value, frame, overrides, screen)
        }
    val tap = remember(frame) { WidgetTap.intent(context, widgetTap(context, frame)) }
    Box(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(Color(widgetPalette(context, frame.dark).bg))
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .clickable(actionStartActivity(tap)),
    ) {
        // at its own aspect ratio: a size a few dp off leaves a sliver of background, never a stretched card
        Image(
            ImageProvider(bitmap),
            contentDescription = description,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

/**
 * On a car's screen (#366): the card for the day and for the night, since only the car knows which of the two it shows. A tap
 * does nothing: whatever it could open is on the phone, and Android Auto answers with *Try on your phone instead*, to a driver.
 */
@Composable
private fun CarContent(
    kind: WidgetKind,
    frame: WidgetFrame,
    overrides: WidgetOverrides,
    size: DpSize,
    screen: WidgetScreen,
    description: String,
) {
    val context = LocalContext.current
    val card =
        remember(frame, size, overrides, screen, description) {
            fun picture(dark: Boolean) =
                Icon.createWithBitmap(renderWidget(context, kind, size.width.value, size.height.value, frame, overrides, screen, dark))
            RemoteViews(context.packageName, R.layout.widget_car_card).apply {
                setIcon(R.id.widget_car_card, "setImageIcon", picture(dark = false), picture(dark = true))
                setContentDescription(R.id.widget_car_card, description)
            }
        }
    val background =
        ColorProvider(day = Color(widgetPalette(context, dark = false).bg), night = Color(widgetPalette(context, dark = true).bg))
    Box(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(background)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius),
    ) {
        AndroidRemoteViews(card, GlanceModifier.fillMaxSize())
    }
}

/** A preview: the picture only (no tap, nothing to describe beyond the widget's own label). */
@Composable
private fun PreviewContent(
    kind: WidgetKind,
    frame: WidgetFrame,
) {
    val context = LocalContext.current
    val size: DpSize = LocalSize.current
    val bitmap = remember(size) { renderWidget(context, kind, size.width.value, size.height.value, frame, WidgetOverrides()) }
    Box(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(Color(widgetPalette(context, frame.dark).bg))
            .cornerRadius(android.R.dimen.system_app_widget_background_radius),
    ) {
        // the picker lays a preview out at its own size: at the picture's aspect ratio, never stretched
        Image(
            ImageProvider(bitmap),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

class ValueWidget : CardWidget(WidgetKind.VALUE)

class GraphWidget : CardWidget(WidgetKind.GRAPH)

class CombinedWidget : CardWidget(WidgetKind.COMBINED)

/** A widget kind's receiver: tells the home banner what's placed (a removed placement: [CardWidget.onDelete]). */
abstract class CardWidgetReceiver(
    kind: WidgetKind,
) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = kind.widget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        context.widgetsHost.widgets.presence
            .refresh()
    }

    /** Placed or resized: the reported size changed, so the real one is measured again ([WidgetProbe]). */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val host = context.widgetsHost
        host.widgets.resized(appWidgetId) { host.awaitReady() }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        context.widgetsHost.widgets.presence
            .refresh()
    }
}

class ValueWidgetReceiver : CardWidgetReceiver(WidgetKind.VALUE)

class GraphWidgetReceiver : CardWidgetReceiver(WidgetKind.GRAPH)

class CombinedWidgetReceiver : CardWidgetReceiver(WidgetKind.COMBINED)
