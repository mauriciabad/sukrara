// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.PenCandidate
import app.mauri.sukrara.core.model.PenCheck
import app.mauri.sukrara.core.model.PenDoseInfo
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.PenHeldDose
import app.mauri.sukrara.core.model.PenInfo
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.PenReview
import app.mauri.sukrara.core.model.PenSessionInfo
import app.mauri.sukrara.core.model.PenSessionStatus
import app.mauri.sukrara.core.model.PenTaps
import app.mauri.sukrara.core.model.PenTypedBy
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.pen.PenEntrySheet
import app.mauri.sukrara.designsystem.pen.PenQuestionCard
import app.mauri.sukrara.designsystem.pen.PenSameSheet
import app.mauri.sukrara.designsystem.rows.RowIconRes
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.HomeCallbacks
import app.mauri.sukrara.feature.home.HomeContent
import app.mauri.sukrara.feature.home.HomeReport
import app.mauri.sukrara.feature.home.HomeUiState
import app.mauri.sukrara.feature.home.NoDataReason
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.BlockedTaps
import app.mauri.sukrara.feature.home.homeLook
import app.mauri.sukrara.feature.settings.pens.DosesReadPage
import app.mauri.sukrara.feature.settings.pens.PenDetectionContent
import app.mauri.sukrara.feature.settings.pens.PenLookPage
import app.mauri.sukrara.feature.settings.pens.PenPage
import app.mauri.sukrara.feature.settings.pens.PenViewModel
import app.mauri.sukrara.feature.settings.pens.PensContent
import app.mauri.sukrara.feature.settings.pens.PensUi
import app.mauri.sukrara.feature.settings.pens.PensViewModel
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PdDose
import app.mauri.sukrara.pen.engine.Pen
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.Question
import app.mauri.sukrara.pen.engine.Report
import app.mauri.sukrara.pen.engine.Seen
import app.mauri.sukrara.pen.engine.UndoRecord
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import app.mauri.sukrara.graph.stats.Report as GlucoseReport

