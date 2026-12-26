// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.AppsActions
import app.mauri.sukrara.integrations.AppsContent
import app.mauri.sukrara.integrations.AppsUi
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.garmin.NotLogged
import app.mauri.sukrara.integrations.garmin.NotLoggedUi
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.integrations.localserver.XdripState
import app.mauri.sukrara.integrations.repeatedRowIcons
import app.mauri.sukrara.integrations.upload.UploadStatus
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Share with apps › Pebble: what each state lets the person do, and a picture of every state for the review (synthetic):
 * `build/outputs/roborazzi/pebble-*.png`, light, dark, Spanish and the largest font. No goldens: the owner hasn't approved the look.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h1500dp-xhdpi")
class PebblePageTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-26T14:35:00Z")
    private val gravel = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Known)
    private val pebble = mapOf(PebblePhoneApp.Pebble to PebbleTrust.Unchecked)
    private val time2 = PebbleDevice("w", "Pebble Time 2", "emery", PebbleApp.Hills.id)
    private val heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION)
    private val got = PebbleWatch(time2, delivered = now - Duration.ofSeconds(20), last = PebbleSent.Taken)
    private val all = PebblePhoneApp.entries.toSet()

    private fun uiOf(
        on: Boolean = true,
        apps: Map<PebblePhoneApp, PebbleTrust> = gravel,
        watches: List<PebbleWatch> = listOf(got),
        plugin: PebblePluginState = PebblePluginState(),
        out: Boolean = true,
        change: PebbleLinkState.() -> PebbleLinkState = { this },
    ) = PebbleUi(
        PebbleLinkState(PebbleSettings(on = on), apps, answering = on, watches = watches, heard = heard).change(),
        plugin,
        readers = all,
        out = out,
    )

    private val works = uiOf()
    private val late =
        NotLoggedUi(
            listOf(
                NotLogged("a", "rapid", "4.5", (now - Duration.ofMinutes(50)).epochSecond, WatchKind.Pebble),
                NotLogged("b", "carbs", "30", (now - Duration.ofHours(14)).epochSecond, WatchKind.Pebble),
                NotLogged("c", "long", "14", (now - Duration.ofDays(9)).epochSecond, WatchKind.Pebble),
            ),
        )
    private val unopened = PebbleWatch(time2.copy(open = null))
    private val states: List<Pair<String, PebbleUi>> =
        listOf(
            // what a test build shows today, on a phone with each app and with none
            "today-gravel" to uiOf(out = false),
            "today-pebble" to uiOf(apps = pebble, watches = emptyList(), out = false) { copy(answering = null, heard = emptyMap()) },
            "works" to works,
            "off" to uiOf(on = false, watches = emptyList()),
            "no-app" to uiOf(on = false, apps = emptyMap(), watches = emptyList()) { copy(heard = emptyMap()) },
            "no-app-left-on" to uiOf(apps = emptyMap(), watches = emptyList()),
            "foreign" to uiOf(on = false, apps = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Foreign), watches = emptyList()),
            "pebble-own" to uiOf(apps = pebble, watches = emptyList()) { copy(answering = null, heard = emptyMap()) },
            "pebble-own-alerts-on" to uiOf(apps = pebble, watches = emptyList()).copy(separateAlerts = true),
            "pebble-own-cannot-read" to uiOf(apps = pebble, watches = emptyList()).copy(separateAlerts = true, readers = emptySet()),
            "pebble-own-off" to uiOf(on = false, apps = pebble, watches = emptyList()) { copy(heard = emptyMap()) },
            "plugin-connected" to
                uiOf(apps = pebble, watches = emptyList(), plugin = PebblePluginState(connected = true)) { copy(heard = emptyMap()) },
            "plugin-read" to
                uiOf(
                    apps = pebble,
                    watches = emptyList(),
                    plugin = PebblePluginState(connected = true, read = now - Duration.ofMinutes(2)),
                ) { copy(heard = emptyMap()) },
            "plugin-port" to uiOf(apps = pebble, watches = emptyList(), plugin = PebblePluginState(connected = true, portBusy = true)),
            "choose" to
                uiOf(
                    apps = gravel + (PebblePhoneApp.Pebble to PebbleTrust.Known),
                    watches = emptyList(),
                ) { copy(answering = null) },
            "not-answering" to uiOf(watches = emptyList()) { copy(answering = false) },
            "no-watch" to uiOf(watches = emptyList()),
            "not-opened" to uiOf(watches = listOf(unopened)) { copy(heard = emptyMap()) },
            "not-allowed" to
                uiOf(watches = listOf(PebbleWatch(time2, last = PebbleSent.NotAllowed, failed = now))) {
                    copy(notAllowed = true, heard = emptyMap())
                },
            "update-watch" to uiOf { copy(heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION - 1)) },
            "update-phone" to uiOf { copy(heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION + 1)) },
            "cannot-read" to works.copy(readers = emptySet()),
            "two-watches" to
                uiOf(
                    watches =
                        listOf(
                            got.copy(last = PebbleSent.NoAnswer, failed = now),
                            PebbleWatch(PebbleDevice("v", "Pebble Round 2", "gabbro", null), delivered = now - Duration.ofMinutes(14)),
                        ),
                ),
            "alerts-off" to uiOf { copy(settings = settings.copy(alerts = false)) },
            // the app on the watch signs with a key this phone can't make: nothing logged or muted there arrives
            "no-key" to uiOf(watches = listOf(got.copy(device = time2.copy(open = PebbleApp.App.id)))) { copy(keyless = true) },
            // what a watch sent too late to be logged: two that still can be, one of over a day ago
            "not-logged" to works.copy(late = late),
            // and with the switch off, where the person may have turned it off since
            "not-logged-off" to uiOf(on = false, watches = emptyList()).copy(late = late),
            "all-on" to
                uiOf { copy(settings = settings.copy(opens = true, repeats = true, sound = true, throughQuiet = true)) },
        )

    private fun text(
        id: Int,
        vararg args: Any,
    ) = ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    @Composable
    private fun Page(
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(LocalInspectionMode provides true) {
            SukraraTheme(dark = dark, dynamic = false) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).verticalScroll(rememberScrollState()),
                ) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
                }
            }
        }
    }

    private fun gallery(
        name: String,
        dark: Boolean = false,
    ) {
        var current by mutableStateOf<PebbleUi?>(works)
        var asks by mutableStateOf(false)
        compose.setContent {
            Page(dark) {
                current?.let { PebbleContent(it, now, PebbleActions()) } ?: Rows()
                if (asks) PebbleConnectDialog("8743") {}
            }
        }
        val repeats = mutableListOf<String>()
        for ((state, ui) in states) {
            current = ui
            compose.waitForIdle()
            compose.repeatedRowIcons().takeIf { it.isNotEmpty() }?.let { repeats += "$state repeats $it" }
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/pebble-$state-$name.png")
        }
        current = null
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pebble-row-$name.png")
        asks = true
        compose.waitForIdle()
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/pebble-asks-$name.png")
        assertTrue(repeats.joinToString("\n"), repeats.isEmpty())
    }

    /** The row on Share with apps as each state words it, one page under the other. */
    @Composable
    private fun Rows() {
        for ((state, ui) in states) {
            if (state !in ROWS) continue
            app.mauri.sukrara.designsystem.rows
                .InfoRow(state, summary = pebbleStatusText(PebbleStatus.of(ui), now))
        }
    }

    @Test fun light() = gallery("light")

    @Test fun dark() = gallery("dark", dark = true)

    @Test
    @Config(qualifiers = "+es")
    fun spanish() = gallery("es")

    @Test
    @Config(qualifiers = "+h3000dp", fontScale = 2f)
    fun largestFont() = gallery("font2x")

    /** Share with apps itself, with the Pebble row under Garmin's. */
    @Test
    fun theRowOnShareWithApps() {
        compose.setContent {
            Page { AppsContent(AppsUi(true, XdripState.Off, emptyList(), UploadStatus.Off, pebble = works), now, AppsActions()) }
        }
        compose.onNodeWithText("Pebble Time 2 got your glucose at", substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pebble-apps-light.png")
    }

    private val set = mutableListOf<Pair<String, Boolean>>()

    private fun show(ui: PebbleUi) =
        compose.setContent {
            Page {
                PebbleContent(
                    ui,
                    now,
                    PebbleActions(set = { s: Setting<Boolean>, on ->
                        set +=
                            s.id to on
                    }),
                )
            }
        }

    private fun tap(id: Int) = compose.onNodeWithText(text(id)).performScrollTo().performClick()

    @Test
    fun theMainSwitchTurnsItOnAndOff() {
        show(works)
        tap(R.string.in_pebble_switch)
        assertEquals(listOf("apps.pebble" to false), set)
    }

    /** Without a Pebble app it can't be turned on; left on from before, it can still be turned off. */
    @Test
    fun withoutAPebbleAppItCanOnlyBeTurnedOff() {
        var ui by mutableStateOf(states.first { it.first == "no-app" }.second)
        compose.setContent { Page { PebbleContent(ui, now, PebbleActions(set = { s, on -> set += s.id to on })) } }
        tap(R.string.in_pebble_switch)
        assertEquals(emptyList<Pair<String, Boolean>>(), set)
        ui = states.first { it.first == "no-app-left-on" }.second
        compose.waitForIdle()
        tap(R.string.in_pebble_switch)
        assertEquals(listOf("apps.pebble" to false), set)
    }

    /** What makes the watch vibrate more or closes what is open there is off until the person turns it on, and never while alerts are off. */
    @Test
    fun theLouderAlertsAreAskedFor() {
        PebbleSettings().let { assertEquals(listOf(false, false, false, false), listOf(it.opens, it.repeats, it.sound, it.throughQuiet)) }
        var ui by mutableStateOf(works)
        compose.setContent { Page { PebbleContent(ui, now, PebbleActions(set = { s, on -> set += s.id to on })) } }
        val louder = listOf(R.string.in_pebble_opens, R.string.in_pebble_quiet, R.string.in_pebble_repeats, R.string.in_pebble_sound)
        louder.forEach(::tap)
        assertEquals(
            listOf("apps.pebble.opens", "apps.pebble.throughQuiet", "apps.pebble.repeats", "apps.pebble.sound").map { it to true },
            set,
        )
        set.clear()
        for (state in listOf("alerts-off", "not-opened", "pebble-own", "off")) {
            ui = states.first { it.first == state }.second
            compose.waitForIdle()
            louder.forEach(::tap)
            assertEquals(state, emptyList<Pair<String, Boolean>>(), set)
        }
    }

    @Test
    fun theFixOfEachStateIsOnThePage() {
        val opened = mutableListOf<Pair<PebblePhoneApp, String?>>()
        val other = mutableListOf<String>()
        var ui by mutableStateOf(states.first { it.first == "not-allowed" }.second)
        compose.setContent {
            Page {
                PebbleContent(
                    ui,
                    now,
                    PebbleActions(
                        open = { app, uuid -> opened += app to uuid },
                        get = { other += "get ${it.key}" },
                        openAccess = { other += "access" },
                        openAlerts = { other += "alerts" },
                        updateSukrara = { other += "update" },
                        choose = { other += "choose ${it.key}" },
                    ),
                )
            }
        }

        fun state(name: String) {
            ui = states.first { it.first == name }.second
            compose.waitForIdle()
        }
        // the watch app's own page in the Pebble app, where it is allowed
        compose.onNode(hasContentDescription(text(R.string.in_pebble_open, "Gravel"))).performClick()
        assertEquals(PebblePhoneApp.Gravel to PebbleApp.Hills.id, opened.last())
        state("no-watch")
        compose.onNode(hasContentDescription(text(R.string.in_pebble_open, "Gravel"))).performClick()
        assertEquals(PebblePhoneApp.Gravel to null, opened.last())
        state("no-app")
        tap(R.string.in_pebble_gravel)
        state("cannot-read")
        tap(R.string.in_pebble_access_allow)
        state("pebble-own")
        tap(R.string.in_pebble_separate)
        tap(R.string.in_pebble_plugin)
        assertEquals(PebblePhoneApp.Pebble to PebbleApp.Plugin.id, opened.last())
        state("choose")
        tap(R.string.in_pebble_gravel)
        assertEquals(listOf("get gravel", "access", "alerts", "choose gravel"), other)
        // *Update* opens the watch app that is old, also when it is a face
        state("update-watch")
        tap(DsR.string.ds_update)
        assertEquals(PebblePhoneApp.Gravel to PebbleApp.Hills.id, opened.last())
        ui = uiOf { copy(heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION, PebbleApp.App.test to PebblePlan.VERSION - 1)) }
        compose.waitForIdle()
        tap(DsR.string.ds_update)
        assertEquals("the build it speaks from", PebblePhoneApp.Gravel to PebbleApp.App.test, opened.last())
        state("update-phone")
        tap(DsR.string.ds_update)
        assertEquals("update", other.last())
    }

    /** Without a key nothing logged or muted on the watch arrives (#429): said where the watch is, with the way out, and only that as a problem. */
    @Test
    fun whatDoesntWorkFromTheWatchIsSaidWhereTheWatchIs() = keylessIsSaid()

    @Test
    @Config(qualifiers = "+es", fontScale = 2f)
    fun whatDoesntWorkFromTheWatchIsSaidInTheLargestSpanish() = keylessIsSaid()

    private fun keylessIsSaid() {
        var ui by mutableStateOf(states.first { it.first == "no-key" }.second)
        compose.setContent { Page { PebbleContent(ui, now, PebbleActions()) } }
        val problem = text(R.string.in_pebble_keyless)
        compose.onNode(hasText("Pebble Time 2") and hasText(problem, substring = true)).performScrollTo().assertIsDisplayed()
        val said =
            compose
                .onNodeWithText(problem, substring = true, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
        val connected = text(R.string.in_garmin_connected)

        fun colourOf(words: String) =
            said.text.indexOf(words).let { i ->
                said.spanStyles
                    .last { i >= it.start && i < it.end }
                    .item.color
            }
        assertNotEquals("$said", colourOf(problem), colourOf(connected))
        ui = works
        compose.waitForIdle()
        compose.onNodeWithText(problem, substring = true).assertDoesNotExist()
        compose.onNodeWithText(connected, substring = true).assertExists()
    }

    /** The plugin ends here, also while Pebble is off, and with Gravel alone it is greyed with what it needs. */
    @Test
    fun thePluginEndsHere() {
        var ended = 0
        var ui by mutableStateOf(uiOf(on = false, apps = pebble, watches = emptyList(), plugin = PebblePluginState(connected = true)))
        compose.setContent { Page { PebbleContent(ui, now, PebbleActions(disconnect = { ended++ })) } }
        tap(R.string.in_pebble_disconnect)
        compose.onNode(hasText(text(R.string.in_pebble_disconnect)) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, ended)
        ui = works
        compose.waitForIdle()
        // drawn once, under the group's title; the row has it for TalkBack only
        compose.onNode(hasText(text(R.string.in_pebble_needs_pebble)) and hasText(text(R.string.in_pebble_plugin))).assertExists()
    }

    /** On, and the Pebble app can't read notifications: the page doesn't say that alerts arrive. */
    @Test
    fun alertsAreNotSaidToArriveWhenTheyDoNot() {
        var ui by mutableStateOf(states.first { it.first == "pebble-own-alerts-on" }.second)
        compose.setContent { Page { PebbleContent(ui, now, PebbleActions()) } }
        compose.onNodeWithText(text(R.string.in_pebble_separate_on)).assertExists()
        ui = states.first { it.first == "pebble-own-cannot-read" }.second
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.in_pebble_access_none)).assertExists()
        compose.onNodeWithText(text(R.string.in_pebble_separate_on)).assertDoesNotExist()
    }

    /** The question shows the number and nothing but *Allow* is a yes. */
    @Test
    fun theQuestionShowsItsNumber() {
        val answers = mutableListOf<Boolean>()
        compose.setContent { Page { PebbleConnectDialog("0043") { answers += it } } }
        compose.onNodeWithText("0043").assertExists()
        compose.onNode(hasContentDescription("0 0 4 3")).assertExists()
        compose.onNodeWithText("Not now").performClick()
        tapDialog(R.string.in_pebble_ask_allow)
        assertEquals(listOf(false, true), answers)
    }

    /** A small phone lying down, the largest text: the number can be brought into view, and both answers are there all the time. */
    @Test
    @Config(qualifiers = "w480dp-h320dp-land", fontScale = 2f)
    fun theQuestionFitsTheSmallestScreen() {
        compose.setContent { Page { PebbleConnectDialog("8743") {} } }
        for (answer in listOf("Not now", text(R.string.in_pebble_ask_allow))) compose.onNodeWithText(answer).assertIsDisplayed()
        compose.onNodeWithText("8743").performScrollTo().assertIsDisplayed()
        for (answer in listOf("Not now", text(R.string.in_pebble_ask_allow))) compose.onNodeWithText(answer).assertIsDisplayed()
    }

    private fun tapDialog(id: Int) = compose.onNode(hasText(text(id)) and hasAnyAncestor(isDialog())).performClick()

    private companion object {
        val ROWS =
            setOf(
                "works",
                "off",
                "no-app",
                "foreign",
                "pebble-own",
                "plugin-connected",
                "plugin-read",
                "choose",
                "not-answering",
                "no-watch",
                "not-opened",
                "not-allowed",
                "update-watch",
                "update-phone",
            )
    }
}
