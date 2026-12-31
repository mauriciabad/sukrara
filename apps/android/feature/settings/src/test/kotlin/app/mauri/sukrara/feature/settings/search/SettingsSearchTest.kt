// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.search

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsHighlight
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.OTHER_DEVICES
import app.mauri.sukrara.feature.settings.QuietKind
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.graph.MetricSlot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings search: matching (accents, case, word starts, stock Settings' ranking), the index and opening a result. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class SettingsSearchTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alerts = SearchTarget.Page(SettingsRoute.Alerts)
    private val graph = SearchTarget.Page(SettingsRoute.Graph)

    @After fun clear() = SettingsHighlight.request(null)

    private fun item(
        title: String,
        summary: String? = null,
        where: String = "Alerts",
        target: SearchTarget = alerts,
        keywords: String? = null,
        depth: Int = 1,
    ) = SearchItem(title, summary, where, target, highlight = title, keywords = keywords, depth = depth)

    /** The whole index in this language, as the search lists it. */
    private fun index(
        pens: Boolean = true,
        wearer: Boolean = true,
    ) = SettingsIndex.entries.filter { it.shownOn(pens, wearer) }.map { it.item(context.resources) }

    @Test
    fun foldDropsAccentsAndCase() {
        assertEquals("ultimo azucar", SettingsSearch.fold("Último Azúcar"))
        assertEquals("nino", SettingsSearch.fold("NIÑO"))
    }

    @Test
    fun matchesWordStartsIgnoringAccents() {
        val items = listOf(item("Último tratamiento"), item("Vibración"), item("Mute all"))
        assertEquals(listOf("Último tratamiento"), SettingsSearch.match("ultimo", items).map { it.title })
        assertEquals(listOf("Vibración"), SettingsSearch.match("VIBRA", items).map { it.title })
        // inside a title word doesn't count: "ute" is not a word start
        assertTrue(SettingsSearch.match("ute", items).isEmpty())
        // every query word must match
        assertTrue(SettingsSearch.match("mute vibr", items).isEmpty())
        assertTrue(SettingsSearch.match("   ", items).isEmpty())
    }

    /**
     * Stock Settings' ranks (the PoC's): the title's first word 1, another title word 3, a part of the summary or a
     * keyword 7, the breadcrumb (page, group) 9; a result ranks as its worst word; ties: the shallower row first.
     */
    @Test
    fun ranksLikeStockSettings() {
        val items =
            listOf(
                item("Time shown", where = "Graph › Time shown", target = graph),
                item("Each alert's sound", summary = "Plays the sound"),
                item("Volume", summary = "Each alert's sound", depth = 2),
                item("Pack of sounds"),
                item("Sound pack", depth = 2),
                item("Pens", keywords = "NovoPen soundless"),
            )
        assertEquals(
            listOf("Sound pack", "Each alert's sound", "Pack of sounds", "Pens", "Volume"),
            SettingsSearch.match("sound", items).map { it.title },
        )
        // a part of a summary counts ("ound" in "sound"), never inside a title word
        assertEquals(listOf("Each alert's sound", "Volume"), SettingsSearch.match("ound", items).map { it.title })
        // "graph" is only in where "Time shown" is: still found
        assertEquals(listOf("Time shown"), SettingsSearch.match("graph", items).map { it.title })
        // same rank: the shallower row first
        val tied = listOf(item("Low", depth = 2), item("Low", where = "Settings", depth = 0))
        assertEquals(listOf(0, 2), SettingsSearch.match("low", tied).map { it.depth })
    }

    /**
     * #181 (the owner: "search night, click Night alerts"): a page is one result, the row that opens it; it opens the
     * page through the menus' path (Alerts, then Night alerts), at its top. Its rows say where they are.
     */
    @Test
    fun aPageIsOneResult() {
        val night = SettingsSearch.match("night", index()).filter { it.title == context.getString(R.string.st_night_title) }
        assertEquals(1, night.size)
        val result = night.single()
        assertEquals(SearchTarget.Page(SettingsRoute.NightAlerts), result.target)
        assertNull(result.highlight)
        assertEquals("Alerts", result.where)
        assertEquals(Section.Alerts, result.section)
        assertEquals(listOf(SettingsRoute.Alerts, SettingsRoute.NightAlerts), SettingsIndex.path(SettingsRoute.NightAlerts))
        val starts = SettingsSearch.match("night starts", index()).first()
        assertEquals("Starts", starts.title)
        assertEquals("Starts", starts.highlight)
        assertEquals("Alerts › Night alerts", starts.where)
    }

    /** The group's name finds its rows and shows in the breadcrumb; keywords find rows they never show on. */
    @Test
    fun groupsAndKeywordsFindRows() {
        val quiet = SettingsSearch.match("quiet times", index())
        assertTrue(
            quiet.map { it.title }.containsAll(
                listOf(
                    "Mute highs after insulin",
                    "Mute lows after carbs",
                    "Mute highs falling back into range",
                    "Mute lows rising back into range",
                ),
            ),
        )
        assertEquals("Alerts › Automatic mute", quiet.first { it.title == "Mute lows after carbs" }.where)
        assertEquals(context.getString(R.string.st_pens_title), SettingsSearch.match("novopen", index()).first().title)
        // where pens can't be read: its greyed row alone, nothing of its page
        val greyed = SettingsSearch.match("novopen", index(pens = false)).single()
        assertEquals(SearchTarget.Page(SettingsRoute.Pens), greyed.target)
        assertEquals(context.getString(R.string.st_lock_time), SettingsSearch.match("timer", index()).first().title)
    }

    @Test
    fun theCarIsFoundByWhatPeopleCallIt() {
        val page = SearchTarget.Page(SettingsRoute.AndroidAuto)
        for (q in listOf("car", "driving", "music", "spotify", "album", "android auto")) {
            assertTrue(q, SettingsSearch.match(q, index()).any { it.target == page && it.highlight == null })
        }
    }

    @Test
    @Config(qualifiers = "es")
    fun theCarIsFoundInSpanish() {
        val page = SearchTarget.Page(SettingsRoute.AndroidAuto)
        for (q in listOf("coche", "conducir", "musica", "portada", "cancion")) {
            assertTrue(q, SettingsSearch.match(q, index()).any { it.target == page && it.highlight == null })
        }
    }

    /** The alerts pages took the glossary's words (#315): what they were called still finds them. */
    @Test
    fun oldAlertWordsStillFind() {
        for ((old, page) in mapOf(
            "alert sources" to SettingsRoute.AlertSources,
            "alert thresholds" to SettingsRoute.ThresholdReview,
            "quiet times" to SettingsRoute.QuietRulePage(QuietKind.AfterInsulin),
        )) {
            assertTrue(old, SettingsSearch.match(old, index()).any { it.target == SearchTarget.Page(page) })
        }
    }

    @Test
    @Config(qualifiers = "es")
    fun oldAlertWordsStillFindInSpanish() {
        for ((old, page) in mapOf(
            "fuentes de alertas" to SettingsRoute.AlertSources,
            "umbrales" to SettingsRoute.ThresholdReview,
            "silencios" to SettingsRoute.QuietRulePage(QuietKind.AfterInsulin),
            "bajo" to SettingsRoute.AlertKindPage(AlertKind.LOW),
            "muy alto" to SettingsRoute.AlertKindPage(AlertKind.VERY_HIGH),
            "bajando" to SettingsRoute.AlertKindPage(AlertKind.FALLING_FAST),
        )) {
            assertTrue(old, SettingsSearch.match(old, index()).any { it.target == SearchTarget.Page(page) })
        }
    }

    /** A quiet rule's row opens its page; its length is found there, flashed, through Alerts › the rule. */
    @Test
    fun quietRuleLengthIsOnTheRulesPage() {
        val carbs = SettingsSearch.match("quiet lows after carbs", index()).first()
        assertEquals(SearchTarget.Page(SettingsRoute.QuietRulePage(QuietKind.AfterCarbs)), carbs.target)
        assertEquals(null, carbs.highlight)
        val within = SettingsSearch.match("back in range within", index())
        val falling = within.first { it.target == SearchTarget.Page(SettingsRoute.QuietRulePage(QuietKind.FallingHigh)) }
        assertEquals("Alerts › Mute highs falling back into range", falling.where)
        assertEquals("Back in range within", falling.highlight)
        assertEquals(
            listOf(SettingsRoute.Alerts, SettingsRoute.QuietRulePage(QuietKind.FallingHigh)),
            SettingsIndex.path(SettingsRoute.QuietRulePage(QuietKind.FallingHigh)),
        )
    }

    /** #205: the pages' old names still find where they moved (muscle memory), in both languages' words. */
    @Test
    fun oldPageNamesFindTheNewPages() {
        val readings = SearchTarget.Page(SettingsRoute.Readings)
        val metrics = SearchTarget.Page(SettingsRoute.Metrics)
        val files = SearchTarget.Page(SettingsRoute.ImportExport)
        assertTrue(SettingsSearch.match("ranges", index()).any { it.target == readings })
        assertTrue(SettingsSearch.match("rings", index()).any { it.target == metrics })
        assertTrue(SettingsSearch.match("export", index()).any { it.target == files })
        assertTrue(SettingsSearch.match("mmol", index()).any { it.target == readings })
        // a moved row keeps its words: the metrics' rows are found in Metrics, the settings file on Import and export
        assertTrue(SettingsSearch.match("gmi", index()).any { it.section == Section.Metrics })
        assertEquals(
            "Metrics › Second metric › Time in range ring › Number in the ring",
            SettingsSearch.match("very good", index()).first { it.section == Section.Metrics }.where,
        )
        assertEquals("Import and export › Settings file", SettingsSearch.match("reset all settings", index()).first().where)
        assertTrue(SettingsSearch.match("fine", index()).any { it.target == SearchTarget.Page(SettingsRoute.AlertsFineTuning) })
    }

    /** Every settings page with rows of its own is searchable. */
    @Test
    fun everyPageHasEntries() {
        val pages =
            listOf(
                SettingsRoute.Alerts,
                SettingsRoute.NightAlerts,
                SettingsRoute.AlertsFineTuning,
                SettingsRoute.Readings,
                SettingsRoute.TrendArrow,
                SettingsRoute.Graph,
                SettingsRoute.GraphMarks,
                SettingsRoute.Metrics,
                SettingsRoute.MetricPage(MetricSlot.Main),
                SettingsRoute.LastTreatment,
                SettingsRoute.TirRings,
                SettingsRoute.ImportExport,
                SettingsRoute.LockScreen,
                SettingsRoute.Pens,
                SettingsRoute.Reliability,
                SettingsRoute.StatusBar,
                SettingsRoute.SensorEnd,
                SettingsRoute.Guides,
                SettingsRoute.Guide,
                SettingsRoute.About,
                SettingsRoute.ThresholdReview,
                SettingsRoute.Advanced,
                SettingsRoute.Root,
                SettingsRoute.SettingsFrom,
            ) + AlertKind.entries.map(SettingsRoute::AlertKindPage) + AlertKind.entries.map(SettingsRoute::NightKindPage) +
                QuietKind.entries.map(SettingsRoute::QuietRulePage)
        val targets = SettingsIndex.entries.map { it.target }.toSet()
        for (p in pages) assertTrue("$p has no search entries", SearchTarget.Page(p) in targets)
        // Export data and Import history are `:integrations`' rows on Import and export: the app's AppsSearch lists them
        val inApp = setOf(OtherPage.Export, OtherPage.Import)
        for (o in OtherPage.entries - inApp) assertTrue("$o has no search entry", SearchTarget.Other(o) in targets)
    }

    /** Sensor end is inside Sensor, Graph and metrics inside Guides (the owner, 2026-12-17): found under the old words. */
    @Test
    fun theMovedPagesAreFoundByTheirOldWords() {
        for (word in listOf("sensor end", "reminder", "countdown")) {
            val found = SettingsSearch.match(word, index()).filter { it.target == SearchTarget.Page(SettingsRoute.SensorEnd) }
            assertEquals(word, 1, found.count { it.title == "Sensor end" })
        }
        assertEquals("Sensor", SettingsSearch.match("sensor end", index()).first { it.title == "Sensor end" }.where)
        val bedtime = SettingsSearch.match("bedtime", index()).first { it.target == SearchTarget.Page(SettingsRoute.SensorEnd) }
        assertEquals("Sensor › Sensor end › Night", bedtime.where)
        for (word in listOf("guide", "symbols", "legend")) {
            val found = SettingsSearch.match(word, index()).map { it.target }
            assertTrue(word, SearchTarget.Page(SettingsRoute.Guides) in found)
            assertTrue(word, SearchTarget.Page(SettingsRoute.Guide) in found)
        }
        assertEquals(listOf(SettingsRoute.Guides, SettingsRoute.Guide), SettingsIndex.path(SettingsRoute.Guide))
    }

    /** #134: Profile and Backup are the wearer's rows, Settings from a follower's; pens only where pens are read. */
    @Test
    fun rowsAreFilteredByRole() {
        fun targets(
            pens: Boolean,
            wearer: Boolean,
        ) = SettingsIndex.entries
            .filter { it.shownOn(pens, wearer) }
            .map { it.target }
            .toSet()
        val wearer = targets(pens = false, wearer = true)
        val follower = targets(pens = false, wearer = false)
        val profile = SearchTarget.Other(OtherPage.Profile)
        val backup = SearchTarget.Other(OtherPage.Backup)
        val from = SearchTarget.Page(SettingsRoute.SettingsFrom)
        assertTrue(profile in wearer && backup in wearer && from !in wearer)
        assertTrue(profile !in follower && backup !in follower && from in follower)
        // the pens' row is on every first page, greyed where they can't be read; what is on their page only where they can
        assertTrue(SearchTarget.Page(SettingsRoute.Pens) in wearer && SearchTarget.Page(SettingsRoute.Pens) in follower)
        assertFalse(SearchTarget.Page(SettingsRoute.PenDetection) in wearer)
        assertTrue(SearchTarget.Page(SettingsRoute.PenDetection) in targets(pens = true, wearer = true))
    }

    /**
     * Appendix G: someone else's glucose from a source that isn't a Sukrara link (LibreLinkUp, Nightscout) has no
     * *Settings from* (the search opened a blank page) and no escalation rows (they act nowhere there, finding 9); a
     * follower with its own settings takes no escalations either.
     */
    @Test
    fun linkRowsOnlyWhileLinked() {
        fun titles(
            linked: Boolean,
            theirSettings: Boolean = linked,
        ) = SettingsIndex.entries.filter { it.shownOn(pens = false, wearer = false, linked = linked, theirSettings = theirSettings) }
        val from = SearchTarget.Page(SettingsRoute.SettingsFrom)
        val elsewhere = titles(linked = false)
        assertTrue(elsewhere.none { it.target == from || it.on == from })
        assertTrue(elsewhere.none { it.title == R.string.st_escalation_follow || it.title == R.string.st_escalation_on })
        assertTrue(titles(linked = true).any { it.target == from })
        assertTrue(titles(linked = true).any { it.title == R.string.st_escalation_follow })
        assertTrue(titles(linked = true, theirSettings = false).none { it.title == R.string.st_escalation_follow })
    }

    /**
     * The Google Play build (no updater: #188) finds no *Check again* and no update switches; both builds find the root
     * rows (#142), the privacy policy and *About the versions*.
     */
    @Test
    fun rowsOfTheOtherBuildAreNotFound() {
        fun titles(updater: Boolean) = SettingsIndex.entries.filter { it.shownOn(pens = true, wearer = true, updater) }.map { it.title }
        val play = titles(updater = false)
        val full = titles(updater = true)
        for (t in listOf(R.string.st_update_check_again, R.string.st_update_auto_checks, R.string.st_update_auto_install)) {
            assertTrue(t !in play && t in full)
        }
        val both =
            listOf(
                DsR.string.ds_notif_style_root,
                R.string.st_root_colour,
                R.string.st_root_placement,
                R.string.st_lock_widget,
                R.string.st_privacy,
                DsR.string.ds_notif_style_chip,
                R.string.st_about_version,
                R.string.st_about_versions,
            )
        for (t in both) assertTrue(t in play && t in full)
    }

    @Test
    fun otherDevicesLeadToTheirAboutRows() {
        for (device in OTHER_DEVICES) {
            val name = context.getString(device.name)
            val hit = SettingsSearch.match(name.substringAfterLast(' '), index()).single { it.title == name }
            assertEquals(SearchTarget.Page(SettingsRoute.About), hit.target)
            assertEquals(name, hit.highlight)
        }
    }

    /** #134: a hit on an alert's own row opens that alert's page ("Repeat every · Alerts › Low › Alert when"). */
    @Test
    fun alertRowsOpenTheirAlert() {
        val hits = SettingsSearch.match("low remind", index())
        val low = hits.first { it.target == SearchTarget.Page(SettingsRoute.AlertKindPage(AlertKind.LOW)) }
        assertEquals("Repeat every", low.title)
        assertEquals("Alerts › Low › Alert when", low.where)
        assertEquals(
            listOf(SettingsRoute.Alerts, SettingsRoute.AlertKindPage(AlertKind.LOW)),
            SettingsIndex.path(SettingsRoute.AlertKindPage(AlertKind.LOW)),
        )
        // the list's own rows still lead to the list
        assertEquals(alerts, SettingsSearch.match("sound pack", index()).first().target)
    }

    @Test
    fun recentSearchesKeepTheNewestFiveOnce() {
        var recent = emptyList<String>()
        for (q in listOf("alarma", " Vibración ", "graph", "ALARMA", "lock", "pens", "sound")) recent = RecentSearches.add(recent, q)
        // the same query again (case, accents, spaces aside) moves to the top instead of repeating
        assertEquals(listOf("sound", "pens", "lock", "ALARMA", "graph"), recent)
        assertEquals(
            listOf("vibracion", "sound"),
            RecentSearches.add(listOf("Vibración", "sound"), "  vibracion  ").let {
                it.map(SettingsSearch::fold)
            },
        )
        assertEquals(recent, RecentSearches.decode(RecentSearches.encode(recent)))
        assertEquals(emptyList<String>(), RecentSearches.decode(""))
        assertEquals(recent, RecentSearches.add(recent, "   "))
    }

    /** The pill opens the full-screen search: empty, the recent searches; one searches again, Clear empties them. */
    @Test
    fun recentSearchesShowWhenTheSearchOpens() {
        val remembered = mutableListOf<String>()
        var cleared = 0
        val opened = mutableListOf<List<SettingsRoute>>()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                SettingsSearchBar(
                    onOpen = { opened += it },
                    onOpenOther = {},
                    recent = RecentSearch(listOf("sound pack"), remember = { remembered += it }, clear = { cleared++ }),
                )
            }
        }
        compose.onNodeWithText("Recent searches").assertDoesNotExist()
        compose.onAllNodesWithText("Search settings").onLast().performClick()
        compose.onNodeWithText("Recent searches").assertIsDisplayed()
        compose.onNodeWithText("Clear").performClick()
        assertEquals(1, cleared)
        compose.onNodeWithText("sound pack").performClick()
        // the recent query is typed: its results show, the recent list goes
        compose.onNodeWithText("Recent searches").assertDoesNotExist()
        compose.onNodeWithText("Sound pack").performClick()
        assertEquals(listOf(listOf(SettingsRoute.Alerts)), opened)
        assertEquals(listOf("sound pack"), remembered)
    }

    /**
     * #181: a result opens its page through the menus' path at its row (SPA's highlight: scrolled into view, flashed),
     * as stock Settings' search does; a result that is a page opens that page at its top.
     */
    @Test
    fun aResultOpensItsPageAtItsRow() {
        var opened by mutableStateOf<List<SettingsRoute>?>(null)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                if (opened == null) {
                    SettingsSearchBar(onOpen = { opened = it }, onOpenOther = {}, initialQuery = "")
                } else {
                    SettingsScaffoldPage("Night alerts", onBack = {}) {
                        SettingsGroup {
                            for (i in 1..30) NavigationRow("Row $i", onClick = {})
                            NavigationRow("Starts", onClick = {})
                        }
                    }
                }
            }
        }
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("night starts")
        compose.onNodeWithText("Starts").performClick()
        assertEquals(listOf(SettingsRoute.Alerts, SettingsRoute.NightAlerts), opened)
        compose.onNodeWithText("Starts").assertIsDisplayed()
        assertEquals("Starts", SettingsHighlight.shown)
        // the start page's rows and the rows that open a page are pages: no row to flash
        assertTrue(SettingsIndex.entries.filter { it.on == SearchTarget.Page(SettingsRoute.Overview) }.all { it.highlight == null })
        assertTrue(SettingsIndex.entries.filter { it.target != it.on }.all { it.highlight == null })
    }

    /** The index's texts read as the pages show them: no format arguments left in (en and es). */
    @Test
    fun entriesHaveNoFormatArguments() = checkTexts()

    @Test
    @Config(qualifiers = "es")
    fun entriesHaveNoFormatArgumentsInSpanish() {
        checkTexts()
        // an accented title found without accents
        assertFalse(SettingsSearch.match("vibracion", index()).isEmpty())
    }

    private fun checkTexts() {
        for (e in SettingsIndex.entries) {
            for (id in listOfNotNull(e.title, e.summary, e.group, e.keywords, e.highlight) + e.trail) {
                val text = context.getString(id)
                assertTrue("${context.resources.getResourceEntryName(id)} is empty", text.isNotBlank())
                assertFalse("${context.resources.getResourceEntryName(id)} has a format argument: $text", "%1$" in text || "%d" in text)
            }
        }
    }
}
