// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.ImportTally
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** Import history › Health Connect's states: each says what is, and has its way out (docs/57). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class HealthConnectImportPageTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-20T12:00:00Z")
    private val dexcom = HcApp("com.dexcom.g7", HcKind.Sensor, 8640, now - Duration.ofDays(30), now)
    private val found =
        HcLook.Found(
            listOf(
                HcAppRow(dexcom, "Dexcom G7", on = true),
                HcAppRow(dexcom.copy(app = "com.abbott.lingo.wellness", kind = HcKind.Clipped), "Lingo", on = false),
                HcAppRow(HcApp("com.example.meter", HcKind.Other, 0, null, null), null, on = false),
            ),
        )
    private var ui by mutableStateOf(HcImportUi(wearer = true, access = HcAccess.Ask))
    private var unit by mutableStateOf(GlucoseUnit.MGDL)
    private val calls = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                CompositionLocalProvider(LocalGlucoseUnit provides unit) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        HealthConnectImportContent(
                            ui,
                            HcImportActions(
                                allow = { calls += "allow" },
                                allowPast = { calls += "past" },
                                openHealthConnect = { calls += "open" },
                                turn = { app, on -> calls += "${app.app} $on" },
                                lookAgain = { calls += "again" },
                                start = { on, shown -> calls += "import ${on.map { it.app }} of ${shown.size}" },
                                delete = { calls += "delete" },
                                stop = { calls += "stop" },
                                dismiss = { calls += "ok" },
                            ),
                        )
                    }
                }
            }
        }

    private fun says(
        text: String,
        there: Boolean = true,
    ) {
        compose.waitForIdle()
        val n = compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("\"$text\": $n", (n > 0) == there)
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo()

    /** A question's button: nothing to scroll there. */
    private fun answer(text: String) = compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

    @Test
    fun everyPermissionHasItsWayOut() {
        show()
        button("Allow reading glucose").performClick()
        ui = ui.copy(access = HcAccess.Refused, asked = true)
        says("Health Connect doesn't let Sukrara read glucose")
        button("Health Connect").performClick()
        ui = HcImportUi(wearer = true, access = HcAccess.Recent, look = found)
        button("Allow past data").performClick()
        ui = ui.copy(askedPast = true)
        says("now only the last 30 days can come in")
        button("Health Connect").performClick()
        ui = HcImportUi(wearer = true, access = HcAccess.Unavailable)
        says("Needs Health Connect")
        ui = HcImportUi(wearer = false, access = HcAccess.All, look = found)
        says("Dexcom G7", there = false)
        says("nothing to import here")
        assertEquals(listOf("allow", "open", "past", "open"), calls)
    }

    @Test
    fun theAppsAreChosenAndTheRestSayWhyNot() {
        ui = HcImportUi(wearer = true, access = HcAccess.All, look = found)
        show()
        says("8,640 readings since")
        says("An app that isn't on this phone any more")
        says("fingersticks don't come in")
        says("Lingo saves only 55 to 200 mg/dL")
        says("Turn on only apps with your own glucose")
        unit = GlucoseUnit.MMOL
        says("Lingo saves only 3.1 to 11.1 mmol/L")
        button("Import").assertIsEnabled().performClick()
        ui = ui.copy(look = HcLook.Found(found.apps.map { it.copy(on = false) }))
        button("Import").assertIsNotEnabled()
        ui = ui.copy(look = HcLook.Found(emptyList()))
        says("No app has saved glucose here")
        says("Turn on only apps", there = false)
        compose.onAllNodes(hasText("Import") and hasClickAction()).assertCountEquals(0)
        ui = ui.copy(look = HcLook.Failed)
        button("Try again").performClick()
        assertEquals(listOf("import [com.dexcom.g7] of 1", "again"), calls)
    }

    @Test
    fun theImportHasItsCardHereToo() {
        ui =
            HcImportUi(
                wearer = true,
                access = HcAccess.All,
                look = found,
                state = ImportState.Running(ImportSource.HealthConnect, 10, 8640, ImportTally(readings = 10), reached = now),
            )
        show()
        says("Importing from Health Connect")
        says("treatments", there = false)
        button("Import").assertIsNotEnabled()
        button("Stop").performClick()
        ui =
            ui.copy(
                state =
                    ImportState.Done(
                        ImportSource.HealthConnect,
                        ImportTally(readings = 14_400, spare = 28_800, tooNew = 2, later = true),
                        now,
                    ),
            )
        says("Imported from Health Connect")
        says("Added 14,400 readings")
        says("28,800 left out: Sukrara keeps one reading every 3 minutes")
        says("already here", there = false)
        says("2 newer ones left for later")
        // nothing fills by itself: nothing is promised
        ui = ui.copy(state = ImportState.Done(ImportSource.HealthConnect, ImportTally(readings = 10, tooNew = 2), now))
        says("left for later", there = false)
        says("2 from the last 15 minutes or later left out")
        button("OK").performClick()
        // another way's import only greys this page
        ui = ui.copy(state = ImportState.Running(ImportSource.Tidepool, 1, 0, ImportTally()))
        says("Importing from Tidepool", there = false)
        says("Wait for the import to end")
        assertEquals(listOf("stop", "ok"), calls)
    }

    @Test
    fun aSensorsFirstReadingsAreTooFewNotFingersticks() {
        val few = HcApp("com.dexcom.g7", HcKind.Few, 6, now - Duration.ofHours(4), now)
        ui = HcImportUi(wearer = true, access = HcAccess.All, look = HcLook.Found(listOf(HcAppRow(few, "Dexcom G7", on = false))))
        show()
        says("6 readings since")
        says("Too few readings yet")
        says("fingersticks", there = false)
        // on from before: it can still be turned off
        ui = ui.copy(look = HcLook.Found(listOf(HcAppRow(few, "Dexcom G7", on = true))))
        says("Too few readings yet", there = false)
        button("Dexcom G7").performClick()
        assertEquals(listOf("com.dexcom.g7 false"), calls)
    }

    @Test
    fun whatCameInCanBeDeletedWhateverIsAllowedNow() {
        ui = HcImportUi(wearer = true, access = HcAccess.Ask)
        show()
        says("Nothing here came from Health Connect")
        ui = ui.copy(here = StoredSpan(8640, now - Duration.ofDays(30), now))
        says("8,640 readings, from Nov 20, 2026 to Dec 20, 2026")
        button("Delete what came from Health Connect").performClick()
        says("The rest of your history stays")
        says("Your followers' devices keep the readings they already have")
        answer("Cancel")
        assertEquals(emptyList<String>(), calls)
        button("Delete what came from Health Connect").performClick()
        answer("Delete")
        ui = ui.copy(deletion = HistoryImporter.Deletion.Running)
        says("Deleting…")
        ui = ui.copy(deletion = HistoryImporter.Deletion.Failed)
        says("Not everything was deleted. Try again.")
        assertEquals(listOf("delete"), calls)
    }

    @Test
    fun anImportThatDidntFinishSaysSo() {
        ui = HcImportUi(wearer = true, access = HcAccess.All, look = found, unfinished = true)
        show()
        says("The last import didn't finish")
        ui = ui.copy(unfinished = false)
        says("The last import didn't finish", there = false)
    }

    @Test
    fun theGooglePlayVersionSaysWhatItCantRead() {
        ui = HcImportUi(wearer = true, access = HcAccess.Ask, otherApps = false)
        show()
        says("The Google Play version of Sukrara can't read other apps yet")
        button("Allow Sukrara in Health Connect").performClick()
        val own = HcApp(HealthConnectHistory.OWN, HcKind.Own, 43_200, now - Duration.ofDays(30), now)
        ui = ui.copy(access = HcAccess.Own, look = HcLook.Found(listOf(HcAppRow(own, "Sukrara", on = true))))
        says("43,200 readings Sukrara saved here since")
        says("LO and HI ones aren't there")
        // a phone handed on may hold another person's: said for Sukrara's own too
        says("Turn on only apps with your own glucose")
        says("can't read other apps yet")
        button("Import").assertIsEnabled()
        assertEquals(listOf("allow"), calls)
    }
}