/**
 * Goldens of the pen screens (synthetic pens only): Settings › Insulin pens (empty, pens, taps blocked, NFC off,
 * notification blocked, Juggluco installed, reading off) and *Automatic detection*, a pen's page (tested, the untested pen's check, not usable, a new pen's last injection),
 * *Doses read* and its *Review*, the entry sheet and the *Same injection?* sheet, home's question card and *Pen taps
 * are blocked* banner, and the read's full-screen moment in every state; light + dark × default + largest font.
 * Every screen is also checked for a row icon used twice. Drawn into build/goldens; `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PenShotsTest {
    @get:Rule val compose = createComposeRule()

    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    // a fixed now (the pages take it from their view model): the goldens never move with the day they are recorded on
    private val now = Instant.parse("2026-10-27T14:00:00Z").epochSecond
    private val ago = { min: Long -> now - min * 60 }

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private val rapid =
        PenInfo(
            serial = "AB1234567",
            name = "NovoPen Echo Plus",
            model = "NovoPen Echo Plus",
            kind = "rapid",
            since = ago(9000),
            first = ago(9000),
            lastScan = ago(14),
            older = 412,
            returningSince = null,
            untested = false,
            check = PenCheck.Ok,
            opened = true,
            held = null,
            review = PenReview(at = ago(30), since = ago(5000), entries = 3, merged = 1, keys = setOf("k1", "k2")),
        )
    private val untested =
        rapid.copy(
            serial = "NP6000123",
            name = "NovoPen 6",
            model = "NovoPen 6",
            kind = "long",
            untested = true,
            check = PenCheck.None,
            opened = false,
            held = PenHeldDose(16.0, ago(120), ago(1)),
            review = null,
        )

    /** Her two pens once she said which they are. */
    private val day = rapid.copy(name = "Day pen", look = PenLook.NovopenEchoPlusRed)
    private val night =
        rapid.copy(
            serial = "CD7654321",
            name = "Night pen",
            kind = "long",
            look = PenLook.NovopenEchoPlusBlue,
            review = null,
        )
    private val notUsable = untested.copy(serial = "NP6000999", check = PenCheck.Failed, held = null, name = "NovoPen 6 ·999")

    private fun dose(
        key: String,
        min: Long,
        units: Double,
        primed: Boolean = false,
    ) = PenDoseInfo(key, ago(min), units, primed, incomplete = false)

    private fun session(
        min: Long,
        units: Double,
        status: PenSessionStatus,
        primed: Double = 0.0,
        question: String? = null,
        same: Boolean = false,
    ) = PenSessionInfo(
        serial = rapid.serial,
        t = ago(min),
        units = units,
        primed = primed,
        status = status,
        entry = if (status == PenSessionStatus.Logged || status == PenSessionStatus.Merged) "e$min" else null,
        question = question,
        sameQuestion = same,
        candidates = if (same) 2 else 0,
        mergedFrom = if (status == PenSessionStatus.Merged) 8.0 else null,
        incomplete = false,
        doses = listOfNotNull(dose("k$min-p", min + 1, primed, primed = true).takeIf { primed > 0 }, dose("k$min", min, units)),
    )

    private val sessions =
        listOf(
            session(14, 8.5, PenSessionStatus.Logged, primed = 1.5),
            session(40, 1.5, PenSessionStatus.Waiting, question = "q1"),
            session(200, 6.0, PenSessionStatus.Merged).copy(doses = listOf(dose("k1", 200, 6.0))),
            session(400, 0.0, PenSessionStatus.Priming).copy(primed = 1.0, doses = listOf(dose("k400", 400, 1.0, primed = true))),
            session(500, 4.0, PenSessionStatus.NotLogged).copy(doses = listOf(dose("k2", 500, 4.0))),
            session(9100, 7.0, PenSessionStatus.Before),
        )

    private val same =
        PenQuestionInfo(
            id = "q2",
            serial = rapid.serial,
            same = true,
            keys = listOf("k60"),
            doses = listOf(dose("k60", 60, 8.5)),
            units = 8.5,
            t = ago(60),
            candidates =
                listOf(
                    PenCandidate("t1", 8.0, ago(55), PenTypedBy.Phone),
                    PenCandidate("t2", 9.0, ago(75), PenTypedBy.Follower),
                ),
        )
    private val doses =
        PenQuestionInfo(
            id = "q1",
            serial = rapid.serial,
            same = false,
            keys = listOf("k40-a", "k40"),
            doses = listOf(dose("k40-a", 41, 1.0, primed = true), dose("k40", 40, 1.5)),
            units = 1.5,
            t = ago(40),
        )

    private val entry =
        PenEntryInfo(
            id = "e14",
            serial = rapid.serial,
            kind = "rapid",
            units = 8.5,
            primed = 1.5,
            t = ago(14),
            note = "Lunch",
            doses = listOf(dose("0", 16, 1.0, primed = true), dose("1", 15, 0.5, primed = true), dose("2", 14, 8.5)),
            replaced = 8.0 to ago(20),
        )

    private fun port(
        pens: List<PenInfo> = listOf(rapid),
        taps: PenTaps = PenTaps(blocked = false, nfcOff = false, notifyBlocked = false),
    ) = FakePensPort(pens, sessions, listOf(doses, same), taps, mapOf(entry.id to entry))

    private val rules = PensModule.Detection.map { it.default }

    private var current by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)
    private var dark by mutableStateOf(false)
    private var scale by mutableFloatStateOf(1f)
    private var started = false

    /** [content] in light and dark, at the default and the largest font (each from scratch: its own remembered state). */
    private fun scene(
        name: String,
        screen: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        if (!started) {
            started = true
            compose.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                    SukraraTheme(dark = dark, dynamic = false) {
                        current?.let { (n, c) -> key(n, dark, scale) { c() } }
                    }
                }
            }
        }
        for (d in listOf(false, true)) {
            for (f in listOf(1f, 2f)) {
                dark = d
                scale = f
                current = name to content
                compose.waitForIdle()
                if (!d && f == 1f) assertNoRepeatedIcons(name)
                val file = "build/goldens/pen-$name-${if (d) "dark" else "light"}${if (f > 1f) "-largest" else ""}.png"
                if (screen) {
                    captureScreenRoboImage(
                        file,
                        roborazziOptions = GOLDEN,
                    )
                } else {
                    compose.onRoot().captureRoboImage(file, roborazziOptions = GOLDEN)
                }
            }
        }
        current = null
        compose.waitForIdle()
    }

    /** Icons are there to tell rows apart (the owner, 2026-11-15): no row icon appears twice on one pen screen. */
    private fun assertNoRepeatedIcons(name: String) {
        val icons =
            compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(RowIconRes), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .map { it.config[RowIconRes] }
        val repeated = icons.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("$name repeats row icons ${repeated.keys}", repeated.isEmpty())
    }

    private fun pens(
        ui: PensUi,
        port: FakePensPort,
    ) = scene("settings-${ui.tag}") {
        PensContent(ui, remember { PensViewModel(InMemorySettingsRepository(), port) }, onBack = {})
    }

    private val PensUi.tag get() =
        when {
            reading == "off" -> "off"
            taps.juggluco -> "juggluco"
            taps.blocked -> "taps-blocked"
            taps.nfcOff -> "nfc-off"
            taps.notifyBlocked -> "notify-blocked"
            pens.isEmpty() -> "empty"
            else -> "pens"
        }

    @Test fun settingsInsulinPens() {
        pens(PensUi("ask", notify = false, rules = rules), port(emptyList()))
        pens(
            PensUi("on", notify = false, rules = rules, pens = listOf(day, night, untested, notUsable)),
            port(listOf(day, night, untested, notUsable)),
        )
        val blocked = PenTaps(blocked = true, nfcOff = false, notifyBlocked = false)
        pens(PensUi("on", notify = false, rules = rules, pens = listOf(rapid), taps = blocked), port(taps = blocked))
        val off = PenTaps(blocked = false, nfcOff = true, notifyBlocked = false)
        pens(PensUi("on", notify = false, rules = rules, pens = listOf(rapid), taps = off), port(taps = off))
        val muted = PenTaps(blocked = false, nfcOff = false, notifyBlocked = true)
        pens(PensUi("on", notify = true, rules = rules, pens = listOf(rapid), taps = muted), port(taps = muted))
        // Juggluco installed: the footer says what happens with Juggluco open (no warning row: nothing to turn off)
        val juggluco = PenTaps(blocked = false, nfcOff = false, notifyBlocked = false, juggluco = true)
        pens(PensUi("on", notify = false, rules = rules, pens = listOf(rapid), taps = juggluco), port(taps = juggluco))
        // the main switch off: the reading settings go, the pens stay
        pens(PensUi("off", notify = false, rules = rules, pens = listOf(rapid)), port(listOf(rapid)))
    }

    @Test fun automaticDetection() {
        scene("settings-detection") {
            PenDetectionContent(
                PensUi("on", notify = false, rules = rules),
                remember { PensViewModel(InMemorySettingsRepository(), port(emptyList())) },
                onBack = {},
            )
        }
    }

    private fun page(
        name: String,
        pen: PenInfo,
        sessions: List<PenSessionInfo> = this.sessions,
    ) = scene("page-$name") {
        val port = FakePensPort(listOf(pen), sessions.map { it.copy(serial = pen.serial) })
        PenPage(remember { PenViewModel(port, pen.serial, InMemorySettingsRepository()) { now } }, onBack = {}, openDoses = {})
    }

    @Test fun aPensPage() {
        page("tested", rapid)
        page("chosen", day.copy(review = null))
        page("check", untested)
        page("not-usable", notUsable)
        // a new pen: its newest injection before Sukrara, under the offer window, can be logged
        page("new", rapid.copy(review = null, lastScan = ago(1)), listOf(session(50, 8.5, PenSessionStatus.Before)))
    }

    /** *Model and colour*: before anything is chosen, one in use, and the plain pen kept on purpose. */
    @Test fun modelAndColour() {
        for ((name, pen) in listOf("none" to rapid, "chosen" to day, "plain" to rapid.copy(look = PenLook.Other))) {
            scene("look-$name") {
                val port = FakePensPort(listOf(pen))
                PenLookPage(remember { PenViewModel(port, pen.serial, InMemorySettingsRepository()) { now } }, onBack = {})
            }
        }
    }

    /** The same pages in Spanish, to look at (no goldens): `build/outputs/pens-es`. */
    @Test
    @Config(qualifiers = "es-rES-w411dp-h1400dp-xhdpi")
    fun spanish() {
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        val vm = { p: PenInfo -> PenViewModel(FakePensPort(listOf(p), sessions), p.serial, InMemorySettingsRepository()) { now } }
        val ui = PensUi("on", notify = false, rules = rules, pens = listOf(day, night, untested))
        val pages: Map<String, @Composable () -> Unit> =
            mapOf(
                "page" to { PenPage(remember { vm(day) }, onBack = {}, openDoses = {}) },
                "page-new" to { PenPage(remember { vm(rapid) }, onBack = {}, openDoses = {}) },
                "look" to { PenLookPage(remember { vm(day) }, onBack = {}) },
                "pens" to { PensContent(ui, remember { PensViewModel(InMemorySettingsRepository(), port()) }, onBack = {}) },
            )
        var page by mutableStateOf("page")
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { key(page) { pages.getValue(page)() } } }
        for (p in pages.keys) {
            page = p
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/pens-es/$p.png", roborazziOptions = GOLDEN)
        }
    }

    @Test fun choosingAPenKeepsItAndGoesBack() {
        val port = FakePensPort(listOf(rapid))
        var back = 0
        compose.setContent {
            SukraraTheme(dynamic = false) {
                PenLookPage(remember { PenViewModel(port, rapid.serial, InMemorySettingsRepository()) { now } }, onBack = { back++ })
            }
        }
        // told apart by TalkBack though both say "Blue"
        compose.onNodeWithContentDescription("NovoPen 6, blue").performClick()
        compose.waitForIdle()
        assertEquals(
            PenLook.Novopen6Blue,
            port.pens.value
                .single()
                .look,
        )
        assertEquals(1, back)
        compose.onNodeWithText("Plain pen").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(
            PenLook.Other,
            port.pens.value
                .single()
                .look,
        )
    }

    @Test fun dosesRead() {
        scene(
            "doses-read",
        ) { DosesReadPage(remember { PenViewModel(port(), rapid.serial, InMemorySettingsRepository()) { now } }, onBack = {}) }
        scene("doses-review") {
            DosesReadPage(remember { PenViewModel(port(), rapid.serial, InMemorySettingsRepository()) { now } }, onBack = {}, review = true)
        }
    }

    @Test fun sheets() {
        scene("sheet-entry", screen = true) { PenEntrySheet(entry, { ClockText.time(it) }, onSave = {}, onDismiss = {}, onDelete = {}) }
        scene("sheet-same", screen = true) { PenSameSheet(same, { ClockText.time(it) }, onAnswer = {}, onDismiss = {}) }
    }

    private fun home(
        questions: List<PenQuestionInfo> = emptyList(),
        taps: BlockedTaps = BlockedTaps(),
    ): HomeUiState {
        val at = Instant.ofEpochSecond(now)
        val readings = (36 downTo 0).map { i -> Reading(at.minusSeconds(i * 300L), 120 + (i % 7) * 3, 0.2, SourceId("synthetic")) }
        val g =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = readings.last(),
                recent = readings,
                sensor = SensorState.Active(at.plusSeconds(6 * 86400L)),
            )
        val look = homeLook(g, at, GlucoseUnit.MGDL)
        return HomeUiState(
            glucose = g,
            now = at,
            look = look,
            reason = NoDataReason.of(g, look, at),
            banner = if (taps.any) BannerKind.TapsBlocked else null,
            firstProblem = null,
            nextSetupStep = null,
            dataProblems = emptyList(),
            treatments = emptyList(),
            undo = null,
            blockedTaps = taps,
        )
    }

    /** Home's glucose report as the app shows it once counted (the view model counts it off the main thread). */
    private fun report(h: HomeUiState) =
        HomeReport(metrics = GlucoseReport.metrics(h.history.map { it.toPoint() }, now, GlucoseReport.OPENS, h.config.bands))

    @Test fun homeQuestionAndBlockedTaps() {
        scene("home-question") { HomeContent(home(), HomeCallbacks(), penQuestions = listOf(doses, same), report = report(home())) }
        scene("home-question-same") {
            Box(Modifier.padding(16.dp)) { PenQuestionCard(listOf(same), { ClockText.time(it) }, onAnswer = { _, _ -> }) }
        }
        scene("home-taps-blocked") {
            val h = home(taps = BlockedTaps(pen = true))
            HomeContent(h, HomeCallbacks(), report = report(h))
        }
    }

    /** The read's moments: a state over home (blurred, as the window's blur shows it; the solid fallback once). */
    private fun moment(
        name: String,
        st: PenReadState,
        canUndo: Boolean = true,
        glass: Boolean = true,
        typed: Map<TreatmentKind, String> = emptyMap(),
    ) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val text = PenCardText(ctx)
        val m = PenMoment.of(st, text.card(st), text, canUndo)
        val g = home().glucose
        val chip = PenGlucoseChip.of(g, now, GlucoseUnit.MGDL, Bands(), ctx.resources)
        val fields = if (m.stage == PenMoment.Stage.Dose) PenMoment.fields(m.penKind, KindOrder.USUAL) else emptyList()
        scene("moment-$name", screen = true) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().blur(24.dp)) { HomeContent(home(), HomeCallbacks(), report = report(home())) }
                PenMomentScreen(
                    m = m,
                    text = text,
                    nowS = now,
                    onAction = {},
                    onDone = {},
                    penName = st.serial?.let { Pens.displayName(it, st.ledger.pens) },
                    look = st.look,
                    glucose = chip.takeIf { m.stage != PenMoment.Stage.Reading },
                    glass = glass,
                    progress = 0.6f,
                    also = remember { PenAlsoTook(typed) },
                    fields = fields,
                )
            }
        }
    }

    private val echo = mapOf(rapid.serial to Pen(rapid.serial, model = PenProfiles.ECHO_PLUS.id, since = 0, first = 0))

    private fun penEntry(
        id: String,
        a: Double,
        min: Long,
        pd: List<PdDose>? = null,
        pr: Double? = null,
    ) = PenEntry(id, "rapid", a, ago(min), u = 1, pen = rapid.serial, pd = pd, pr = pr)

    private fun read(
        report: Report,
        entries: List<PenEntry> = emptyList(),
        ledger: Ledger = Ledger(echo),
        before: Map<String, PenEntry?> = emptyMap(),
        last: PenEntry? = null,
    ) = PenReadState(
        PenReadState.Stage.Done,
        rapid.serial,
        report,
        UndoRecord(rapid.serial, emptyList(), before),
        entries = entries,
        ledger = ledger,
        last = last,
    )

    private val asking =
        Ledger(
            mapOf(
                rapid.serial to
                    echo.getValue(rapid.serial).copy(
                        doses =
                            mapOf(
                                "k1" to Seen(ago(41), 1.0, PenEngine.QUESTION, q = "q1", p = true),
                                "k2" to Seen(ago(40), 1.5, PenEngine.QUESTION, q = "q1"),
                            ),
                    ),
            ),
            listOf(Question("q1", rapid.serial, PenEngine.DOSES, listOf("k1", "k2"), at = now)),
        )

    /** Every result the moment shows (PenCardText.card's cases), light + dark, default + largest font. */
    @Test fun readMoments() {
        val primedDose =
            penEntry(
                "a",
                8.5,
                2,
                pd = listOf(PdDose(ago(3), 1.0, p = true), PdDose(ago(3) + 20, 0.5, p = true), PdDose(ago(2), 8.5)),
                pr = 1.5,
            )
        val logged = read(Report(rapid.serial, created = listOf("a")), listOf(primedDose))
        moment("reading", PenReadState(PenReadState.Stage.Reading, firstPen = true))
        val red = Ledger(echo.mapValues { (_, p) -> p.copy(name = "Day pen", look = PenLook.NovopenEchoPlusRed.id) })
        moment("reading-known", PenReadState(PenReadState.Stage.Reading, rapid.serial, ledger = red))
        moment("logged", logged.copy(ledger = red))
        moment("logged-solid", logged, glass = false)
        moment("typing", logged, typed = mapOf(TreatmentKind.Carbs to "45"))
        moment("several", read(Report(rapid.serial, created = listOf("a", "b")), listOf(penEntry("a", 6.0, 190), penEntry("b", 4.0, 2))))
        val first = PdDose(ago(12), 8.5)
        val topUp = PdDose(ago(5), 1.0)
        moment(
            "grew",
            read(
                Report(rapid.serial, updated = listOf("a"), logged = 1.0),
                listOf(penEntry("a", 9.5, 12, pd = listOf(first, topUp))),
                before = mapOf("a" to penEntry("a", 8.5, 12, pd = listOf(first))),
            ),
        )
        moment(
            "big-read",
            read(
                Report(rapid.serial, created = listOf("a", "b", "c"), bigSince = ago(5 * 1440)),
                listOf(penEntry("a", 6.0, 5 * 1440), penEntry("b", 5.0, 2 * 1440), penEntry("c", 4.0, 3)),
            ),
        )
        moment("logged-question", read(Report(rapid.serial, created = listOf("a"), asked = listOf("q1")), listOf(primedDose), asking))
        moment("question", read(Report(rapid.serial, asked = listOf("q1")), ledger = asking))
        moment("nothing-new", read(Report(rapid.serial), last = penEntry("z", 4.5, 182)))
        moment("pending", read(Report(rapid.serial, pending = 1)))
        moment("undone", logged.copy(undone = true), canUndo = false)
        moment("failed", PenReadState(PenReadState.Stage.Failed, tip = true))
        moment("ask", PenReadState(PenReadState.Stage.Ask, rapid.serial, ledger = Ledger(echo)))
        val l = Ledger(mapOf(untested.serial to Pen(untested.serial, model = PenProfiles.NOVOPEN_6.id, since = 0, first = 0)))
        val check = PenReadState(PenReadState.Stage.Untested, untested.serial, ledger = l)
        moment("untested", check)
        moment("not-usable", check.copy(notUsable = true))
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
