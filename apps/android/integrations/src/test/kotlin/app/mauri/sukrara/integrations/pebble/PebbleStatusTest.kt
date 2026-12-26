// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.integrations.garmin.UpdateSide
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The Pebble page's state: the first thing that stands in the way, which app is meant, and which builds have the page. */
class PebbleStatusTest {
    private val now = Instant.parse("2026-12-26T14:35:00Z")
    private val gravel = PebblePhoneApp.Gravel
    private val pebble = PebblePhoneApp.Pebble

    private fun watch(
        open: String? = PebbleApp.Hills.id,
        delivered: Instant? = now,
        last: PebbleSent? = PebbleSent.Taken,
    ) = PebbleWatch(PebbleDevice("w", "Pebble Time 2", "emery", open), delivered = delivered, last = last)

    private val works =
        PebbleUi(
            PebbleLinkState(
                PebbleSettings(on = true),
                mapOf(gravel to PebbleTrust.Known),
                answering = true,
                watches = listOf(watch()),
                heard = mapOf(PebbleApp.Hills.id to PebblePlan.VERSION),
            ),
            readers = emptySet(),
        )

    private fun PebbleUi.with(change: PebbleLinkState.() -> PebbleLinkState) = PebbleStatus.of(copy(link = link.change()))

    @Test
    fun theFirstThingInTheWayIsSaid() {
        assertEquals(PebbleStatus.Works("Pebble Time 2", now), PebbleStatus.of(works))
        assertEquals(PebbleStatus.NotOpened, works.with { copy(heard = emptyMap()) })
        assertEquals(
            PebbleStatus.Outdated("Pebble Time 2", UpdateSide.Phone),
            works.with { copy(heard = mapOf("a" to PebblePlan.VERSION + 1)) },
        )
        assertEquals(
            PebbleStatus.Outdated("Pebble Time 2", UpdateSide.Watch),
            works.with { copy(heard = mapOf("a" to PebblePlan.VERSION - 1)) },
        )
        assertEquals(PebbleStatus.NoWatch(gravel), works.with { copy(watches = emptyList()) })
        assertEquals(PebbleStatus.NotAnswering(gravel), works.with { copy(answering = false, watches = emptyList()) })
        assertEquals(PebbleStatus.Looking, works.with { copy(answering = null, watches = emptyList()) })
        assertEquals(PebbleStatus.Off, works.with { copy(settings = PebbleSettings()) })
        assertEquals(PebbleStatus.NoApp, works.with { copy(phoneApps = emptyMap()) })
        assertEquals(PebbleStatus.Foreign(gravel), works.with { copy(phoneApps = mapOf(gravel to PebbleTrust.Foreign)) })
    }

    /** Refused before it was ever heard: the watch app that asked is the one whose page opens in the Pebble app. */
    @Test
    fun aWatchThatIsNotAllowedSaysWhichAppOfOurs() {
        val refused = watch(PebbleApp.App.test, delivered = null, last = PebbleSent.NotAllowed)
        assertEquals(
            PebbleStatus.NotAllowed(gravel, PebbleApp.App.test),
            works.with { copy(watches = listOf(refused), notAllowed = true, heard = emptyMap()) },
        )
    }

    @Test
    fun twoPebbleAppsAreAskedAboutOnce() {
        val two = mapOf(pebble to PebbleTrust.Known, gravel to PebbleTrust.Known)
        assertEquals(PebbleStatus.Choose, works.with { copy(phoneApps = two) })
        assertEquals(
            PebbleStatus.Works("Pebble Time 2", now),
            works.with { copy(phoneApps = two, settings = settings.copy(phoneApp = gravel.key)) },
        )
        assertEquals(listOf(pebble, gravel), works.copy(link = works.link.copy(phoneApps = two)).usable)
        // one of them is Pebble's own, not confirmed yet: there is nothing to choose
        assertEquals(PebbleStatus.Works("Pebble Time 2", now), works.with { copy(phoneApps = two + (pebble to PebbleTrust.Unchecked)) })
    }

    /** With Pebble's own app only the plugin works: the row says it, not a problem the person could solve. */
    @Test
    fun pebblesOwnAppIsNoProblemOfThePersons() {
        val own = PebbleUi(PebbleLinkState(PebbleSettings(on = true), mapOf(pebble to PebbleTrust.Unchecked)))
        assertTrue(own.unchecked)
        assertEquals(pebble, own.here)
        assertEquals(PebbleStatus.Unchecked, PebbleStatus.of(own))
        assertFalse(PebbleStatus.of(own).isProblem())
        assertEquals(PebbleStatus.OtherFaces(now), PebbleStatus.of(own.copy(plugin = PebblePluginState(connected = true, read = now))))
        assertNull(PebbleUi(PebbleLinkState(phoneApps = mapOf(gravel to PebbleTrust.Foreign))).here)
    }

    /** *Notification access* is only spoken of where an alert should come as a notification. */
    @Test
    fun notificationAccessMattersOnlyForAnAlert() {
        assertTrue(works.deaf)
        assertFalse("not looked yet", works.copy(readers = null).deaf)
        assertFalse(works.copy(readers = setOf(gravel)).deaf)
        assertFalse(works.copy(link = works.link.copy(heard = emptyMap())).deaf)
        assertFalse(works.copy(link = works.link.copy(settings = works.link.settings.copy(alerts = false))).deaf)
        val own = PebbleUi(PebbleLinkState(phoneApps = mapOf(pebble to PebbleTrust.Unchecked)), readers = emptySet())
        assertFalse(own.deaf)
        assertTrue(own.copy(separateAlerts = true).deaf)
        assertFalse(own.copy(separateAlerts = true, readers = setOf(pebble)).deaf)
    }

    /** The page comes to everybody the day the registry has each app's listing, and not before. */
    @Test
    fun onlyATestBuildHasThePageUntilTheStoreHasTheApps() {
        val apps = Json.parseToJsonElement(Contracts.file("watchface/payload/pebble.json").readText()).jsonObject["apps"]!!.jsonArray
        assertEquals("PebbleOffer.OUT follows pebble.json", apps.all { it.jsonObject["store"] !is JsonNull }, PebbleOffer.OUT)
        assertTrue(PebbleOffer.on(AppBuild.Development()))
        assertEquals(PebbleOffer.OUT, PebbleOffer.on(AppBuild.Release))
    }
}
