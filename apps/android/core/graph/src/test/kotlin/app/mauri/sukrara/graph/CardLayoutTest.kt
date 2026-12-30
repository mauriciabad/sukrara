// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.min

/**
 * The layout rules of contracts/graph/layout (rules.json over scenes.json; expect.json = the answers the Mac checks
 * too), run on the renderer itself. Every registered card surface is drawn with the style its entry path uses (the
 * widgets' [widgetCardStyle], the notification's [notificationCardStyle], the app panel's
 * [GraphConfig.appPanelStyle]) at its sizes and parts from surfaces.json ([shapesAreTheRegisteredCardSurfaces] keeps
 * them equal): every rule must hold across all of them, and every shared answer they produce must equal expect.json
 * (this test never rewrites it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CardLayoutTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private val d = 1f

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        ClockText.hour24Source = null
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private val sceneFile by lazy { Fixtures.read("layout/scenes.json") }
    private val rulesFile by lazy { Fixtures.read("layout/rules.json") }
    private val now by lazy { sceneFile["now"].long()!! }

    private class Scene(
        val id: String,
        val readings: List<GlucosePoint>,
        val treatments: List<Treatment>,
        val sensor: SensorInfo?,
        /** scenes.json `pause`: LibreView's maintenance, `until` s from now (none = no end known). */
        val pause: CardPause? = null,
        /** scenes.json `pump`: a pump card's input (as pump/slots.json). */
        val pump: PumpCard? = null,
    )

    /**
     * One stand-in surface: the parts it draws (each with its height; 0 = the size's), and its sizes. [boxes] = a surface
     * that lays its parts out itself (the lock-screen widget): each part's box in the size, from its real layout.
     */
    private class Shape(
        val id: String,
        val place: GraphPlace,
        val parts: List<Pair<CardPart, Float>>,
        val sizes: List<Pair<Float, Float>>,
        val boxes: ((Float, Float) -> List<Pair<CardPart, RectF>>)? = null,
        val style: (GraphConfig) -> CardStyle,
    )

    /**
     * One surface × size × scene × settings render: a card surface's [layouts], or a glyph surface's [faces] (its
     * [GlucoseCard.face], what it writes or reads out; [unit] = the settings' unit).
     */
    private class Render(
        val shape: String,
        val size: String,
        val scene: String,
        val settings: String,
        val layouts: List<CardLayout>,
        val faces: List<GlucoseLook> = emptyList(),
        val unit: GlucoseUnit = GlucoseUnit.MGDL,
    ) {
        val glyph: Boolean get() = layouts.isEmpty()

        override fun toString() = "$shape $size"
    }

    /** Readings every 5 min from -days to -age, a triangle wave lo..hi with the period, then the `last` reading. */
    private fun scenes(): List<Scene> =
        sceneFile["scenes"]!!.jsonArray.map { it.jsonObject }.map { o ->
            val days = o["days"].long() ?: 0
            val readings =
                if (days == 0L) {
                    emptyList()
                } else {
                    val lo = o["lo"].long()!!.toInt()
                    val hi = o["hi"].long()!!.toInt()
                    val period = o["period"].long()!!
                    val half = period / 2
                    val first = now - days * 86_400
                    val last = now - o["age"].long()!!
                    val out = ArrayList<GlucosePoint>()
                    var t = first
                    while (t < last) {
                        val k = Math.floorMod(t - first, period)
                        val tri = if (k <= half) k else period - k
                        out += GlucosePoint(t, (lo + (hi - lo) * tri / half).toInt(), null)
                        t += 300
                    }
                    out += GlucosePoint(last, o["last"].long()!!.toInt(), o["rate"].double())
                    out
                }
            val trs =
                o["treatments"]?.jsonArray.orEmpty().map { it.jsonObject }.map {
                    val at = Instant.ofEpochSecond(now + it["t"].long()!!)
                    Treatment(
                        it["id"].str()!!,
                        TreatmentKind.entries.first { k -> k.id == it["k"].str() },
                        it["a"].double()!!,
                        at,
                        note = it["n"].str().orEmpty(),
                        modifiedAt = at,
                        origin = TreatmentOrigin.Phone,
                    )
                }
            val sensor =
                o["sensor"]?.jsonObject?.let {
                    SensorInfo(
                        now + it["start"].long()!!,
                        now + it["end"].long()!!,
                        now + it["warmupEnd"].long()!!,
                    )
                }
            val pause = o["pause"]?.jsonObject?.let { CardPause(it["until"].long()?.let { u -> now + u }) }
            val pump = o["pump"]?.jsonObject?.let { PumpFixture.card(it, now) }
            Scene(o["id"].str()!!, readings, trs, sensor, pause, pump)
        }

    /** scenes.json `settings`: id, the GraphConfig it runs with and the phone's 24-hour setting. */
    private fun settings(): List<Triple<String, GraphConfig, Boolean>> =
        sceneFile["settings"]!!.jsonArray.map { it.jsonObject }.map { o ->
            var x = GraphConfig()
            if (o["sensorTime"].bool() == false) x = x.copy(appSensorTime = false)
            o["side"].bool()?.let { x = x.copy(side = it) }
            o["slots"].str()?.let { x = x.copy(slots = GraphText.parseSlots(it)!!) }
            o["metrics"].str()?.let { x = x.copy(appMetrics = it.toInt()) }
            if (o["metricsFit"].str() == GraphSettings.FIT_SMALLER) x = x.copy(metricsSmaller = true)
            if (o["metricsSide"].str() == GraphSettings.SIDE_LEFT) x = x.copy(mainLeft = true)
            if (o["temporary"].str() == GraphSettings.TEMPORARY_BEFORE) x = x.copy(temporaryBefore = true)
            o["lines"]?.jsonArray?.let { l -> x = x.copy(lines = l.map { it.long()!!.toInt() }) }
            o["gridHours"].long()?.let { x = x.copy(gridHours = it.toInt()) }
            o["high"].long()?.let { x = x.copy(bands = x.bands.copy(high = it.toInt())) }
            o["unit"].str()?.let { x = x.copy(unit = GlucoseUnit.of(it)) }
            o["arrows"].str()?.let { x = x.copy(arrows = ArrowStyle.of(it)) }
            when (val m = o["marks"]) {
                null -> {}

                is JsonPrimitive -> {
                    x = x.copy(marks = MarkShow.ALL)
                }

                is JsonObject -> {
                    x =
                        x.copy(
                            marks =
                                MarkShow.parse(
                                    m.entries.joinToString(",") { (k, v) ->
                                        "$k:" +
                                            v.jsonArray.joinToString("+") { it.str()!! }
                                    },
                                ),
                        )
                }

                else -> {
                    error("marks: $m")
                }
            }
            Triple(o["id"].str()!!, x, o["hour24"].bool() ?: true)
        }

    private fun sizes(id: String): List<Pair<Float, Float>> {
        val reg =
            Fixtures
                .read("surfaces/surfaces.json")["android"]!!
                .jsonObject["surfaces"]!!
                .jsonArray
                .map { it.jsonObject }
        return reg.first { it["id"].str() == id }["sizes"]!!.jsonArray.map { s ->
            s.jsonArray.let {
                it[0].double()!!.toFloat() to
                    it[1].double()!!.toFloat()
            }
        }
    }

    private fun full(
        c: GraphConfig,
        p: GraphPlace,
        graph: Boolean = true,
    ) = c.beside(
        CardStyle(
            graph = if (graph) c.graphStyle(c.hours(p), p) else null,
            sensorTime = c.sensorTime(p),
            // a card without a chart still colours the value and the rings by the user's bands
            bands = c.bands,
            unit = c.unit,
        ),
        p,
    )

    /** The registered card surfaces' shapes (surfaces.json parts and sizes). */
    private fun shapes() =
        listOf(
            // the widgets' real style (WidgetStyle.kt, what :widgets draws with)
            Shape("widget-value", GraphPlace.WIDGETS, listOf(CardPart.ALL to 0f), sizes("widget-value")) {
                widgetCardStyle(CardSurface.WIDGET_VALUE, it)
            },
            Shape("widget-graph", GraphPlace.WIDGETS, listOf(CardPart.ALL to 0f), sizes("widget-graph")) {
                widgetCardStyle(CardSurface.WIDGET_GRAPH, it)
            },
            Shape("widget-combined", GraphPlace.WIDGETS, listOf(CardPart.ALL to 0f), sizes("widget-combined")) {
                widgetCardStyle(CardSurface.WIDGET_COMBINED, it)
            },
            // the panel's real style (GraphConfig.appPanelStyle, what HomeCard's PanelCard draws with)
            Shape("app-panel", GraphPlace.APP, listOf(CardPart.HEADER to 120f, CardPart.GRAPH to 180f), sizes("app-panel")) {
                it.appPanelStyle()
            },
            // the notification's real style (WidgetStyle.kt notificationCardStyle, what :monitor draws with) and boxes
            // (NotificationCard, expanded): the value 48 dp tall, up to two slots 64 dp tall beside it, the chart below
            Shape(
                "notification",
                GraphPlace.NOTIFICATION,
                listOf(CardPart.VALUE to 0f, CardPart.SLOTS to 0f, CardPart.GRAPH to 0f),
                sizes("notification"),
                boxes = { w, _ ->
                    val slotsW = min(w * 0.5f, 2 * 64f + 6f)
                    listOf(
                        CardPart.VALUE to RectF(0f, 0f, (w - slotsW - 6f) * d, 48 * d),
                        CardPart.SLOTS to RectF(0f, 0f, slotsW * d, 64 * d),
                        CardPart.GRAPH to RectF(0f, 0f, w * d, 96 * d),
                    )
                },
            ) { notificationCardStyle(it) },
            // the Sensor ready page's real style (WidgetStyle.kt sensorReadyCardStyle, what :feature:sensor draws with)
            Shape("sensor-ready", GraphPlace.APP, listOf(CardPart.VALUE to 0f), sizes("sensor-ready")) {
                sensorReadyCardStyle(it)
            },
            // the alarm page's real style (WidgetStyle.kt alarmCardStyle, what :feature:home's AlarmCard draws with)
            Shape("alarm", GraphPlace.NOTIFICATION, listOf(CardPart.ALL to 0f), sizes("alarm")) { alarmCardStyle(it) },
            // the lock-screen widget's real style and boxes (WidgetStyle.kt lockWidgetCardStyle / lockWidgetBoxes, what
            // :widgets draws with), around a centred 76 dp lock icon, with the default background (frosted glass: boxed)
            Shape(
                "lock-widget",
                GraphPlace.WIDGETS,
                listOf(CardPart.VALUE to 0f, CardPart.SLOTS to 0f, CardPart.GRAPH to 0f),
                sizes("lock-widget"),
                boxes = { w, h -> lockWidgetBoxes(w * d, h * d, LockHole.centred(w), d, LockBackground.DEFAULT.boxed) },
            ) { lockWidgetCardStyle(it) },
            // the card guide's style (Guide.kt: the app panel's) and boxes: each picture one part in a box of its own
            Shape(
                "guide",
                GraphPlace.APP,
                listOf(CardPart.VALUE to 0f, CardPart.SLOTS to 0f, CardPart.GRAPH to 0f),
                sizes("guide"),
                boxes = { _, _ ->
                    listOf(
                        CardPart.VALUE to RectF(0f, 0f, Guide.VALUE_W * d, Guide.VALUE_H * d),
                        CardPart.SLOTS to RectF(0f, 0f, Guide.slotsWidth(3) * d, Guide.SLOTS_H * d),
                        CardPart.GRAPH to RectF(0f, 0f, Guide.WIDE_W * d, Guide.GRAPH_H * d),
                    )
                },
            ) { it.appPanelStyle() },
            // the song's cover (GlucoseCover.kt): the parts the card itself draws on it, in their boxes with an old reading and
            // the graph; the rest of it is GlucoseCoverTest's
            Shape(
                "music-cover",
                GraphPlace.APP,
                listOf(CardPart.VALUE to 0f, CardPart.GRAPH to 0f),
                sizes("music-cover"),
                boxes = { w, _ -> GlucoseCover.cardBoxes(w * d) },
            ) { GlucoseCover.style(it, CoverOptions(CoverLook.GRAPH)) },
            Shape(
                "android-auto",
                GraphPlace.APP,
                listOf(CardPart.VALUE to 0f, CardPart.GRAPH to 0f),
                sizes("android-auto"),
                boxes = { w, _ -> GlucoseCover.cardBoxes(w * d) },
            ) { GlucoseCover.style(it, CoverOptions(CoverLook.GRAPH)) },
            // the settings' example (ExampleCard.kt): the app panel's style, the whole card
            Shape("settings-example", GraphPlace.APP, listOf(CardPart.ALL to 0f), sizes("settings-example")) { it.appPanelStyle() },
            // Layout coverage only, not a registered surface (not in the app; surfaces.json "about"): the shape the Mac
            // shares answers with in expect.json (a wide 3-ring lock-screen card). Drop it only together with the
            // expect.json answers it alone produces.
            Shape("lockscreen-shape", GraphPlace.WIDGETS, listOf(CardPart.ALL to 0f), listOf(380f to 200f, 360f to 170f)) {
                full(it, GraphPlace.WIDGETS)
            },
        )

    /**
     * The surfaces only Android has whose style no other surface shares: they keep every rule, but the answers they alone
     * give aren't the Mac's to follow, so expect.json leaves them out.
     */
    private val androidOnly = setOf("music-cover", "android-auto")

    /** The shapes that are layout coverage only, not surfaces of the app (see [shapes]). */
    private val coverageOnly = setOf("lockscreen-shape", "value-only-shape")

    /**
     * The shapes are the registry: one per Android card surface of surfaces.json with exactly its parts and sizes, so
     * a surface added, resized or split into other parts is drawn here the same round.
     */
    @Test
    fun shapesAreTheRegisteredCardSurfaces() {
        val registered =
            Fixtures
                .read("surfaces/surfaces.json")["android"]!!
                .jsonObject["surfaces"]!!
                .jsonArray
                .map { it.jsonObject }
                .filter { it["kind"].str() == "card" }
        val shapes = shapes().associateBy { it.id }
        assertEquals("card surfaces of surfaces.json", registered.map { it["id"].str()!! }.toSet(), shapes.keys - coverageOnly)
        for (s in registered) {
            val id = s["id"].str()!!
            val parts = s["parts"]!!.jsonArray.map { it.str()!! }
            assertEquals("$id parts", parts, shapes.getValue(id).parts.map { it.first.name.lowercase() })
            assertEquals("$id sizes", sizes(id), shapes.getValue(id).sizes)
            // its value among its parts, or the registry says why not (the Mac's LayoutTests checks the same)
            assertTrue(
                "$id draws $parts but not its value: or set \"no_value\" with the reason",
                s["no_value"] != null || parts.any { it in setOf("all", "header", "value") },
            )
        }
    }

    /** The glyph surfaces of surfaces.json: each takes the value from [GlucoseCard.face] ([renderAll] asks it as they do). */
    private fun glyphSurfaces(): List<CardSurface> {
        val ids =
            Fixtures
                .read("surfaces/surfaces.json")["android"]!!
                .jsonObject["surfaces"]!!
                .jsonArray
                .map { it.jsonObject }
                .filter { it["kind"].str() == "glyph" }
                .map { it["id"].str()!! }
        return ids.map { id -> CardSurface.entries.first { it.id == id } }
    }

    /** The alert settings' default mutes after insulin and carbs (the schema's defaults). */
    private val defaultMutes =
        MuteRule { t ->
            when (t.kind) {
                TreatmentKind.RapidInsulin -> SettingsSpec.MUTE_INSULIN.default
                TreatmentKind.Carbs -> SettingsSpec.MUTE_CARBS.default
                else -> null
            }?.let { t.at.epochSecond + (it * 60).toLong() }
        }

    /**
     * What the alert runtime says for a scene with the default thresholds, reduced to what these scenes
     * need: a current reading past the low / high threshold needs action, unless the newest carbs (low) / rapid insulin
     * (high) still mutes it (the default mutes; the Mac's DefaultAlertRules is the same).
     */
    private fun standInStatus(sc: Scene): CardStatus {
        val r = sc.readings.lastOrNull() ?: return CardStatus.None
        if (!Freshness.of(now - r.t).showGraph) return CardStatus.None
        val low =
            when {
                r.sgv < SettingsSpec.THRESHOLD_LOW.default -> true
                r.sgv > SettingsSpec.THRESHOLD_HIGH.default -> false
                else -> return CardStatus.None
            }
        val kind = if (low) TreatmentKind.Carbs else TreatmentKind.RapidInsulin
        val cover =
            sc.treatments
                .filter { it.kind == kind && it.at.epochSecond <= now }
                .mapNotNull { t -> defaultMutes.muteUntil(t)?.let { t to it } }
                .filter { it.second > now }
                .maxByOrNull { it.first.at }
        return cover?.let { (t, until) -> CardStatus.Taken(kind, t.at.epochSecond, until) } ?: CardStatus.Needed(lowSide = low)
    }

    /** Every scene × settings × shape × size; [fontScale] = the system font size the surfaces pass. */
    private fun renderAll(
        fontScale: Float = 1f,
        locale: Locale = Locale.US,
    ): List<Render> {
        val words = Scenes.words(locale)
        val pal = GraphPalette.of(false)
        val out = ArrayList<Render>()
        val scenes = scenes()
        for ((sid, cfg, h24) in settings()) {
            ClockText.hour24Source = { h24 }
            for (sc in scenes) {
                val model =
                    CardModel(
                        readings = sc.readings,
                        treatments = sc.treatments,
                        nowS = now,
                        words = words,
                        status = standInStatus(sc),
                        muteRule = defaultMutes,
                        sensor = sc.sensor,
                        pause = sc.pause,
                        pump = sc.pump,
                    )
                // the glyph surfaces (status bar, tile, notification text, widget description, read aloud): what
                // GlucoseCard.face says for the newest reading, the sensor and the unit, as each of them asks it; the
                // settings that change it (the unit) and the clock variants, as on the Mac (LayoutTests)
                if ((sid == "default" || sid == "mmol" || sid.startsWith("clock")) && sc.readings.isNotEmpty()) {
                    val latest = sc.readings.last()
                    val look = SensorBadge.look(sc.sensor, now, latest.t, words)
                    for (g in glyphSurfaces()) {
                        val face = GlucoseCard.face(latest, now, look, g, cfg.unit, words.locale)
                        out += Render(g.id, "-", sc.id, sid, emptyList(), listOf(face), cfg.unit)
                    }
                }
                for (shape in shapes()) {
                    val st = shape.style(cfg)
                    for ((w, h) in shape.sizes) {
                        val boxes = shape.boxes?.invoke(w, h)?.toMap()
                        val layouts =
                            shape.parts.mapNotNull { (part, ph) ->
                                // a laid-out part draws in its box (px); a part without one (no room) isn't drawn
                                val box = if (boxes != null) boxes[part] ?: return@mapNotNull null else null
                                val bw = box?.width()?.div(d) ?: w
                                val bh = box?.height()?.div(d) ?: if (ph > 0) ph else h
                                val bmp = Bitmap.createBitmap((bw * d).toInt(), (bh * d).toInt(), Bitmap.Config.ARGB_8888)
                                GlucoseCard
                                    .draw(
                                        Canvas(bmp),
                                        bw * d,
                                        bh * d,
                                        model,
                                        st,
                                        pal,
                                        d,
                                        CardSurface.TEST,
                                        part,
                                        fontScale = fontScale,
                                    ).also { bmp.recycle() }
                            }
                        out += Render(shape.id, "${w.toInt()}x${h.toInt()}", sc.id, sid, layouts)
                    }
                }
            }
        }
        return out
    }

    /**
     * The pump's band on every registered card surface size (contracts/graph/pump/floor.json `surfaces`): drawn where the
     * chart's area leaves the plot 56 dp beside it (PumpArea.fits), else it gives way, and never a plot under 56 dp.
     */
    @Test
    fun pumpBandFollowsTheRoomRuleOnEverySurface() {
        val sc = scenes().first { it.id == "live" }
        val iob =
            (0..144).map {
                app.mauri.sukrara.core.model.pump
                    .IobPoint(now - it * 300L, 1.0 + it % 7)
            }
        val pump =
            PumpCard(
                now,
                2.4,
                rate = 0.5,
                chart = PumpChart(iob, listOf(FloorSegment(FloorKind.HOLDING, now - 3600, now, true))),
            )
        val model = CardModel(sc.readings, sc.treatments, now, Scenes.words(), sensor = sc.sensor, pump = pump)
        val got = sortedMapOf<String, Boolean>()
        val problems = ArrayList<String>()
        val cfg = GraphConfig()
        for (shape in shapes().filter { it.id !in coverageOnly }) {
            val st = shape.style(cfg)
            for ((w, h) in shape.sizes) {
                val boxes = shape.boxes?.invoke(w, h)?.toMap()
                for ((part, ph) in shape.parts) {
                    val box = if (boxes != null) boxes[part] ?: continue else null
                    val bw = box?.width()?.div(d) ?: w
                    val bh = box?.height()?.div(d) ?: if (ph > 0) ph else h
                    val bmp = Bitmap.createBitmap((bw * d).toInt(), (bh * d).toInt(), Bitmap.Config.ARGB_8888)
                    val l = GlucoseCard.draw(Canvas(bmp), bw * d, bh * d, model, st, GraphPalette.of(false), d, CardSurface.TEST, part)
                    bmp.recycle()
                    val chart = l.first("chart")?.box ?: continue
                    val band = l.first("chart.pump.band") ?: continue
                    val drawn = band.box != null
                    val name = "${shape.id} ${w.toInt()}x${h.toInt()}"
                    got[name] = drawn
                    if (drawn != PumpArea.fits(chart.height(), d, d)) problems += "$name: band $drawn against the rule"
                    val plot = l.first("chart.plot")?.box
                    if (drawn && plot != null &&
                        plot.height() < PumpArea.MIN_PLOT_DP * d - 0.01f
                    ) {
                        problems += "$name: plot ${plot.height()}"
                    }
                }
            }
        }
        val want =
            Fixtures
                .read("pump/floor.json")["surfaces"]!!
                .jsonObject["android"]!!
                .jsonObject
                .mapValues { it.value.bool() }
        if (want !=
            got.toMap()
        ) {
            problems +=
                "floor.json surfaces.android should be: " + got.entries.joinToString(", ") { "\"${it.key}\": ${it.value}" }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /**
     * The badge stack and the dent on every registered card surface size (docs/50 "The dent"): the plot keeps its left
     * edge and its width with the stack as without it, the stack's rows sit under the plot, inside the chart, at most
     * four items with the sensor badge, and one row where the band gives way.
     */
    @Test
    fun pumpBadgesKeepThePlotsLeftEdgeOnEverySurface() {
        val sc = scenes().first { it.id == "live" }
        val iob =
            (0..144).map {
                app.mauri.sukrara.core.model.pump
                    .IobPoint(now - it * 300L, 1.0 + it % 7)
            }
        val bare = PumpCard(now, 2.4, rate = 0.5, chart = PumpChart(iob, emptyList()))
        val parts =
            listOf(
                PumpCard.Part(app.mauri.sukrara.core.model.pump.PartKind.Site, app.mauri.sukrara.core.model.pump.SiteLook.Set, days = -1),
                PumpCard.Part(app.mauri.sukrara.core.model.pump.PartKind.Insulin, units = 112.0, leftS = 180_000L),
                PumpCard.Part(app.mauri.sukrara.core.model.pump.PartKind.Battery, pct = 80.0, leftS = 352_800L),
            )
        val problems = ArrayList<String>()
        var stacks = 0
        val cfg = GraphConfig()
        for (shape in shapes().filter { it.id !in coverageOnly }) {
            val st = shape.style(cfg)
            for ((w, h) in shape.sizes) {
                val boxes = shape.boxes?.invoke(w, h)?.toMap()
                for ((part, ph) in shape.parts) {
                    val box = if (boxes != null) boxes[part] ?: continue else null
                    val bw = box?.width()?.div(d) ?: w
                    val bh = box?.height()?.div(d) ?: if (ph > 0) ph else h

                    fun draw(p: PumpCard): CardLayout {
                        val bmp = Bitmap.createBitmap((bw * d).toInt(), (bh * d).toInt(), Bitmap.Config.ARGB_8888)
                        val m = CardModel(sc.readings, sc.treatments, now, Scenes.words(), sensor = sc.sensor, pump = p)
                        return GlucoseCard
                            .draw(
                                Canvas(bmp),
                                bw * d,
                                bh * d,
                                m,
                                st,
                                GraphPalette.of(false),
                                d,
                                CardSurface.TEST,
                                part,
                            ).also {
                                bmp.recycle()
                            }
                    }
                    val a = draw(bare)
                    val b = draw(bare.copy(parts = parts))
                    val name = "${shape.id} ${w.toInt()}x${h.toInt()} $part"
                    val pa = a.first("chart.plot")?.box ?: continue
                    val pb = b.first("chart.plot")?.box
                    if (pb == null || abs(pa.left - pb.left) > 0.01f || abs(pa.right - pb.right) > 0.01f) {
                        problems += "$name: plot $pa with the stack $pb"
                        continue
                    }
                    val chart = b.first("chart")?.box ?: continue
                    val rows = b.all("chart.pump.badge").mapNotNull { it.box }
                    if (rows.isEmpty()) continue
                    stacks++
                    val sensor = b.first("chart.sensor")?.box != null
                    if (rows.size + (if (sensor) 1 else 0) > PumpBadges.MAX_ITEMS) problems += "$name: ${rows.size} rows"
                    for (r in rows) {
                        if (r.top < pb.bottom + 1 * d) problems += "$name: a row at ${r.top} reaches the plot (${pb.bottom})"
                        if (r.bottom > chart.bottom + 0.01f || r.left < chart.left - 0.01f) problems += "$name: a row outside the chart"
                    }
                    if (b.first("chart.pump.band")?.box == null && rows.size > 1 + (if (sensor) 0 else 1)) {
                        problems += "$name: ${rows.size} rows without the band"
                    }
                }
            }
        }
        assertTrue("no surface drew the stack", stacks > 0)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun strip(info: String) = info.replace(Regex("\\s*\\[[^]]*]"), "").replace(Regex("\\s*\\(no room\\)"), "").trim()

    private fun wh(
        w: Float,
        h: Float,
    ) = "${Math.round(w / d)}x${Math.round(h / d)}"

    /** The inputs a rule's `by` may name, for one render (the same facts as the Mac's -graphselftest). */
    private fun facts(r: Render): Map<String, String> {
        if (r.glyph) {
            // a glyph surface has no card style: only its scene, settings, unit and whether it shows a face
            return mapOf(
                "scene" to r.scene,
                "settings" to r.settings,
                "unit" to r.unit.key,
                "arrows" to ArrowStyle.TURNING.key,
                "face" to "${r.faces.isNotEmpty()}",
            ) +
                listOf("labels", "side", "hours", "sensorTime", "badge", "ground", "rangeSaid", "rings", "chart", "pctWide", "part", "box")
                    .associateWith { "-" } +
                mapOf("value" to "glyph", "graph" to "false", "lane2" to "false", "sensorShown" to "false")
        }
        val st = r.layouts.first().style
        val chart = r.layouts.firstNotNullOfOrNull { l -> l.first("chart")?.box }
        val slots = r.layouts.firstOrNull { it.first("slots") != null }
        val slotsBox = slots?.first("slots.box")?.box
        // a low, narrow card whose chart gave way to words (rules.json `lowCard`) is a card without one
        val graph = st.graph?.takeIf { r.layouts.none { l -> l.first("chart.gone") != null } }
        return mapOf(
            "scene" to r.scene,
            "settings" to r.settings,
            "unit" to st.unit.key,
            "arrows" to st.arrows.key,
            "face" to "${st.value || (st.graph != null && chart == null && r.layouts.any { it.part == CardPart.ALL })}",
            "value" to "${st.value}",
            // a chart without treatments (the song's cover) has its own answers for what the treatments decide
            "graph" to (if (graph?.treatments == false) "bare" else "${graph != null}"),
            "labels" to "${graph?.axisLabels ?: "-"}",
            "side" to "${graph?.side ?: "-"}",
            "hours" to "${graph?.windowS?.div(3600) ?: "-"}",
            "sensorTime" to "${st.sensorTime}",
            "badge" to "${st.badge}",
            // what the pills sit on (a colourised notification's range colour) and whether the title says the range
            "ground" to (st.ground?.let { Integer.toHexString(it) } ?: "-"),
            "rangeSaid" to "${st.rangeSaid}",
            "rings" to ringsSignature(st),
            "chart" to (chart?.let { wh(it.width(), it.height()) } ?: "-"),
            "pctWide" to (chart?.let { if (it.width() / d >= GlucoseGraph.PCT_MIN_WIDTH_DP) "1" else "0" } ?: "-"),
            "lane2" to "${r.layouts.any { it.first("chart.lane2") != null }}",
            "sensorShown" to "${r.layouts.any { l -> l.all("chart.sensor").any { !it.info.contains("(no room)") } }}",
            "part" to (slots?.part?.name?.lowercase() ?: "-"),
            "box" to (slotsBox?.let { wh(it.width(), it.height()) } ?: "-"),
        )
    }

    private fun ringsSignature(st: CardStyle) =
        st.rings.joinToString(",") { "${it.kind.name}:${it.windowS}:${it.range.name}:${if (it.marks) 1 else 0}" } +
            "|${if (st.byPump) "by pump" else "own"}|${if (st.last != null) "last" else "-"}"

    private fun descriptor(
        r: Render,
        rule: JsonObject,
    ): List<String> {
        val names = rule["elements"]!!.jsonArray.map { it.str()!! }.toSet()
        if (r.glyph) {
            return r.faces
                .flatMap(::faceElements)
                .filter { it.first in names }
                .map { "${it.first} ${it.second}".trim() }
                .sorted()
        }
        val box = rule["box"].bool() == true
        val chart = r.layouts.firstNotNullOfOrNull { it.first("chart")?.box }
        val els = r.layouts.flatMap { l -> l.elements.filter { it.name in names }.map { l to it } }
        if (rule["mode"].str() == "subset") return els.sortedBy { it.second.box?.left ?: 0f }.map { strip(it.second.info) }
        return els
            .map { (l, e) ->
                val b = e.box
                val geo =
                    if (box && b != null && chart != null) {
                        " @${CardLayout.dp(b.left - chart.left, l.d)},${CardLayout.dp(chart.bottom - b.top, l.d)}," +
                            "${CardLayout.dp(b.width(), l.d)}x${CardLayout.dp(b.height(), l.d)}"
                    } else {
                        ""
                    }
                "${e.name} ${strip(e.info)}".trim() + geo
            }.distinct()
            .sorted()
    }

    /** What a glyph surface shows of the value's place, named as the card's elements (the Mac's faceElements). */
    private fun faceElements(f: GlucoseLook): List<Pair<String, String>> =
        when (f.state) {
            GlucoseLook.State.VALUE -> {
                val band = f.band
                listOf(
                    "value.number" to (f.text.orEmpty() + if (f.strike) " struck" else ""),
                    // a glyph surface draws the face's mark in the person's style; the matrix renders them in the default
                    "value.trend" to
                        if (f.trend != TrendMark.ARROW || band == null) "ring" else TrendAngle.layoutInfo(band, ArrowStyle.TURNING),
                )
            }

            GlucoseLook.State.WARMING_UP -> {
                listOf("value.warmup" to f.warmup.orEmpty())
            }

            GlucoseLook.State.ENDED -> {
                listOf("value.ended" to "")
            }

            else -> {
                listOf("value.none" to f.state.name)
            }
        }

    private fun isSubsequence(
        a: List<String>,
        b: List<String>,
    ): Boolean {
        var i = 0
        for (x in b) if (i < a.size && a[i] == x) i++
        return i == a.size
    }

    @Test
    fun everySurfaceShapeFollowsTheSameRules() {
        val answers = sortedMapOf<String, String>()
        val renders = renderAll()
        val problems = ruleProblems(renders, answers)
        if (problems.isNotEmpty()) {
            fail("${problems.size} layout rule failures (contracts/graph/layout/rules.json):\n  " + problems.joinToString("\n  "))
        }
        compareAnswers(renders, answers)
    }

    /**
     * The same matrix with the card's Spanish words (#77: longer pills, "45 min", "8 d", the pump's "Insulina detenida",
     * "hace 22 min"): every surface still keeps every rule, pump cards included (the Mac's
     * `spanishWordsLayOutTheSameOnEverySurface`). The shared answers are English, so they aren't compared.
     */
    @Test
    fun spanishWordsFollowTheSameRules() {
        val es = Locale.forLanguageTag("es-ES")
        Locale.setDefault(es)
        val renders = renderAll(locale = es)
        val problems = ruleProblems(renders, sortedMapOf(), lang = "es")
        if (problems.isNotEmpty()) {
            fail(
                "${problems.size} layout rule failures in Spanish (contracts/graph/layout/rules.json):\n  " + problems.joinToString("\n  "),
            )
        }
    }

    /**
     * A large system font (2×: the chart's words at their 1.3× cap, `GlucoseGraph.MAX_TEXT_SCALE`) keeps every rule
     * too: the same pass over the same renders. The shared answers are the default size's (the Mac draws at 1×).
     */
    @Test
    fun largeFontFollowsTheSameRules() {
        val renders = renderAll(fontScale = 2f)
        val problems = ruleProblems(renders, sortedMapOf())
        // the words did grow: a treatment label is 1.3× as tall as at 1×
        val grown = renders.flatMap { it.layouts }.mapNotNull { it.first("chart.label")?.box }
        assertTrue("no render shows a treatment label at 2×", grown.isNotEmpty())
        assertTrue(
            "treatment labels at 2× are ${grown.map {
                it.height()
            }.distinct()} tall, want ${GlucoseGraph.TEXT_ROW_DP * GlucoseGraph.MAX_TEXT_SCALE}",
            grown.all { abs(it.height() / d - GlucoseGraph.TEXT_ROW_DP * GlucoseGraph.MAX_TEXT_SCALE) < 0.05f },
        )
        if (problems.isNotEmpty()) {
            fail(
                "${problems.size} layout rule failures at 2× font (contracts/graph/layout/rules.json):\n  " +
                    problems.joinToString("\n  "),
            )
        }
    }

    /** Every rule of rules.json over [renders]; the shared rules' answers go into [answers]. */
    private fun ruleProblems(
        renders: List<Render>,
        answers: MutableMap<String, String>,
        lang: String = "en",
    ): List<String> {
        val problems = ArrayList<String>()

        // the rules: same inputs → same elements, whatever the surface; shared rules give the answers the Mac checks
        for (rule in rulesFile["rules"]!!.jsonArray.map { it.jsonObject }) {
            val name = rule["name"].str()!!
            val by = rule["by"]!!.jsonArray.map { it.str()!! }
            val groups = renders.groupBy { r -> facts(r).let { f -> by.joinToString(";") { "$it=${f[it]}" } } }
            for ((key, rs) in groups) {
                val ds = rs.map { it to descriptor(it, rule) }
                val answer =
                    if (rule["mode"].str() == "subset") {
                        val longest = ds.maxBy { it.second.size }.second
                        for ((r, dd) in ds) if (!isSubsequence(dd, longest)) problems += "$name [$key]: $r shows $dd, not a cut of $longest"
                        longest
                    } else {
                        val distinct = ds.groupBy({ it.second }, { it.first })
                        if (distinct.size > 1) {
                            problems += "$name [$key] differs between surfaces:\n" +
                                distinct.entries.joinToString("\n") { (dd, who) -> "      $dd  ← ${who.distinct().take(4).joinToString()}" }
                        }
                        ds.first().second
                    }
                if (rule["shared"].bool() == true && rs.any { it.shape !in androidOnly }) {
                    answers["$name|$key"] = answer.joinToString(" | ")
                }
            }
        }

        // the gaps: a column is its widest drawn label plus one constant margin on each side
        for (g in rulesFile["gaps"]!!.jsonArray.map { it.jsonObject }) {
            val gap = g["gap"].double()!!
            val column = g["column"].str()!!
            var seen = 0
            for (r in renders) {
                for (l in r.layouts) {
                    val col = l.first(column)?.box ?: continue
                    val ls = l.all(g["labels"].str()!!).mapNotNull { e -> e.box?.let { e.info to it } }
                    if (ls.isEmpty()) {
                        problems += "$column: $r draws no labels"
                        continue
                    }
                    seen++
                    val alignRight = g["align"].str() == "right"
                    val each = ls.map { (_, b) -> (if (alignRight) col.right - b.right else b.left - col.left) / l.d }
                    val widest =
                        (if (alignRight) ls.minOf { it.second.left } - col.left else col.right - ls.maxOf { it.second.right }) / l.d
                    if (abs(widest - gap) > 0.05 || each.any { abs(it - gap) > 0.05 }) {
                        problems += "$column gaps on $r (${r.scene}/${r.settings}): widest $widest, aligned $each; want $gap"
                    }
                }
            }
            if (seen == 0) problems += "$column: no render shows it (gaps rule untested)"
        }

        // the sensor badge never moves a label: with and without it, the same layout
        val badge = rulesFile["badge"]!!.jsonObject
        val (withBadge, noBadge) = badge["compare"]!!.jsonArray.map { it.str()!! }
        val badgeEls = badge["elements"]!!.jsonArray.map { it.str()!! }.toSet()
        // an hour label the badge covers is left out but laid out as if drawn: compared as one
        val covered = badge["covered"].str()!!
        // and so is a first-row treatment label (#216): compared as a drawn one
        val labelCovered = badge["labelCovered"].str()!!
        val asDrawn = mapOf(covered to "time.text", labelCovered to "chart.label")

        fun badgeDesc(r: Render) =
            r.layouts
                .flatMap { l ->
                    l.elements.filter { it.name in badgeEls || it.name in asDrawn }.map { e ->
                        "${asDrawn[e.name] ?: e.name} ${e.info}" +
                            (
                                e.box?.let { b ->
                                    " @${CardLayout.dp(
                                        b.left,
                                        l.d,
                                    )},${CardLayout.dp(b.top, l.d)},${CardLayout.dp(b.right, l.d)},${CardLayout.dp(b.bottom, l.d)}"
                                }
                                    ?: ""
                            )
                    }
                }.sorted()
        var compared = 0
        for (r in renders.filter {
            it.settings == withBadge &&
                it.layouts.any { l -> l.all("chart.sensor").any { e -> !e.info.contains("(no room)") } }
        }) {
            val o =
                renders.firstOrNull { it.shape == r.shape && it.size == r.size && it.scene == r.scene && it.settings == noBadge }
                    ?: continue
            compared++
            val a = badgeDesc(r)
            val b = badgeDesc(o)
            if (a !=
                b
            ) {
                problems +=
                    "badge on $r (${r.scene}): the layout changes with the sensor badge: with ${a - b.toSet()} without ${b - a.toSet()}"
            }
        }
        if (compared == 0) problems += "badge: no render shows the sensor badge (rule untested)"
        // no hour label is drawn under the badge (#71)
        var coveredSeen = 0
        var labelCoveredSeen = 0
        val cut = GlucoseGraph.BADGE_CUT_DP
        for (r in renders) {
            for (l in r.layouts) {
                val s = l.first("chart.sensor.drawn")?.box ?: continue
                val erasedRight = s.right + cut * l.d
                coveredSeen += l.all(covered).size
                for (t in l.all("time.text")) {
                    val b = t.box ?: continue
                    if (b.left < erasedRight) problems += "badge on $r: the hour label '${t.info}' is drawn under the sensor badge"
                }
                labelCoveredSeen += l.all(labelCovered).size
                for (t in l.all("chart.label")) {
                    val b = t.box ?: continue
                    if (t.info.endsWith("lane0") && b.left < erasedRight && b.bottom > s.top && b.top < s.bottom) {
                        problems += "badge on $r: the treatment label '${t.info}' is drawn under the sensor badge"
                    }
                }
            }
        }
        if (coveredSeen == 0) problems += "badge: no render has an hour label under the badge (rule untested)"
        if (labelCoveredSeen == 0) problems += "badge: no render has a treatment label under the badge (rule untested)"

        // the distribution's erased outline: the dots plus one constant margin
        val dist = rulesFile["distribution"]!!.jsonObject
        if (abs(
                GlucoseGraph.PROFILE_PITCH - dist["pitch"].double()!!,
            ) > 1e-4 || abs(GlucoseGraph.PROFILE_R - dist["dot"].double()!!) > 1e-4 ||
            abs(GlucoseGraph.PROFILE_CUT - dist["cut"].double()!!) > 1e-4
        ) {
            problems +=
                "distribution: GlucoseGraph ${GlucoseGraph.PROFILE_PITCH}/${GlucoseGraph.PROFILE_R}/${GlucoseGraph.PROFILE_CUT}, rules.json $dist"
        }
        var cuts = 0
        for (r in renders) {
            for (l in r.layouts) {
                val cut = l.first("chart.distribution.cut")?.box ?: continue
                val dots = l.first("chart.distribution.dots")?.box ?: continue
                cuts++
                val right = (cut.right - dots.right) / l.d
                val top = (dots.top - cut.top) / l.d
                val want = dist["cut"].double()!!
                if (abs(right - want) > 0.05 ||
                    abs(top - want) > 0.05
                ) {
                    problems += "distribution cut on $r: right $right top $top, want $want"
                }
            }
        }
        if (cuts == 0) problems += "distribution: no render erases its outline (rule untested)"

        // a warming-up sensor's time left is labelled and never at a value's size
        val warmup = rulesFile["warmup"]!!.jsonObject
        val maxText = warmup["maxText"].double()!!
        val warmWords = warmup[if (lang == "en") "words" else lang]!!.jsonArray.map { it.str()!! }
        var warmShown = 0
        for (r in renders) {
            for (l in r.layouts) {
                val e = l.first("value.warmup") ?: continue
                warmShown++
                val size = (e.box?.height() ?: Float.MAX_VALUE) / l.d
                if (size > maxText + 0.05) problems += "warmup on $r: text ${size}dp, want ≤ $maxText"
                val text = l.first("value.warmup.text")?.info
                if (text == null ||
                    warmWords.none { text.startsWith(it) }
                ) {
                    problems += "warmup on $r: \"$text\" doesn't say $warmWords first"
                }
            }
        }
        if (warmShown == 0) problems += "warmup: no render shows a warming-up sensor (rule untested)"

        // the last-treatment ring: the time since it is the main number, the amount under it, both inside the ring (#206)
        problems += lastSlotProblems(renders)

        // one clock: every time a render draws follows its settings' 24-hour choice (the Mac's LayoutTests too)
        val hour24 = settings().associate { it.first to it.third }

        fun cycleOf(t: String): Boolean? =
            when {
                Regex("(?i)\\b(am|pm|a\\.[\\s\u00A0\u202F]?m\\.|p\\.[\\s\u00A0\u202F]?m\\.)").containsMatchIn(t) -> false
                Regex("\\d{1,2}:\\d{2}").containsMatchIn(t) -> true
                else -> null
            }
        for (r in renders) {
            val want = hour24.getValue(r.settings)
            val bad = r.layouts.flatMap { it.all("time.text") }.firstOrNull { e -> cycleOf(e.info)?.let { it != want } == true }
            if (bad !=
                null
            ) {
                problems += "clock: $r (${r.scene}/${r.settings}) shows \"${bad.info}\", want ${if (want) 24 else 12}-hour time"
            }
        }
        for (v in listOf("clock12", "clock24")) {
            val shown = renders.any { r -> r.settings == v && r.layouts.any { l -> l.all("time.text").any { cycleOf(it.info) != null } } }
            if (!shown) problems += "clock: no render in $v shows a time (rule untested)"
        }

        // treatment labels only up to maxHours
        val maxHours = rulesFile["treatmentLabels"]!!.jsonObject["maxHours"].long()!!
        assertTrue("treatmentLabels maxHours", GlucoseGraph.LABELS_MAX_S == maxHours * 3600)
        return problems
    }

    /** rules.json `lastSlot` (#206) on every render that shows the last-treatment slot (the Mac's LayoutTests too). */
    private fun lastSlotProblems(renders: List<Render>): List<String> {
        val rule = rulesFile["lastSlot"]!!.jsonObject
        val time = rule["time"].str()!!
        val amount = rule["amount"].str()!!
        val problems = ArrayList<String>()
        var shown = 0
        for (r in renders) {
            for (l in r.layouts) {
                val slots = l.all("slot").filter { it.info.startsWith("LAST ") }
                val times = l.all(time)
                val amounts = l.all(amount)
                if (slots.size != times.size || slots.size != amounts.size) {
                    problems += "lastSlot on $r: ${slots.size} last-treatment slots, ${times.size} $time, ${amounts.size} $amount"
                    continue
                }
                for ((i, s) in slots.withIndex()) {
                    shown++
                    val ring = s.box!!
                    val t = times[i]
                    val a = amounts[i]
                    val tb = t.box!!
                    val ab = a.box!!
                    if ('%' in t.info || '%' in a.info) problems += "lastSlot on $r: a '%' in \"${t.info}\" / \"${a.info}\""
                    if (t.info.isBlank()) problems += "lastSlot on $r: no time drawn"
                    if (tb.centerY() >=
                        ab.centerY()
                    ) {
                        problems += "lastSlot on $r: the time \"${t.info}\" isn't above the amount \"${a.info}\""
                    }
                    if (tb.height() <= ab.height()) {
                        problems +=
                            "lastSlot on $r: the time \"${t.info}\" (${tb.height() / l.d}dp) isn't larger than the amount (${ab.height() / l.d}dp)"
                    }
                    for ((what, b) in listOf(t.info to tb, a.info to ab)) {
                        val inside =
                            b.left >= ring.left - 0.05f && b.right <= ring.right + 0.05f &&
                                b.top >= ring.top - 0.05f && b.bottom <= ring.bottom + 0.05f
                        if (!inside) problems += "lastSlot on $r: \"$what\" $b runs out of its ring $ring"
                    }
                }
            }
        }
        if (shown == 0) problems += "lastSlot: no render shows the last-treatment slot (rule untested)"
        return problems
    }

    /** The shared [answers] these shapes produce against expect.json (or written into it with `-Dlayout.write=true`). */
    private fun compareAnswers(
        renders: List<Render>,
        answers: Map<String, String>,
    ) {
        // the shared answers: every one these shapes produce is the one the Mac checks against
        val expectFile = Fixtures.read("layout/expect.json")
        if (System.getProperty("layout.write") == "true") {
            // exactly Android's answers: its card and glyph surfaces cover every input the Mac's surfaces render (the
            // Mac fails an answer that isn't here), so an answer nobody renders any more goes
            val merged = answers.toSortedMap()

            // the file's own style: "/" escaped
            fun q(s: String) = JsonPrimitive(s).toString().replace("/", "\\/")
            val body = merged.entries.joinToString(",\n") { (k, v) -> "  ${q(k)}: ${q(v)}" }
            Fixtures.write("layout/expect.json", "{\n \"about\": ${expectFile["about"]},\n \"answers\": {\n$body\n }\n}\n")
            println("layout: wrote ${merged.size} answers to layout/expect.json")
            return
        }
        val expect = expectFile["answers"]!!.jsonObject
        val diffs =
            answers
                .filter { (k, v) ->
                    expect[k]?.str()?.let { it != v } == true
                }.map { (k, v) ->
                    "changed: $k\n      want ${expect[k].str()}\n      got  $v"
                }
        val matched = answers.keys.count { it in expect }
        assertTrue("no shared answer matched expect.json (the surfaces no longer cover its inputs)", matched > 0)
        if (diffs.isNotEmpty()) {
            fail("${diffs.size} of $matched shared answers differ from layout/expect.json:\n  " + diffs.take(30).joinToString("\n  "))
        }
        // exactly these answers: a new one, or one no surface renders any more, is a change to review (-Dlayout.write=true)
        val missing = answers.keys - expect.keys
        val gone = expect.keys - answers.keys
        if (missing.isNotEmpty() || gone.isNotEmpty()) {
            fail(
                "layout/expect.json is out of date: ${missing.size} new, ${gone.size} no surface renders any more " +
                    "(run with -Dlayout.write=true, review the diff, make the Mac follow):\n  " +
                    (missing.map { "new: $it" } + gone.map { "gone: $it" }).take(30).joinToString("\n  "),
            )
        }
        println("layout: ${renders.size} renders, $matched shared answers equal expect.json")
    }

    /**
     * The widgets look like the PoC's (#181, contracts/graph/widgets/poc.json): every case the PoC's renderer drew, drawn
     * here with the widgets' real style at the same card size, scene and settings, must show the same value, time,
     * trend, slots (with their numbers: no "%"), chart window and % column, and the number, the slots' row and the plot
     * within `boxTolerance` dp of the PoC's (the same Google Sans Flex). `differences` name what deliberately differs.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun widgetsLookLikeThePoc() {
        val file = Fixtures.read("widgets/poc.json")
        val tol = file["boxTolerance"].double()!!.toFloat()
        // drawn as the PoC's widgets were (native text measuring, a 3× screen)
        val pd = 3f
        // field → the scenes where the PoC's answer no longer holds, on purpose (with `numbers`: only its numbers)
        val differences =
            file["differences"]!!.jsonArray.map { it.jsonObject }.flatMap { o ->
                o["fields"]!!.jsonArray.map { f ->
                    Triple(f.str()!!, o["scenes"]!!.jsonArray.map { it.str()!! }.toSet(), o["numbers"].bool() == true)
                }
            }
        val digits = Regex("\\d+")
        val variants =
            file["settings"]!!.jsonObject.mapValues { (_, v) ->
                val o = v.jsonObject
                var x = GraphConfig()
                // the PoC's metrics, not today's defaults (#282)
                o["slots"].str()?.let { t -> x = x.copy(slots = GraphText.parseSlots(t)!!) }
                x
            }
        val scenes = scenes().associateBy { it.id }
        val words = Scenes.words()
        val surfaces =
            mapOf(
                "widget-value" to CardSurface.WIDGET_VALUE,
                "widget-graph" to CardSurface.WIDGET_GRAPH,
                "widget-combined" to CardSurface.WIDGET_COMBINED,
            )
        val problems = ArrayList<String>()
        val cases = file["cases"]!!.jsonArray.map { it.jsonObject }
        for (c in cases) {
            val surface = surfaces.getValue(c["surface"].str()!!)
            val (w, h) = c["card"]!!.jsonArray.map { it.double()!!.toFloat() }
            val sc = scenes.getValue(c["scene"].str()!!)
            val cfg = variants.getValue(c["settings"].str()!!)
            val model =
                CardModel(
                    readings = sc.readings,
                    treatments = sc.treatments,
                    nowS = now,
                    words = words,
                    status = standInStatus(sc),
                    muteRule = defaultMutes,
                    sensor = sc.sensor,
                    pause = sc.pause,
                    pump = sc.pump,
                )
            val bmp = Bitmap.createBitmap((w * pd).toInt(), (h * pd).toInt(), Bitmap.Config.ARGB_8888)
            val l =
                GlucoseCard.draw(
                    Canvas(bmp),
                    w * pd,
                    h * pd,
                    model,
                    widgetCardStyle(surface, cfg),
                    GraphPalette.of(false),
                    pd,
                    CardSurface.TEST,
                    CardPart.ALL,
                )
            bmp.recycle()
            val want = c["expect"]!!.jsonObject
            val got = pocAnswers(l)
            val id = "${c["surface"].str()} ${w.toInt()}x${h.toInt()} ${sc.id} ${c["settings"].str()}"
            for ((field, value) in got) {
                val differs = differences.filter { (f, scenes) -> f == field && sc.id in scenes }
                if (differs.any { !it.third }) continue
                val expected = want[field]
                if (differs.isNotEmpty()) {
                    val (a, b) = listOf(fixtureValue(expected), value).map { digits.replace(it.toString(), "#") }
                    if (a != b) problems += "$id: $field PoC $a, now $b (numbers masked)"
                    continue
                }
                val same =
                    when (field) {
                        "boxes" -> {
                            val boxes = (value as Map<*, *>)
                            if (expected == null) {
                                boxes.isEmpty()
                            } else {
                                // a box named in `differences` as "boxes.<name>" no longer matches the PoC's, on purpose
                                val skipped =
                                    differences
                                        .filter { (f, scenes) ->
                                            f.startsWith("boxes.") && sc.id in scenes
                                        }.map { it.first.removePrefix("boxes.") }
                                expected.jsonObject.filterKeys { it !in skipped }.all { (n, b) ->
                                    val e = b.jsonArray.map { it.double()!!.toFloat() }
                                    val g = boxes[n] as? List<*> ?: return@all false
                                    e.indices.all { abs(e[it] - (g[it] as Float)) <= tol }
                                }
                            }
                        }

                        else -> {
                            fixtureValue(expected) == value
                        }
                    }
                if (!same) problems += "$id: $field PoC ${expected ?: "null"}, now $value"
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size} of ${cases.size} PoC widget cases differ:\n  " + problems.joinToString("\n  "))
    }

    /**
     * A card in little height (rules.json `lowCard`: a widget one row tall, the iPhone's Lock Screen): its line is there
     * whatever was logged, instead of an empty strip, and words in the value's place never stand beside a metric's number.
     */
    @Test
    fun aLowCardKeepsItsLine() {
        val rule = rulesFile["lowCard"]!!.jsonObject
        val besideDp = rule["beside"].double()!!.toFloat()
        val minPlot = rule["minPlot"].double()!!.toFloat()
        assertEquals(GlucoseCard.BESIDE_CHART_DP, besideDp)
        assertEquals(GlucoseGraph.MIN_PLOT_DP, minPlot)
        val words = Scenes.words()
        val problems = ArrayList<String>()
        for (c in rule["cases"]!!.jsonArray.map { it.jsonObject }) {
            val w = c["w"].double()!!.toFloat()
            val h = c["h"].double()!!.toFloat()
            val beside = c["beside"].bool()!!
            val narrow = beside && w * 0.32f < besideDp
            var withValue = 0
            var withWords = 0
            for (sc in scenes()) {
                val model =
                    CardModel(
                        readings = sc.readings,
                        treatments = sc.treatments,
                        nowS = now,
                        words = words,
                        status = standInStatus(sc),
                        muteRule = defaultMutes,
                        sensor = sc.sensor,
                        pause = sc.pause,
                        pump = sc.pump,
                    )
                val bmp = Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), Bitmap.Config.ARGB_8888)
                val st = widgetCardStyle(CardSurface.WIDGET_COMBINED, GraphConfig())
                val l = GlucoseCard.draw(Canvas(bmp), w * d, h * d, model, st, GraphPalette.of(false), d, CardSurface.TEST, CardPart.ALL)
                bmp.recycle()
                val at = "${c["name"].str()} · ${sc.id}"
                val chart = l.first("chart")?.box
                val slots = l.all("slot").size
                if (chart != null) {
                    val plot = l.first("chart.plot")?.box?.height() ?: 0f
                    if (plot < minPlot * d - 0.01f) problems += "$at: a plot of $plot"
                    val inPlace = if (beside) chart.left >= besideDp * d else chart.left == 0f
                    if (!inPlace) problems += "$at: the chart begins at ${chart.left}"
                    if (beside && slots > 0) problems += "$at: metrics beside the value and the chart"
                }
                if (l.first("value.number") != null) {
                    withValue++
                    if (chart == null) problems += "$at: a value without its chart"
                } else if (narrow) {
                    withWords++
                    if (chart != null || slots > 0) problems += "$at: words beside a chart ($chart) or $slots metrics"
                }
            }
            if (withValue <= 10 || (narrow && withWords <= 2)) {
                problems += "${c["name"].str()}: $withValue with a value, $withWords with words"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** What contracts/graph/widgets/poc.json compares, from one card's layout. */
    private fun pocAnswers(l: CardLayout): Map<String, Any?> {
        fun dp(b: RectF) = listOf(b.left, b.top, b.right, b.bottom).map { Math.round(it / l.d * 2) / 2f }
        return mapOf(
            "value" to l.first("value.number")?.info,
            "time" to l.all("value.time").any { !it.info.contains("(no room)") },
            "trend" to l.first("value.trend")?.info,
            "slots" to l.all("slot").map { it.info },
            "chart" to l.first("chart")?.info,
            "pct" to l.all("chart.pct.label").map { it.info },
            "rings" to l.all("slot.text").map { it.info },
            "boxes" to listOf("value.number", "slots", "chart.plot").mapNotNull { n -> l.first(n)?.box?.let { n to dp(it) } }.toMap(),
        )
    }

    private fun fixtureValue(e: kotlinx.serialization.json.JsonElement?): Any? =
        when (e) {
            null, kotlinx.serialization.json.JsonNull -> null
            is kotlinx.serialization.json.JsonArray -> e.map { fixtureValue(it) }
            is JsonPrimitive -> if (e.isString) e.content else e.content.toBooleanStrictOrNull() ?: e.content
            else -> e.toString()
        }
}
