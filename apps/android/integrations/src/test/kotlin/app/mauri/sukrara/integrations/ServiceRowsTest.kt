// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.packageIconTag
import app.mauri.sukrara.designsystem.icons.serviceIconTag
import app.mauri.sukrara.designsystem.rows.ROW_ICON_TAG
import app.mauri.sukrara.designsystem.rows.ROW_TAG
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.broadcasts.AppProblem
import app.mauri.sukrara.integrations.broadcasts.BcActions
import app.mauri.sukrara.integrations.broadcasts.BcApp
import app.mauri.sukrara.integrations.broadcasts.BcStatus
import app.mauri.sukrara.integrations.broadcasts.BcUi
import app.mauri.sukrara.integrations.broadcasts.BroadcastPayloads
import app.mauri.sukrara.integrations.broadcasts.BroadcastsContent
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSourceActions
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSourceRows
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareView
import app.mauri.sukrara.integrations.history.ImportActions
import app.mauri.sukrara.integrations.history.ImportContent
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.ImportUi
import app.mauri.sukrara.integrations.history.TandemRegion
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceActions
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSourceRows
import app.mauri.sukrara.integrations.librelinkup.LluSourceView
import app.mauri.sukrara.integrations.localserver.ServerReader
import app.mauri.sukrara.integrations.localserver.XdripContent
import app.mauri.sukrara.integrations.localserver.XdripState
import app.mauri.sukrara.integrations.localserver.XdripUi
import app.mauri.sukrara.integrations.upload.UploadStatus
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * #181 ("in settings we had app icons in some items, bring all of them back"): every Share with apps row that stands
 * for another app or service shows that app's own icon, as the PoC's did (its AppIconsTest.serviceRowsHaveTheirIcon):
 * LibreView, Tidepool, the Nightscout upload and API, the xDrip+ server, Health Connect, each app that reads the xDrip+
 * server (Garmin Connect), each app that gets glucose broadcasts, and the accounts history comes back from. The other
 * rows of those groups keep a symbol, so the titles line up. Review images: build/outputs/roborazzi/icons-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ServiceRowsTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-10-27T14:00:00Z")

    private fun show(content: @Composable () -> Unit) =
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) {
                    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer).verticalScroll(rememberScrollState())) {
                        content()
                    }
                }
            }
        }

    /** The row titled [title] carries the icon tagged [tag]. */
    private fun assertRowIcon(
        title: String,
        tag: String,
    ) {
        val icons =
            compose
                .onAllNodes(
                    hasTestTag(tag) and hasAnyAncestor(hasTestTag(ROW_TAG) and hasAnyDescendant(hasText(title))),
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()
        assertTrue("$title has no $tag", icons.isNotEmpty())
    }

    /** The row titled [title] carries an icon of some kind (a symbol: SPA's 24 dp icon). */
    private fun assertRowSymbol(title: String) = assertRowIcon(title, ROW_ICON_TAG)

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/icons-$name.png")
    }

    @Test
    fun shareWithAppsRowsShowTheirApps() {
        show {
            AppsContent(
                AppsUi(
                    wearer = true,
                    xdrip = XdripState.Listening(null),
                    readers = listOf(ServerReader("com.garmin.android.apps.connectmobile", "Garmin Connect")),
                    nightscout = UploadStatus.Off,
                ),
                now,
                AppsActions(),
            )
        }
        assertRowIcon("LibreView", serviceIconTag(Service.LibreView))
        assertRowIcon("Tidepool", serviceIconTag(Service.Tidepool))
        assertRowIcon("Nightscout upload", serviceIconTag(Service.Nightscout))
        assertRowIcon("xDrip+ server", serviceIconTag(Service.Xdrip))
        assertRowIcon("Garmin", serviceIconTag(Service.Garmin))
        assertRowIcon("Health Connect", serviceIconTag(Service.HealthConnect))
        assertRowIcon("Nightscout API on this phone", serviceIconTag(Service.Nightscout))
        assertRowSymbol("Send glucose to apps")
        capture("apps")
    }

    /** Settings › Import and export's data files (docs/35 §7: out of Share with apps): Import history (wearer), Export data. */
    @Test
    fun dataFileRowsShowTheirSymbols() {
        show {
            DataFileRowsContent(
                AppsUi(
                    wearer = true,
                    xdrip = XdripState.Off,
                    readers = emptyList(),
                    nightscout = UploadStatus.Off,
                ),
                {
                },
                {},
            )
        }
        for (t in listOf("Import history", "Export data")) assertRowSymbol(t)
    }

    @Test
    fun broadcastAppsShowTheirIcons() {
        show {
            BroadcastsContent(
                BcUi(
                    true,
                    listOf(
                        BcApp("app.aaps", "AAPS", setOf(BroadcastPayloads.XDRIP), allowed = true),
                        BcApp(
                            "com.example.changed",
                            "Changed app",
                            setOf(BroadcastPayloads.LIBRE),
                            allowed = false,
                            problem = AppProblem.SignerChanged,
                        ),
                        BcApp("com.example.old", "Old app", emptySet(), allowed = true, problem = AppProblem.NotInstalled),
                    ),
                    BcStatus(null, null),
                ),
                now,
                BcActions(),
            )
        }
        assertRowIcon("AAPS", packageIconTag("app.aaps"))
        assertRowIcon("Changed app", packageIconTag("com.example.changed"))
        assertRowIcon("Old app", packageIconTag("com.example.old"))
        assertRowSymbol("Remove Changed app")
        capture("broadcasts")
    }

    @Test
    fun aFollowersAllowedAppsShowTheirIcons() {
        show {
            BroadcastsContent(
                BcUi(false, listOf(BcApp("app.aaps", "AAPS", setOf(BroadcastPayloads.XDRIP), allowed = true)), BcStatus(null, null)),
                now,
                BcActions(),
            )
        }
        assertRowIcon("Remove AAPS", packageIconTag("app.aaps"))
    }

    /** The xDrip+ server page lists the apps that read it by their own icons (a list, not switches). */
    @Test
    fun xdripReadersShowTheirIcons() {
        show {
            XdripContent(
                XdripUi(true, XdripState.Listening(null), listOf(ServerReader("com.garmin.android.apps.connectmobile", "Garmin Connect"))),
                now,
                {},
            )
        }
        assertRowIcon("Garmin Connect", packageIconTag("com.garmin.android.apps.connectmobile"))
    }

    @Test
    fun importAccountsShowTheirIcons() {
        show { ImportContent(ImportUi(true, ImportState.Idle, tidepoolSignedIn = false, tandem = TandemRegion.of("ES")), ImportActions()) }
        assertRowIcon("Tidepool", serviceIconTag(Service.Tidepool))
        assertRowIcon("LibreView", serviceIconTag(Service.LibreView))
        // CareLink's own (CareLink Connect's when installed), not MiniMed Mobile's
        assertRowIcon("CareLink", serviceIconTag(Service.CareLink))
        assertRowIcon("Tandem Source", serviceIconTag(Service.TandemSource))
        capture("import")
    }

    /** Dexcom Share has no app of its own: its account is the Dexcom app's. */
    @Test
    fun dexcomShareAccountShowsTheDexcomIcon() {
        show {
            DexcomShareSourceRows(
                DexcomShareView(name = "ana.example", signedIn = true),
                Person.Yours,
                now,
                DexcomShareSourceActions(),
            )
        }
        assertRowIcon("Account", serviceIconTag(Service.Dexcom))
    }

    /** The words send the person to the other phone: back here, they ask at once instead of waiting 5 minutes. */
    @Test
    fun dexcomShareWithNothingNewCanBeAskedAgain() {
        var asked = 0
        show {
            DexcomShareSourceRows(
                DexcomShareView(
                    name = "ana.example",
                    signedIn = true,
                    health = OnlineHealth.NoNewReadings,
                    newest = now.minusSeconds(2400),
                ),
                Person.Yours,
                now,
                DexcomShareSourceActions(retry = { asked++ }),
            )
        }
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, asked)
    }

    /** The LibreLinkUp source's account is LibreLinkUp's: its own app icon, not LibreView's (the clinic's site). */
    @Test
    fun libreLinkUpAccountShowsItsIcon() {
        show {
            LibreLinkUpSourceRows(
                LluSourceView(signedIn = true, email = "alex@example.com"),
                Person.Yours,
                now,
                LibreLinkUpSourceActions(),
            )
        }
        assertRowIcon("Account", serviceIconTag(Service.LibreLinkUp))
    }
}
