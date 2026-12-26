// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.graph.RingSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/** What the metrics' pages do (#315): active insulin among them, how many, the order, the pump's statuses, the preview. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h3000dp-xhdpi")
class MetricsPagesTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { SukraraTheme(dark = false, dynamic = false) { content() } }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performTouchInput { click() }

    private var slots: List<RingSpec> = emptyList()
    private val keep = GraphActions(slots = { slots = it })

    @Test
    fun `choosing active insulin on the second metric swaps it with the main one`() {
        show { MetricContent(MetricSlot.Second, GraphConfig(), keep, {}, pump = MetricsScenes.PUMP) }
        compose.onNodeWithText("It's the main metric now: choosing it here swaps the two", useUnmergedTree = true).assertExists()
        tap("Active insulin")
        assertEquals("TIR:604800:0,IOB:0:0,TIR:2592000:1", GraphText.slotsText(slots))
    }

    @Test
    fun `without a pump active insulin is there, greyed, and says what it needs`() {
        show { MetricContent(MetricSlot.Main, GraphConfig(), keep, {}) }
        compose.onNodeWithText("Active insulin").assertIsNotEnabled()
        compose.onNodeWithText("Needs an insulin pump", useUnmergedTree = true).assertExists()
        tap("Active insulin")
        assertTrue(slots.isEmpty())
        // the main one is never dimmed, and says so
        compose.onNodeWithText("The main metric is never dimmed", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a pump user whose data doesn't come is never told they need a pump`() {
        show { MetricContent(MetricSlot.Main, GraphConfig(), keep, {}, pump = PumpHere(user = true)) }
        compose.onNodeWithText("Sukrara has no data from your pump", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Needs an insulin pump", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a period another metric shows can't be chosen`() {
        show { MetricContent(MetricSlot.Second, GraphConfig(), keep, {}, pump = MetricsScenes.PUMP) }
        tap("Period")
        compose.onNodeWithText("30 days").assertIsNotEnabled()
        compose.onNodeWithText("Your third metric shows this already", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("14 days").performClick()
        assertEquals(14 * 86_400L, slots[1].windowS)
    }

    @Test
    fun `how many, what when they don't fit, and the notification's own`() {
        val did = mutableListOf<String>()
        val a =
            GraphActions(
                metricsShown = { did += "$it" },
                metricsSmaller = { did += "smaller $it" },
                metricsPlace = { p, n -> did += "$p $n" },
            )
        show { MetricsShownContent(GraphConfig(placeMetrics = mapOf(GraphPlace.WIDGETS to 1)), a, {}) }
        compose.onNodeWithText("Up to 3").assertIsSelected()
        tap("None")
        tap("Make them smaller")
        tap("Notification")
        compose.onNodeWithText("Same as the app (up to 3)").assertIsSelected()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("0", "smaller true"), did)
    }

    @Test
    fun `the order's two choices`() {
        val did = mutableListOf<String>()
        show {
            MetricsOrderContent(
                GraphConfig(),
                GraphActions(mainLeft = { did += "left $it" }, temporaryBefore = { did += "before $it" }),
                {},
            )
        }
        tap("On the left")
        tap("Before the main metric")
        assertEquals(listOf("left true", "before true"), did)
    }

    @Test
    fun `a 780G's statuses have its words, and what it never sends is greyed`() {
        val did = mutableListOf<Pair<OverrideKind, Boolean>>()
        show { PumpStatusContent(GraphConfig(), GraphActions(pumpStatus = { k, on -> did += k to on }), {}, pump = MetricsScenes.PUMP) }
        // once under the title, and read on each of the four
        compose.onNodeWithText("SmartGuard is off: you set the basal", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("Your MiniMed 780G doesn't send these").assertCountEquals(5)
        tap("Temp Target")
        tap("Sleep mode")
        tap("Insulin stopped")
        assertEquals(listOf(OverrideKind.Less to false), did)
        compose.onNode(hasText("Insulin stopped") and isToggleable()).assertIsNotEnabled()
    }

    @Test
    fun `without a pump the statuses show, greyed, under the way to choose one`() {
        var opened = 0
        show { PumpStatusContent(GraphConfig(), GraphActions(openChoosePump = { opened++ }), {}) }
        compose.onNodeWithText("This page needs one", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Auto mode is off: you set the basal", useUnmergedTree = true).assertExists()
        for (brand in listOf("SmartGuard", "MiniMed", "Control-IQ")) {
            compose.onNodeWithText(brand, substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
        compose.onNode(hasText("Insulin suspended") and isToggleable()).assertIsNotEnabled()
        compose.onNodeWithText("Your data").assertIsNotEnabled()
        compose.onNodeWithText("Choose pump").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `every graph page that needs a pump starts with Source's Choose pump row, and with the pump while its data doesn't come`() {
        val opened = mutableListOf<String>()
        val actions = GraphActions(openChoosePump = { opened += "choose" }, openSource = { opened += "source" })
        val c = GraphConfig()
        val pages: List<@Composable (PumpHere) -> Unit> =
            listOf(GraphPart.IOB, GraphPart.LINE, GraphPart.RESERVOIR, GraphPart.BATTERY)
                .map { k -> @Composable { p: PumpHere -> PartContent(k, c, actions, {}, pump = p) } } +
                listOf({ p -> InsulinShapeContent(c, actions, {}, pump = p) }, { p -> ScaleContent(c, actions, {}, pump = p) })
        var page by mutableIntStateOf(0)
        var pump by mutableStateOf(PumpHere())
        show { key(page) { pages[page](pump) } }
        for (i in pages.indices) {
            page = i
            pump = PumpHere()
            compose.onNodeWithText("This page needs one", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("Choose pump").performClick()
            pump = PumpHere(user = true)
            compose.waitForIdle()
            compose.onNodeWithText("This page needs one", useUnmergedTree = true).assertDoesNotExist()
            compose.onAllNodesWithText("Insulin pump")[0].performClick()
        }
        assertEquals(List(pages.size) { listOf("choose", "source") }.flatten(), opened)
    }

    @Test
    fun `with a pump rapid insulin has no time of its own`() {
        show { LastTreatmentContent(GraphConfig(), GraphActions(), {}, pump = MetricsScenes.PUMP) }
        compose.onNodeWithText("Rapid insulin").assertIsNotEnabled()
        compose.onNodeWithText("Your boluses are already in active insulin", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `Example or Your data holds from page to page`() {
        val choice = PreviewChoice()
        val own = OwnPreview(yours = { all -> Text(if (all) "header" else "card") }, choice = choice)
        var order by mutableStateOf(false)
        show {
            if (order) {
                MetricsOrderContent(GraphConfig(), GraphActions(), {
                }, preview = own)
            } else {
                MetricsContent(GraphConfig(), GraphActions(), {}, preview = own)
            }
        }
        compose.onNodeWithText("card").assertDoesNotExist()
        compose.onNodeWithText("Your data").performClick()
        compose.onNodeWithText("card").assertExists()
        order = true
        compose.onNodeWithText("header").assertExists()
        assertTrue(choice.yours)
    }

    /** contracts/pump/words.json: the pumps' own words, in both languages, and what each source sends. */
    @Test
    fun `each pump's words are its own`() {
        val json =
            Json
                .parseToJsonElement(
                    app.mauri.sukrara.core.testing.Contracts
                        .file("pump/words.json")
                        .readText(),
                ).jsonObject

        fun word(
            o: JsonObject,
            key: String,
            lang: String,
        ) = o[key]
            ?.jsonObject
            ?.getValue(lang)
            ?.jsonPrimitive
            ?.content
        val models = json.getValue("models").jsonArray.map { it.jsonObject }
        assertEquals(models.map { it.getValue("id").jsonPrimitive.content }, PumpWords.entries.mapNotNull { it.model })
        val app = RuntimeEnvironment.getApplication()
        for (lang in listOf("en", "es")) {
            val conf =
                android.content.res
                    .Configuration(app.resources.configuration)
                    .apply { setLocale(Locale.forLanguageTag(lang)) }
            val res = app.createConfigurationContext(conf).resources
            for (w in PumpWords.entries) {
                val m = models.firstOrNull { it.getValue("id").jsonPrimitive.content == w.model } ?: json.getValue("default").jsonObject
                // "El modo automático", as a sentence starts with it
                assertTrue("$w $lang", res.getString(w.auto).endsWith(checkNotNull(word(m, "auto", lang)), ignoreCase = true))
                assertEquals("$w $lang", word(m, "less", lang), w.less?.let(res::getString))
            }
        }
        val sends =
            json.getValue("sources").jsonArray.associate { s ->
                s.jsonObject
                    .getValue("id")
                    .jsonPrimitive.content to
                    s.jsonObject
                        .getValue("sends")
                        .jsonArray
                        .map { it.jsonPrimitive.content }
            }
        assertEquals(sends, PumpWords.SENDS.mapValues { (_, v) -> v.map { it.id } })
        // a source not in the table: whatever its capabilities allow
        val loop = MetricsScenes.source("nightscout", null)
        assertEquals(PumpLook.STATUSES.toSet() - setOf(OverrideKind.Bolus, OverrideKind.Extended), PumpWords.sends(loop))
        assertFalse(OverrideKind.Sleep in PumpWords.sends(checkNotNull(MetricsScenes.PUMP.source)))
        assertEquals(R.string.st_auto_tandem, PumpWords.of("tandem_mobi").auto)
    }
}
