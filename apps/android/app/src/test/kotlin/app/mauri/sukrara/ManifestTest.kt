// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The merged manifest's security and reliability rules (all modules' components together). */
class ManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val root: Element =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(System.getProperty("sukrara.mergedManifest") ?: error("sukrara.mergedManifest not set")))
            .documentElement
    private val components =
        listOf("activity", "activity-alias", "service", "receiver", "provider")
            .flatMap { tag -> root.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } } }

    private fun Element.attr(name: String) = getAttributeNS(android, name)

    private fun named(cls: String) = components.single { it.attr("name") == cls }

    /** Exported without a permission on purpose; each must say why in its manifest. */
    private val editions =
        Json
            .parseToJsonElement(File("../../../contracts/apps/android/editions.json").readText())
            .jsonObject

    private fun included(key: String, feature: String = "launcher") =
        editions
            .getValue(
                feature,
            ).jsonObject
            .getValue(key)
            .jsonPrimitive.boolean

    private val openOnPurpose =
        setOf(
            "app.mauri.sukrara.MainActivity", // launcher, invite links and a CSV opened with Sukrara (OpenedFile)
            "app.mauri.sukrara.monitor.AlertSoundProvider", // System UI reads the channel sounds
            // LSPosed hands the app its service here (advisory: it only picks the root page's hint)
            "io.github.libxposed.service.XposedProvider",
            "androidx.compose.ui.tooling.PreviewActivity", // ui-tooling, debugImplementation only (Studio previews)
            "androidx.activity.ComponentActivity", // ui-test-manifest, debugImplementation only (:feature:home Compose tests)
            // home-screen widgets: any launcher sends their broadcasts and opens their settings
            "app.mauri.sukrara.widgets.ValueWidgetReceiver",
            "app.mauri.sukrara.widgets.GraphWidgetReceiver",
            "app.mauri.sukrara.widgets.CombinedWidgetReceiver",
            "app.mauri.sukrara.widgets.WidgetConfigActivity",
            // the widgets' size probe: the launcher loads its images (a nonce in progress only, no data; WidgetProbe)
            "app.mauri.sukrara.widgets.ProbeProvider",
            // the covers with the glucose for the car's card (#366): Android Auto opens them from its own process; it serves no
            // other caller, and nothing while no car is connected (CarCoverProviderTest)
            "app.mauri.sukrara.car.CarCoverProvider",
            // the lock-screen widget: the system's widget broadcasts (System UI's module hosts it; exported as in the PoC,
            // where it was checked on the phone); they only redraw it
            "app.mauri.sukrara.widgets.LockWidgetReceiver",
            // AAPS's pump broadcast: AAPS sends it by package and holds no permission to ask; taken only while AAPS is
            // installed, its typed pump extras range-checked, it only draws the pump (docs/54 I3)
            "app.mauri.sukrara.integrations.aaps.AapsReceiver",
            // what a Pebble sends: the Pebble app holds no permission to ask; off until the person turns Pebble on, and every call
            // is taken only from that app by its certificate, a stranger gets no answer (PebbleLinkTest, docs/68 "The door")
            "app.mauri.sukrara.integrations.pebble.PebbleListener",
            // Help and feedback (#312): a picture shared to Sukrara, and App info's link (HelpActivity takes nothing else
            // from another app)
            "app.mauri.sukrara.help.SharePicture",
            "app.mauri.sukrara.help.AppInfoSettings",
        )

    @Test
    fun `every exported component needs a permission unless it is on the list`() {
        val open = components.filter { it.attr("exported") == "true" && it.attr("permission").isEmpty() }.map { it.attr("name") }
        val auto = if (included("github")) setOf("app.mauri.sukrara.auto.GlucoseCarService") else emptySet()
        assertEquals(openOnPurpose + auto, open.toSet())
    }

    /** A debug build is a development build (About says so); only a release build at the release commit says release. */
    @Test
    fun `the debug build says it is a development build`() {
        val meta = root.getElementsByTagName("meta-data").let { list -> (0 until list.length).map { list.item(it) as Element } }
        assertEquals("development", meta.single { it.attr("name") == "app.mauri.sukrara.build" }.attr("value"))
    }

    @Test
    fun `only Sukrara's own intents open the new-sensor flow`() {
        assertEquals("false", named("app.mauri.sukrara.SensorSetupActivity").attr("exported"))
        val actions = root.getElementsByTagName("action").let { list -> (0 until list.length).map { list.item(it) as Element } }
        assertTrue(
            "no intent filter declares the new-sensor action",
            actions.none { it.attr("name") == app.mauri.sukrara.core.model.NavTargets.ACTION_SENSOR_SETUP },
        )
    }

    /**
     * What whoever holds the locked phone can reach (#2, #368): an alarm's page, its lengths and the quick treatment dialog,
     * each a page of its own that no other app opens. Never the app: everything in it would be one tap away.
     */
    @Test
    fun `only the pages made for it show over the lock screen`() {
        val over = components.filter { it.attr("showWhenLocked") == "true" }
        assertEquals(
            setOf(
                "app.mauri.sukrara.AlarmActivity",
                "app.mauri.sukrara.MuteAlertActivity",
                "app.mauri.sukrara.feature.treatments.QuickTreatmentActivity",
            ),
            over.map { it.attr("name") }.toSet(),
        )
        for (page in over) {
            assertEquals("${page.attr("name")} is private", "false", page.attr("exported"))
            assertEquals("${page.attr("name")} has no task of the app's", "", page.attr("taskAffinity"))
        }
        // the notifications name it (AlarmIntentsTest): a filter could only keep an intent from finding it
        val alarm = named(app.mauri.sukrara.core.model.NavTargets.ALARM_ACTIVITY)
        assertEquals(emptyList<String>(), alarm.childElements("intent-filter").map { it.tagName })
    }

    /**
     * Opening a CSV with Sukrara (#299): MainActivity is offered only for another app's content: URI of a CSV type, never
     * for every unknown file (octet-stream), text or spreadsheet, and no web page can open it (no BROWSABLE).
     */
    @Test
    fun `only CSV files open with Sukrara`() {
        val filters = named("app.mauri.sukrara.MainActivity").getElementsByTagName("intent-filter")
        val typed =
            (0 until filters.length)
                .map { filters.item(it) as Element }
                .filter { f -> f.childElements("data").any { it.attr("mimeType").isNotEmpty() } }
        val filter = typed.single()
        assertEquals(listOf("android.intent.action.VIEW"), filter.childElements("action").map { it.attr("name") })
        assertEquals(listOf("android.intent.category.DEFAULT"), filter.childElements("category").map { it.attr("name") })
        val data = filter.childElements("data")
        assertEquals(listOf("content"), data.map { it.attr("scheme") }.filter { it.isNotEmpty() })
        assertEquals(
            app.mauri.sukrara.integrations.history.OpenedFile.TYPES,
            data.map { it.attr("mimeType") }.filter { it.isNotEmpty() }.toSet(),
        )
        assertTrue(data.none { d -> listOf("host", "path", "pathPrefix", "pathPattern").any { d.attr(it).isNotEmpty() } })
    }

    private fun Element.childElements(tag: String) =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    /**
     * What must open when Sukrara can't (#312) runs in its own process, the files it hands over included: opening one must
     * never start the broken app. Nothing else of Sukrara runs there, and no other app opens the pages themselves.
     */
    @Test
    fun `the help pages and their files have a process of their own, and nothing else is in it`() {
        val help = setOf("app.mauri.sukrara.help.HelpActivity", "app.mauri.sukrara.feature.settings.help.ReportFilesProvider")
        assertEquals(help, components.filter { it.attr("process") == ":help" }.map { it.attr("name") }.toSet())
        for (name in help) assertEquals("$name is private", "false", named(name).attr("exported"))
        assertEquals(setOf("", ":help"), components.map { it.attr("process") }.toSet())
    }

    @Test
    fun `only System UI can say hello to the root status bar`() {
        val hello = named("app.mauri.sukrara.monitor.systemui.HookHelloReceiver")
        assertEquals("android.permission.STATUS_BAR_SERVICE", hello.attr("permission"))
    }

    @Test
    fun `the sound provider only serves files and file provider stays private`() {
        val sounds = named("app.mauri.sukrara.monitor.AlertSoundProvider")
        assertEquals("false", sounds.attr("grantUriPermissions"))
        assertEquals("false", named("androidx.core.content.FileProvider").attr("exported"))
    }

    @Test
    fun `monitoring and alert components are enabled so a reboot or update reaches them`() {
        listOf(
            "MonitoringService",
            "BootReceiver",
            "AlertCheckReceiver",
            "AlertActionReceiver",
            "HealthCheckReceiver",
            "SourceReadReceiver",
        ).forEach {
            assertFalse("$it is disabled", named("app.mauri.sukrara.monitor.$it").attr("enabled") == "false")
        }
    }

    /**
     * Before the first unlock after a restart only these run (docs/30-direct-boot.md, #160): the locked boot, the sound
     * provider and the wearer's monitoring (service, its alarms and the alert buttons), all on device-protected storage
     * only. Any other component there (an activity, a widget, sharing) would start code that expects the unlocked
     * storage.
     */
    @Test
    fun `only the locked boot, the sounds and the monitoring run before the first unlock`() {
        val aware = components.filter { it.attr("directBootAware") == "true" }.map { it.attr("name") }.toSet()
        assertEquals(
            setOf(
                "app.mauri.sukrara.monitor.lockedboot.LockedBootReceiver",
                "app.mauri.sukrara.monitor.AlertSoundProvider",
                "app.mauri.sukrara.monitor.MonitoringService",
                "app.mauri.sukrara.monitor.HealthCheckReceiver",
                "app.mauri.sukrara.monitor.AlertCheckReceiver",
                "app.mauri.sukrara.monitor.AlertActionReceiver",
                "app.mauri.sukrara.monitor.SourceReadReceiver",
                // Room's own, bound only with multi-instance invalidation (Sukrara doesn't enable it): never runs
                "androidx.room.MultiInstanceInvalidationService",
            ),
            aware,
        )
        val receiver = named("app.mauri.sukrara.monitor.lockedboot.LockedBootReceiver")
        assertEquals("false", receiver.attr("exported"))
        val actions = receiver.getElementsByTagName("action").let { l -> (0 until l.length).map { (l.item(it) as Element).attr("name") } }
        assertEquals(setOf("android.intent.action.LOCKED_BOOT_COMPLETED", "android.intent.action.BOOT_COMPLETED"), actions.toSet())
    }

    @Test
    fun `no backup and no device transfer`() {
        val app = root.getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.attr("allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.attr("dataExtractionRules"))
    }

    private fun elements(tag: String) =
        root
            .getElementsByTagName(
                tag,
            ).let { list -> (0 until list.length).map { list.item(it) as Element } }

    private val allowJson by lazy { Json.parseToJsonElement(File("../../../tools/check/allow.json").readText()).jsonObject }

    /** tools/check/allow.json's `permissions` / `queries` keys: the one list of what the app may declare, with why. */
    private fun allowed(key: String): Set<String> =
        allowJson
            .getValue(key)
            .jsonObject.keys
            .toSortedSet()

    /** #36: only what the shipped features use; a library or module that adds one fails here until the list says why. */
    @Test
    fun `the permissions are exactly allow-json's`() {
        assertEquals(allowed("permissions"), elements("uses-permission").map { it.attr("name") }.toSortedSet())
        // Bluetooth finds the sensor and phones nearby, never the person's location
        val scan = elements("uses-permission").single { it.attr("name") == "android.permission.BLUETOOTH_SCAN" }
        assertEquals("neverForLocation", scan.attr("usesPermissionFlags"))
    }

    /**
     * The Google Play build's merged manifest (play flavor, app/src/play). The owner's decision of 2026-11-11 (#142): it
     * keeps `USE_EXACT_ALARM` (Play's exact-alarm declaration) and the root features; only the updater is left out
     * (#188: `:update` is a full-flavor dependency; verify-apk.sh --play checks the code too).
     */
    private val play: Element by lazy {
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(System.getProperty("sukrara.playManifest") ?: error("sukrara.playManifest not set")))
            .documentElement
    }

    private fun Element.names(tag: String) =
        getElementsByTagName(tag).let { l ->
            (0 until l.length).map {
                (l.item(it) as Element).attr("name")
            }
        }

    @Test
    fun `the Play build's permissions are allow-json's with play_permissions applied`() {
        val change = allowJson.getValue("play_permissions").jsonObject
        val remove = change.getValue("remove").jsonObject.keys
        val add = change.getValue("add").jsonObject.keys
        val permissions = play.names("uses-permission").toSortedSet()
        assertEquals((allowed("permissions") - remove + add).toSortedSet(), permissions)
        // the alert check's alarms ring on time from install: no SCHEDULE_EXACT_ALARM the person must grant first
        assertTrue("android.permission.USE_EXACT_ALARM" in permissions)
        assertFalse("android.permission.SCHEDULE_EXACT_ALARM" in permissions)
    }

    @Test
    fun `the Play build has the root features, the LSPosed module and the System UI hello`() {
        val components = listOf("service", "provider", "receiver").flatMap { play.names(it) }
        val wanted =
            listOf(
                "io.github.libxposed.service.XposedProvider",
                "app.mauri.sukrara.monitor.systemui.HookHelloReceiver",
                // the rest of the app: the monitor, the alert sounds
                "app.mauri.sukrara.monitor.MonitoringService",
                "app.mauri.sukrara.monitor.AlertSoundProvider",
            )
        for (c in wanted) assertTrue("$c missing from the Play build", c in components)
        assertTrue(play.names("permission").any { it.endsWith(".permission.SYSTEMUI_STATE") })
    }

    /** The GitHub version's updater (#188): its receiver, never exported, and the permission to install. */
    private val updater = setOf("app.mauri.sukrara.update.UpdateReceiver")

    @Test
    fun `the Play build has the same components as the GitHub build but the updater`() {
        val tags = listOf("activity", "activity-alias", "service", "receiver", "provider")
        // the debug-only components are in both debug manifests alike, so the sets compare whole
        val auto =
            setOf(
                "app.mauri.sukrara.auto.GlucoseCarService",
                "androidx.car.app.CarAppMetadataHolderService",
                "androidx.car.app.CarAppPermissionActivity",
                "androidx.car.app.notification.CarAppNotificationBroadcastReceiver",
                "androidx.car.app.connection.provider",
            )
        val fullOnly = if (included("github")) auto else emptySet()
        val playOnly = if (included("play")) auto else emptySet()
        val expected = tags.flatMap { root.names(it) }.toSet() - updater - fullOnly + playOnly
        assertEquals(expected, tags.flatMap { play.names(it) }.toSet())
        assertTrue(play.names("receiver").none { it.startsWith("app.mauri.sukrara.update.") })
    }

    /** Play's policy forbids an app updating itself: no install permission and no updater in the Play build. */
    @Test
    fun `only the GitHub build may install its update`() {
        for (p in listOf("android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION")) {
            assertTrue(p, p in elements("uses-permission").map { it.attr("name") })
            assertFalse(p, p in play.names("uses-permission"))
        }
        val receiver = named("app.mauri.sukrara.update.UpdateReceiver")
        assertEquals("false", receiver.attr("exported"))
        val actions = receiver.getElementsByTagName("action").let { l -> (0 until l.length).map { (l.item(it) as Element).attr("name") } }
        assertEquals(listOf("android.intent.action.MY_PACKAGE_REPLACED"), actions)
    }

    /** Only the device status category. Never pose as a navigation, weather or media app. */
    @Test
    fun `launcher follows editions and there is one notification listener`() {
        for ((build, manifest) in mapOf("github" to root, "play" to play)) {
            fun names(tag: String) = manifest.names(tag)
            val included = included(build)
            assertEquals(build, included, "com.google.android.gms.car.application" in names("meta-data"))
            assertEquals(build, included, "app.mauri.sukrara.auto.GlucoseCarService" in names("service"))
            val expected = if (included) listOf("androidx.car.app.category.IOT") else emptyList()
            assertEquals(build, expected, names("category").filter { it.startsWith("androidx.car.app.") })
            val surface = included(build, "fullArea")
            assertFalse(build, surface && (build == "play" || !included))
            val permissions = if (surface) setOf("androidx.car.app.ACCESS_SURFACE", "androidx.car.app.NAVIGATION_TEMPLATES") else emptySet()
            assertEquals(build, permissions, names("uses-permission").filter { it.startsWith("androidx.car.app") }.toSet())
            val services = manifest.getElementsByTagName("service").let { l -> (0 until l.length).map { l.item(it) as Element } }
            val listening = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
            assertEquals(
                build,
                listOf("app.mauri.sukrara.integrations.minimed.MiniMedListener"),
                services.filter { it.attr("permission") == listening }.map { it.attr("name") },
            )
            val served = services.flatMap { it.childElements("intent-filter") }.flatMap { it.childElements("action") }
            assertTrue(build, served.none { it.attr("name") == "android.media.browse.MediaBrowserService" })
        }
    }

    @Test
    fun `the queries are exactly allow-json's`() {
        val queries =
            elements("queries").flatMap { q ->
                (0 until q.childNodes.length).mapNotNull { q.childNodes.item(it) as? Element }.map { e ->
                    when (e.tagName) {
                        "provider" -> {
                            "provider:" + e.attr("authorities")
                        }

                        "package" -> {
                            "package:" + e.attr("name")
                        }

                        "intent" -> {
                            "intent:" +
                                (0 until e.childNodes.length)
                                    .mapNotNull { e.childNodes.item(it) as? Element }
                                    .filter { it.tagName == "action" }
                                    .joinToString(",") { it.attr("name") }
                        }

                        else -> {
                            e.tagName
                        }
                    }
                }
            }
        // the debug source set's own queries (the MINIMED command's stand-in, tools/minimed-fake) never reach a release
        val debugOnly =
            DocumentBuilderFactory
                .newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(File("src/debug/AndroidManifest.xml"))
                .getElementsByTagName("package")
                .let { l -> (0 until l.length).map { "package:" + (l.item(it) as Element).attr("name") } }
                .toSet()
        assertTrue(debugOnly.none { it in allowed("queries") })
        val removed = if (included("github")) emptySet() else setOf("provider:androidx.car.app.connection")
        assertEquals(allowed("queries") - removed, (queries - debugOnly).toSortedSet())
    }

    // The release merged manifest isn't built in `check` (it needs the release key); no main-source manifest naming the
    // receiver is the same guarantee, and tools/release/verify-apk.sh checks the release APK itself.
    @Test
    fun `the debug receiver exists only in the debug source set, behind DUMP`() {
        assertEquals("android.permission.DUMP", named("app.mauri.sukrara.debug.DebugReceiver").attr("permission"))
        val modules = File("..").canonicalFile
        val mainManifests =
            modules
                .walk()
                .filter { it.name == "AndroidManifest.xml" && "/build/" !in it.path && "/src/debug/" !in it.path }
                .filter { "DebugReceiver" in it.readText() }
                .toList()
        assertEquals(emptyList<File>(), mainManifests)
    }
}
