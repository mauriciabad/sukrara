// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.random.Random

/**
 * The card survives whatever a pump source or the stores hand it (#315): made-up pump days with times out of order, ends
 * before starts, zero, negative and huge amounts, on every card size from a 1 × 1 widget to the panel. Stored pump rows are replayed at
 * every start, so one that breaks the drawing would break every start.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpFuzzTest {
    private val now = 1_800_000_000L

    @Before
    fun setUp() = RoundedFont.init(RuntimeEnvironment.getApplication())

    private class Make(
        seed: Int,
        private val now: Long,
        private val wild: Boolean,
    ) {
        val r = Random(seed)

        fun <T> one(xs: List<T>): T = xs[r.nextInt(xs.size)]

        fun <T> maybe(f: () -> T): T? = if (r.nextInt(3) == 0) null else f()

        fun t(): Long =
            when (r.nextInt(if (wild) 12 else 8)) {
                8 -> 0L
                9 -> now + r.nextLong(3 * 86_400)
                10 -> now - r.nextLong(400 * 86_400L)
                11 -> now
                else -> now - r.nextLong(86_400)
            }

        fun u(): Double =
            when (r.nextInt(if (wild) 14 else 8)) {
                0 -> 0.0
                9 -> -r.nextDouble(5.0)
                10 -> 1e9
                11 -> 1e-9
                12 -> Double.NaN
                13 -> Double.POSITIVE_INFINITY
                else -> r.nextDouble(12.0)
            }

        fun <T> many(
            n: Int,
            f: () -> T,
        ) = List(r.nextInt(n + 1)) { f() }

        fun alarm() = PumpAlarm(one(AlarmKind.entries), maybe { "x" }, t(), maybe { t() })

        fun status() =
            PumpStatus(
                t = t(),
                model = maybe { "minimed_780g" },
                algorithm = one(PumpAlgorithm.entries),
                automation = maybe { PumpAutomation(one(Automation.entries), maybe { "SmartGuard" }, maybe { t() }, t()) },
                delivery =
                    maybe {
                        PumpDeliveryNow(
                            one(DeliveryKind.entries),
                            maybe { one(SuspendWhy.entries) },
                            maybe { u() },
                            maybe { t() },
                            t(),
                        )
                    },
                iob = maybe { PumpIob(u(), one(IobCounts.entries), t()) },
                insulin = maybe { PumpInsulin(maybe { u() }, maybe { u() }, t()) },
                battery = maybe { PumpBattery(u() * 10, maybe { r.nextBoolean() }, t()) },
                controller = maybe { PumpBattery(u() * 10, maybe { r.nextBoolean() }, t()) },
                bolus =
                    maybe {
                        PumpBolus(
                            one(BolusPhase.entries),
                            maybe { u() },
                            maybe { u() },
                            maybe { u() },
                            maybe { r.nextInt(-10, 600) },
                            r.nextBoolean(),
                            maybe { t() },
                            maybe { one(BolusEnd.entries) },
                            t(),
                        )
                    },
                uncertain = r.nextInt(5) == 0,
                alarm = maybe { alarm() },
                usual = maybe { u() },
                peak = maybe { u() },
            )

        fun info() =
            PumpSourceInfo(
                id = "p",
                model = "m",
                algorithm = one(PumpAlgorithm.entries),
                caps = PumpCaps(r.nextBoolean(), r.nextBoolean(), r.nextInt(4) != 0, r.nextBoolean(), r.nextBoolean(), r.nextBoolean()),
                rank = PumpRank.Online,
                everyS = 300,
                delayS = 60,
            )

        fun update() =
            PumpUpdate(
                status = status(),
                iob = many(60) { IobPoint(t(), u()) },
                doses = many(200) { AutoDose(t(), u(), r.nextBoolean()) },
                intervals =
                    many(10) {
                        DeliveryInterval(
                            one(DeliveryKind.entries),
                            t(),
                            maybe { t() },
                            maybe { t() },
                            maybe { u() },
                            maybe { u() * 20 },
                            maybe { u() },
                            maybe { one(SuspendWhy.entries) },
                        )
                    },
                modes =
                    many(5) {
                        PumpMode(
                            "m${r.nextInt()}",
                            one(ModeKind.entries),
                            maybe { "n" },
                            maybe { u() },
                            maybe { u() * 10 },
                            t(),
                            maybe { t() },
                            maybe { t() },
                        )
                    },
                parts = many(5) { PumpPart(one(PartKind.entries), lifeDays = maybe { r.nextInt(-1, 8) }, start = t()) },
                alarms = many(5) { alarm() },
                maxBasal = maybe { u() },
            )
    }

    @Test
    fun everyCardDraws() {
        val sizes = listOf(40f to 40f, 70f to 70f, 110f to 50f, 157f to 80f, 244f to 149f, 380f to 60f, 379f to 320f, 60f to 300f)
        val words = Scenes.words()
        val failures = LinkedHashMap<String, Int>()
        Survived.note = { what, e -> failures.merge("$what: $e", 1, Int::plus) }
        for (seed in 0 until 600) {
            val began = processorTime()
            val m = Make(seed, now, wild = seed % 2 == 1)
            val step = m.r.nextLong(60, 900)
            val readings = List(m.r.nextInt(300)) { GlucosePoint(now - it * step, m.r.nextInt(39, 402), null) }.reversed()
            val treatments =
                m.many(12) {
                    val at = Instant.ofEpochSecond(m.t())
                    Treatment(
                        "t${m.r.nextInt()}",
                        m.one(TreatmentKind.entries),
                        m.r.nextDouble(0.0, 90.0),
                        at,
                        modifiedAt = at,
                        origin = TreatmentOrigin.Phone,
                    )
                }
            try {
                val state = PumpState.of(now, listOf(PumpFeed(m.info()).apply(m.update(), now)))
                val card = PumpCard.forCard(state, now, treatments)
                PumpCard.nextChangeAt(card, now)
                val model =
                    CardModel(
                        readings,
                        treatments,
                        now,
                        words,
                        sensor = m.maybe { SensorInfo(m.t(), m.t()) },
                        pump = card,
                    )
                val (w, h) = m.one(sizes)
                val surface =
                    m.one(
                        listOf(CardSurface.WIDGET_VALUE, CardSurface.WIDGET_GRAPH, CardSurface.WIDGET_COMBINED, CardSurface.APP_PANEL),
                    )
                val cfg = m.one(listOf(PumpDayScene.CONFIG, GraphConfig()))
                val st = if (surface == CardSurface.APP_PANEL) cfg.appPanelStyle() else widgetCardStyle(surface, cfg)
                val bmp = Bitmap.createBitmap((w * 2).toInt(), (h * 2).toInt(), Bitmap.Config.ARGB_8888)
                for (part in listOf(CardPart.ALL, CardPart.HEADER, CardPart.GRAPH, CardPart.SLOTS)) {
                    GlucoseCard.draw(Canvas(bmp), w * 2, h * 2, model, st, GraphPalette.of(seed % 4 == 0), 2f, surface, part)
                }
                A11y.card(model, st, surface)
                bmp.recycle()
                val ms = (processorTime() - began) / 1_000_000
                if (seed > 0 && ms > SLOW_MS) failures.merge("seed $seed took $ms ms of processor", 1, Int::plus)
            } catch (e: Throwable) {
                val at = e.stackTrace.firstOrNull { it.className.startsWith("app.mauri") && "Fuzz" !in it.className }
                failures.merge("$e at $at (wild ${seed % 2 == 1})", 1, Int::plus)
            }
        }
        Survived.note = { _, _ -> }
        assertEquals(failures.entries.joinToString("\n") { "${it.value} × ${it.key}" }, 0, failures.size)
    }

    private companion object {
        /** A card draws in a few ms; a second and more is a walk over time that nothing bounds. */
        const val SLOW_MS = 2_000L

        /**
         * What this thread has had of the processor (ns). The clock on the wall also counts a machine that stands still: two cards
         * of 10 ms "took" 5 and 6 s on one of GitHub's (2026-12-26). Java's own, which Android's classes don't have.
         */
        fun processorTime(): Long {
            val threads = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
            return Class.forName("java.lang.management.ThreadMXBean").getMethod("getCurrentThreadCpuTime").invoke(threads) as Long
        }
    }
}
