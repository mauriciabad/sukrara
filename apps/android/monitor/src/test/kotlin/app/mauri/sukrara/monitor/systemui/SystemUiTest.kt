// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.StatusInk
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.stats.Bands
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The root status bar: icon choice per freshness state, daemon commands, placements, the module's text and state. */
class SystemUiTest {
    private val now = Instant.parse("2026-10-28T12:00:00Z")
    private val nowS = now.epochSecond

    private fun state(
        mgdl: Int? = 138,
        ageS: Long = 30,
        rate: Double? = 1.2,
        sensor: SensorState = SensorState.Active(null),
    ): GlucoseState {
        val reading = mgdl?.let { Reading(now.minusSeconds(ageS), it, rate, SourceId.Libre3).trended() }
        return GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = reading, recent = listOfNotNull(reading), sensor = sensor)
    }

    /** The app's words (SystemUiWordsTest checks them in English and Spanish). */
    private val words = SlotIcons.Words("the sentence", "the trend")

    private fun icons(s: GlucoseState) = SlotIcons.plan(RootStatusBar.look(s, nowS), words)

    private val seen = mutableSetOf<CardSurface>()

    @After fun tearDown() {
        GlucoseCard.faceObserver = null
    }

    // --- system icons ------------------------------------------------------------------------------------------

    @Test fun `a fresh value is its number and its arrow`() {
        val p = icons(state(138, rate = 0.0))
        assertEquals("sb_n138", p.number)
        assertEquals("sb_t_flat", p.trend) // flat: straight right
        assertEquals("Sukrara: the sentence", p.desc)
        assertEquals("Sukrara, the trend", p.trendDesc)
        assertTrue(SlotIcons.isValue(p.desc))
        assertTrue(SlotIcons.isOurs(p.desc))
        assertTrue(SlotIcons.isTrend(p.trendDesc))
        assertFalse(SlotIcons.isValue(p.trendDesc))
        assertFalse(SlotIcons.isOurs(p.trendDesc))
    }

    @Test fun `the module recognises only our marks, in any language`() {
        assertTrue(SlotIcons.isValue("Sukrara: 112 miligramos por decilitro, bajando, en rango"))
        assertTrue(SlotIcons.isTrend("Sukrara, bajando"))
        assertTrue(SlotIcons.isOurs("Sukrara. Sensor terminado. Cambiar sensor"))
        assertFalse(SlotIcons.isValue("Sukrara. Sensor ended. Replace sensor"))
        // the number and the arrow beside it take the range colour (#237); a single icon never does
        assertTrue(SlotIcons.isTinted("Sukrara: 250 mg/dL, high"))
        assertTrue(SlotIcons.isTinted("Sukrara, rising"))
        assertFalse(SlotIcons.isTinted("Sukrara. Sensor ended. Replace sensor"))
        // another app's icons, System UI's own
        for (other in listOf("Glucose 120 mg/dL", "xDrip+ 120", "Wi-Fi three bars.", "Sukrara notification", "")) {
            assertFalse(other, SlotIcons.isOurs(other) || SlotIcons.isTrend(other))
        }
    }

    @Test fun `no rate is the no-trend ring`() = assertEquals("sb_t_none", icons(state(rate = null)).trend)

    @Test fun `from 5 minutes the number is struck beside the struck ring`() {
        val p = icons(state(138, ageS = 6 * 60))
        assertEquals("sb_s138", p.number)
        assertEquals("sb_t_none_s", p.trend)
        assertTrue(SlotIcons.isValue(p.desc))
    }

    @Test fun `from 20 minutes only the no-readings icon`() {
        val p = icons(state(138, ageS = 21 * 60))
        assertNull(p.number)
        assertEquals("monitor_ic_no_readings", p.trend)
        assertEquals("Sukrara. the sentence", p.desc)
        assertTrue(SlotIcons.isOurs(p.desc))
        assertFalse(SlotIcons.isValue(p.desc))
        // the single icon sits in the trend slot and says the sentence there
        assertEquals("set ${SlotIcons.SLOT_TREND} 3 0 Sukrara. the sentence", SlotIcons.commands(p) { 3 }[0])
    }

    @Test fun `an ended sensor is the flag once its readings stop and a warm-up shows nothing`() {
        val ended = state(ageS = 6 * 60, sensor = SensorState.Ended)
        assertEquals(SlotIcons.Plan("monitor_ic_sensor_ended", null, "Sukrara. the sentence"), icons(ended))
        // past its end but still sending (#3): its value, as every surface shows it
        assertEquals("sb_n138", icons(state(sensor = SensorState.Ended)).number)
        val warming = state(mgdl = null, sensor = SensorState.WarmingUp(now.plusSeconds(1800)))
        assertEquals(SlotIcons.Plan.EMPTY, icons(warming))
        assertEquals(SlotIcons.Plan.EMPTY, icons(state(mgdl = null)))
    }

    @Test fun `LO and HI have their own drawables`() {
        assertEquals("sb_lo", icons(state(39)).number)
        assertEquals("sb_hi", icons(state(501)).number)
        assertEquals("sb_shi", icons(state(501, ageS = 6 * 60)).number)
    }

    @Test fun `the arrow is the band's (the text arrow beside it), doubled at 3`() {
        assertEquals("sb_t_up", SlotIcons.trendDrawable(2))
        assertEquals("sb_t_down", SlotIcons.trendDrawable(-2))
        assertEquals("sb_t_up45", SlotIcons.trendDrawable(1))
        assertEquals("sb_t_down45", SlotIcons.trendDrawable(-1))
        assertEquals("sb_t_flat", SlotIcons.trendDrawable(0))
        assertEquals("sb_t_up2", SlotIcons.trendDrawable(3))
        assertEquals("sb_t_down2", SlotIcons.trendDrawable(-3))
    }

    @Test fun `stacked arrows are the band's count, none when steady (the trend slot goes)`() {
        val s = ArrowStyle.STACKED
        assertEquals("sb_t_s1_up", SlotIcons.trendDrawable(1, s))
        assertEquals("sb_t_s2_up", SlotIcons.trendDrawable(2, s))
        assertEquals("sb_t_s3_up", SlotIcons.trendDrawable(3, s))
        assertEquals("sb_t_s1_down", SlotIcons.trendDrawable(-1, s))
        assertEquals("sb_t_s3_down", SlotIcons.trendDrawable(-3, s))
        assertEquals(null, SlotIcons.trendDrawable(0, s))
        val steady = SlotIcons.plan(RootStatusBar.look(state(138, rate = 0.0), nowS), words, s)
        assertEquals("sb_n138", steady.number)
        assertEquals(null, steady.trend)
        assertEquals("sb_t_s2_up", SlotIcons.plan(RootStatusBar.look(state(138, rate = 2.2), nowS), words, s).trend)
        // struck: the "no trend" ring, as in every style
        assertEquals("sb_t_none_s", SlotIcons.plan(RootStatusBar.look(state(138, rate = 2.2, ageS = 6 * 60), nowS), words, s).trend)
    }

    @Test fun `every drawable a plan can name exists`() {
        // the app has them all: ours, and the states' of the renderer
        val res = listOf("src/main/res/drawable", "../core/graph/src/main/res/drawable").map { java.io.File(it) }
        val names = mutableSetOf<String>()
        for (v in 40..400) {
            names += "sb_n$v"
            names += "sb_s$v"
        }
        names += listOf("sb_lo", "sb_hi", "sb_slo", "sb_shi", "sb_t_none", "sb_t_none_s", "sb_t_up2", "sb_t_down2")
        names += SlotIcons.TREND_DRAWABLES
        names += SlotIcons.STACKED_DRAWABLES.filterNotNull()
        names += listOf("monitor_ic_no_readings", "monitor_ic_sensor_ended")
        for (n in names) assertTrue("missing drawable $n", res.any { java.io.File(it, "$n.xml").isFile })
    }

    @Test fun `commands send the trend first, then the number, and remove what is gone`() {
        val ids = mapOf("sb_t_flat" to 7, "sb_n138" to 9)
        val cmds = SlotIcons.commands(icons(state(138, rate = 0.0)), { ids.getValue(it) })
        assertEquals("set ${SlotIcons.SLOT_TREND} 7 0 Sukrara, the trend", cmds[0])
        assertEquals("set ${SlotIcons.SLOT_NUMBER} 9 0 Sukrara: the sentence", cmds[1])
        // a sentence on one line, whatever its words (the daemon reads a line per command)
        val two =
            SlotIcons.commands(
                SlotIcons.plan(RootStatusBar.look(state(138, rate = 0.0), nowS), SlotIcons.Words("a\nb", "c\rd")),
            ) { 1 }
        assertEquals(listOf("set ${SlotIcons.SLOT_TREND} 1 0 Sukrara, c d", "set ${SlotIcons.SLOT_NUMBER} 1 0 Sukrara: a b"), two)
        val gone = SlotIcons.commands(SlotIcons.Plan.EMPTY) { 1 }
        assertEquals(listOf("remove ${SlotIcons.SLOT_TREND}", "remove ${SlotIcons.SLOT_NUMBER}"), gone)
        // every command the app builds is one the daemon accepts
        (cmds + gone).forEach { assertTrue(it, DaemonProtocol.parse(it) != null) }
    }

    @Test fun `the daemon refuses other slots, resource 0 and garbage`() {
        assertEquals(
            DaemonProtocol.Command.Set(SlotIcons.SLOT_NUMBER, 5, "a b c"),
            DaemonProtocol.parse("set ${SlotIcons.SLOT_NUMBER} 5 0 a b c"),
        )
        assertNull(DaemonProtocol.parse("set glucose 5 0 x")) // another app's slot
        assertNull(DaemonProtocol.parse("set ${SlotIcons.SLOT_NUMBER} 0 0 x"))
        assertNull(DaemonProtocol.parse("set ${SlotIcons.SLOT_NUMBER} abc 0 x"))
        assertNull(DaemonProtocol.parse("remove wifi"))
        assertNull(DaemonProtocol.parse("reboot"))
        assertEquals(DaemonProtocol.Command.Order(true), DaemonProtocol.parse(DaemonProtocol.ORDER_MODULE))
        assertEquals(DaemonProtocol.Command.Ping, DaemonProtocol.parse(DaemonProtocol.PING))
    }

    // --- placements -------------------------------------------------------------------------------------------

    @Test fun `placements map to their target and needs`() {
        assertEquals("mobile" to true, HookPosition.target(HookPosition.DEFAULT))
        assertEquals("wifi" to false, HookPosition.target("slot:wifi"))
        assertNull(HookPosition.target(HookPosition.SLOT_PREFIX))
        assertNull(HookPosition.target(HookPosition.AFTER_CLOCK))
        assertFalse(HookPosition.needsModule(HookPosition.SLOT_PREFIX))
        assertTrue(HookPosition.needsModule(HookPosition.DEFAULT))
        assertTrue(HookPosition.isSystemIcons(HookPosition.DEFAULT))
        assertFalse(HookPosition.isSystemIcons(HookPosition.LEFT_OF_ICONS))
        assertTrue(HookPosition.DEFAULT in HookPosition.ALL)
        assertEquals(9, HookPosition.ALL.toSet().size)
    }

    // --- the module's text ------------------------------------------------------------------------------------

    private fun hook(
        mgdl: Int = 138,
        ageS: Long = 30,
        rate: Double? = 1.2,
        ended: Boolean = false,
        readyAt: Long = 0,
        warming: Boolean = readyAt > 0,
        position: String = HookPosition.AFTER_CLOCK,
    ) = HookState(
        true,
        position,
        true,
        true,
        Bands(),
        mgdl,
        nowS - ageS,
        rate,
        rate?.let(TrendAngle::step),
        ended,
        readyAt,
        warming = warming,
    )

    @Test fun `without the app's words TalkBack hears the short English line, range included`() {
        val white = 0xFFFFFFFF.toInt()
        val low = hook(mgdl = 62)
        assertEquals("Glucose 62, low", HookText.of(HookText.face(low, nowS), true, null, white, HookText.range(low)).desc)
        assertEquals("Glucose 138", HookText.of(HookText.face(hook(), nowS), true, null, white, HookText.range(hook())).desc)
        val old = hook(mgdl = 62, ageS = 6 * 60)
        assertEquals("Glucose 62 (old)", HookText.of(HookText.face(old, nowS), true, null, white, HookText.range(old)).desc)
        assertNull(HookText.spoken(low, HookText.face(low, nowS), nowS))
    }

    @Test fun `the spoken sentence is picked by the face the module shows`() {
        fun key(
            s: HookState,
            at: Long = nowS,
        ) = HookText.spokenKey(s, HookText.face(s, at), at)
        assertEquals("value", key(hook()))
        assertEquals("old", key(hook(ageS = 6 * 60)))
        assertEquals("since:time", key(hook(ageS = 25 * 60)))
        assertEquals("ended", key(hook(ageS = 6 * 60, ended = true)))
        // past its end but still sending (#3): the value, as the face shows it
        assertEquals("value", key(hook(ended = true)))
        // a warm-up's minutes left, rounded up as the sentence says them; 0 = almost ready
        assertEquals("warmup:30", key(hook(mgdl = 0, readyAt = nowS + 1790)))
        assertEquals("warmup:0", key(hook(mgdl = 0, readyAt = nowS - 60)))
        assertEquals("no minutes known", "warmup", key(hook(warming = true)))
        val s = hook().copy(spoken = mapOf("value" to "Sukrara: 138", "old" to "Sukrara: 138 old"))
        assertEquals("Sukrara: 138", HookText.spoken(s, HookText.face(s, nowS), nowS))
        val later = nowS + 6 * 60
        assertEquals("Sukrara: 138 old", HookText.spoken(s, HookText.face(s, later), later))
        assertEquals(SlotIcons.VALUE, HookText.mark(HookText.face(s, nowS)))
        assertEquals(SlotIcons.SINGLE, HookText.mark(HookText.face(hook(ageS = 6 * 60, ended = true), nowS)))
    }

    @Test fun `the sentences from the app are clamped`() {
        assertEquals(mapOf("value" to "a b"), HookState.spoken(arrayOf("value"), arrayOf("a\nb")))
        assertEquals(emptyMap<String, String>(), HookState.spoken(arrayOf("value"), arrayOf("a", "b")))
        assertEquals(emptyMap<String, String>(), HookState.spoken(null, arrayOf("a")))
        val many = HookState.spoken(Array(40) { "k$it" }, Array(40) { "x".repeat(1000) })
        assertEquals(HookState.MAX_SPOKEN, many.size)
        assertTrue(many.values.all { it.length == HookState.MAX_SPOKEN_CHARS })
    }

    private fun sign(m: BarParts.Mark) = BarParts.Sign(m)

    @Test fun `the hook text follows the card's decision`() {
        GlucoseCard.faceObserver = { s, _ -> seen += s }
        val white = 0xFFFFFFFF.toInt()
        val fresh = HookText.of(HookText.face(hook(), nowS), true, null, white)
        assertEquals(
            HookText.Render(BarParts(listOf(BarParts.Word("138"), sign(BarParts.Mark.ARROW))), white, "Glucose 138", 1.2, 1),
            fresh,
        )
        val struck = HookText.of(HookText.face(hook(ageS = 6 * 60), nowS), true, 0xFFFF0000.toInt(), white)
        assertEquals(listOf(BarParts.Word("138", struck = true), sign(BarParts.Mark.RING)), struck.parts.parts)
        assertEquals(white, struck.color) // struck: never the range colour

        fun parts(s: HookState) = HookText.of(HookText.face(s, nowS), true, null, white).parts.parts
        assertEquals(listOf(sign(BarParts.Mark.NO_READINGS)), parts(hook(ageS = 25 * 60)))
        assertEquals(listOf(sign(BarParts.Mark.ENDED)), parts(hook(ageS = 6 * 60, ended = true)))
        // past its end but still sending (#3): the value, as every surface shows it
        assertEquals(sign(BarParts.Mark.ARROW), parts(hook(ended = true)).last())
        val warm = HookText.face(hook(mgdl = 0, readyAt = nowS + 1800), nowS)
        assertEquals(GlucoseLook.State.WARMING_UP, warm.state)
        // MiniMed's notification doesn't say until when: no time in the number's place
        val unknown = HookText.of(HookText.face(hook(warming = true), nowS), true, null, white)
        assertEquals(listOf(sign(BarParts.Mark.NO_READINGS)), unknown.parts.parts)
        assertEquals("Sensor warming up", unknown.desc)
        assertTrue(CardSurface.STATUS_HOOK in seen)
        RootStatusBar.look(state(), nowS)
        assertTrue(CardSurface.STATUS_ICONS in seen)
    }

    @Test fun `range colour only out of range, from the tones that read on the bar's ink`() {
        val bands = Bands()
        val white = 0xFFFFFFFF.toInt()
        assertNull(HookText.rangeColor(120, bands, white))
        assertEquals(StatusInk.ON_LIGHT_INK.low, HookText.rangeColor(55, bands, white))
        assertEquals(StatusInk.ON_DARK_INK.veryHigh, HookText.rangeColor(250, bands, 0xFF000000.toInt()))
        // system icons: only fresh values, only with colour on and a slot placement
        val icons = hook(mgdl = 250, position = HookPosition.DEFAULT)
        assertEquals(StatusInk.ON_LIGHT_INK.veryHigh, HookText.iconColor(icons, nowS, white))
        assertNull(HookText.iconColor(icons.copy(color = false), nowS, white))
        assertNull(HookText.iconColor(icons.copy(atS = nowS - 6 * 60), nowS, white))
        assertNull(HookText.iconColor(icons.copy(position = HookPosition.AFTER_CLOCK), nowS, white))
    }

    @Test fun `the state sent to System UI is the hub's`() {
        val p = RootPrefs(on = true, position = HookPosition.DEFAULT, color = false, hideIcon = true)
        val s = RootStatusBar.hookState(state(138, rate = -1.0), p, Bands(), GlucoseUnit.MGDL)
        assertEquals(138, s.mgdl)
        assertEquals(-1.0, s.rate!!, 0.0)
        assertEquals(-1, s.band)
        assertTrue(s.systemIcons)
        assertFalse(s.color)
        val w =
            RootStatusBar.hookState(
                state(mgdl = null, sensor = SensorState.WarmingUp(now.plusSeconds(60))),
                p,
                Bands(),
                GlucoseUnit.MGDL,
            )
        assertEquals(nowS + 60, w.readyAtS)
        assertTrue(w.warming)
        val miniMed = state(sensor = SensorState.WarmingUp(readyAt = null, saidAt = now))
        val u = RootStatusBar.hookState(miniMed, p, Bands(), GlucoseUnit.MGDL)
        assertEquals(true to 0L, u.warming to u.readyAtS)
        assertTrue(RootStatusBar.hookState(state(ageS = 6 * 60, sensor = SensorState.Ended), p, Bands(), GlucoseUnit.MGDL).sensorEnded)
    }

    @Test fun `the value never vanishes from the bar when the icons can't show`() {
        val slot = hook(position = HookPosition.DEFAULT)
        // icons on screen: no text, the notification icon may go
        assertFalse(slot.copy(iconsShown = true).text)
        assertTrue(slot.copy(iconsShown = true).valueShown)
        // no root / daemon failed: the module's text stands in, so hiding the notification icon is still fine
        assertTrue(slot.text)
        assertTrue(slot.valueShown)
        // no reading and no icons: nothing shows, so the notification icon stays
        assertFalse(slot.copy(mgdl = 0, atS = 0).valueShown)
        assertFalse(slot.copy(enabled = false).valueShown)
        assertTrue(hook().text)
    }

    // --- root and the module ------------------------------------------------------------------------------------

    @Test fun `the module state comes from the hello first, then LSPosed`() {
        val inScope = SystemAccess.Lsposed("LSPosed 2", inScope = true)
        assertEquals(ModuleState.Active, SystemAccess.decide(inScope, "abc", "abc"))
        assertEquals(ModuleState.Update, SystemAccess.decide(inScope, "old", "abc"))
        assertEquals(ModuleState.Restart, SystemAccess.decide(inScope, null, "abc"))
        assertEquals(ModuleState.NoScope, SystemAccess.decide(inScope.copy(inScope = false), null, "abc"))
        assertEquals(ModuleState.Missing, SystemAccess.decide(null, null, "abc"))
        assertEquals(ModuleState.Checking, SystemAccess.decide(null, null, "abc", waiting = true))
        // a hello without LSPosed's service still counts: System UI runs it
        assertEquals(ModuleState.Active, SystemAccess.decide(null, "abc", "abc"))
        assertTrue(ModuleState.Update.needsRestart && ModuleState.Update.active)
        assertFalse(ModuleState.Active.needsRestart)
    }

    @Test fun `a failed restart says why`() {
        assertNull(SystemAccess.restartError(0, ""))
        assertEquals(SystemAccess.TIMED_OUT, SystemAccess.restartError(null, ""))
        assertEquals("Permission denied", SystemAccess.restartError(1, "su: x\nPermission denied\n"))
        assertEquals("su exit 2", SystemAccess.restartError(2, ""))
    }

    @Test fun `the log gate lets 40 lines a minute through`() {
        val g = LogGate()
        assertEquals(40, (1..100).count { g.allow(1_000L) })
        assertTrue(g.allow(62_000L))
    }

    // --- active insulin beside the value (pump.iobBeside, docs/50) ----------------------------------------------

    private fun withPump(
        h: HookState,
        ageS: Long = 60,
        iob: Double = 2.4,
    ) = h.copy(shows = BarText.WITH_INSULIN, iob = iob, pumpAtS = nowS - ageS, pumpStaleS = 600, pumpLostS = 3600)

    @Test fun `active insulin beside the value ages as the card's pump - struck when old, a dash when lost`() {
        assertNull("not chosen, or no pump that sends it", HookText.insulin(hook(), nowS))
        assertEquals(BarInsulin(null), HookText.insulin(hook().copy(shows = BarText.WITH_INSULIN), nowS))
        assertEquals(BarInsulin(2.4), HookText.insulin(withPump(hook()), nowS))
        assertEquals(BarInsulin(2.4, old = true), HookText.insulin(withPump(hook(), ageS = 22 * 60), nowS))
        assertEquals(BarInsulin(null), HookText.insulin(withPump(hook(), ageS = 2 * 3600), nowS))
        // the module ages it on its own: fresh now, struck ten minutes later without a new state
        val s = withPump(hook(), ageS = 300)
        assertEquals(BarInsulin(2.4, old = true), HookText.insulin(s, nowS + 300))
        val said = s.copy(spoken = mapOf(HookText.SPOKEN_PUMP to "Active insulin 2.4 units", HookText.SPOKEN_PUMP_OLD to "old"))
        assertEquals("Active insulin 2.4 units", HookText.pumpSpoken(said, BarInsulin(2.4)))
        assertEquals("old", HookText.pumpSpoken(said, BarInsulin(2.4, old = true)))
        assertNull(HookText.pumpSpoken(said, BarInsulin(null)))
    }
}
