// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * Every state the Garmin row and page say, and which one wins (docs/FEATURES.md "Garmin watch face (Sukrara Aura)",
 * States and exits): the row's one line, each watch's line, and the face's.
 */
class GarminStatusTest {
    private val now = Instant.parse("2026-11-16T10:09:36Z")
    private val ago = { m: Long -> now - Duration.ofMinutes(m) }
    private val base = GarminLinkState(on = true, garminConnect = true, answering = true)
    private val watch = GarminWatch(7, "Descent", connected = true, installed = true)

    private fun of(s: GarminLinkState) = GarminStatus.of(s, now)

    private fun line(
        w: GarminWatch,
        s: GarminLinkState = base.copy(watches = listOf(w)),
    ) = WatchLine.of(w, s, now)

    @Test
    fun theOrder() {
        assertEquals(GarminStatus.Off, of(base.copy(on = false)))
        assertEquals(GarminStatus.NoGarminConnect, of(base.copy(garminConnect = false)))
        assertEquals(GarminStatus.NotAnswering, of(base.copy(answering = false)))
        // Garmin Connect without its Nearby devices permission: said only while nothing is connected
        assertEquals(GarminStatus.NoBluetooth, of(base.copy(bluetooth = false)))
        assertEquals(GarminStatus.NoBluetooth, of(base.copy(bluetooth = false, watches = listOf(watch.copy(connected = false)))))
        assertEquals(GarminStatus.Waiting, of(base.copy(bluetooth = false, watches = listOf(watch))))
        assertEquals(GarminStatus.NoWatch, of(base))
        assertEquals(GarminStatus.NotInstalled, of(base.copy(watches = listOf(watch.copy(installed = false)))))
        assertEquals(GarminStatus.Waiting, of(base.copy(watches = listOf(watch))))
        val sent = watch.copy(delivered = ago(1), reading = ago(1))
        assertEquals(GarminStatus.Sent("Descent", ago(1)), of(base.copy(watches = listOf(sent))))
    }

    @Test
    fun away() {
        val w = watch.copy(connected = false, delivered = ago(30), reading = ago(30))
        assertEquals(GarminStatus.Away("Descent"), of(base.copy(watches = listOf(w))))
        // the watch's line keeps the reading it has, as a clock time
        assertEquals(WatchLine(false, ago(30), null), line(w))
        assertEquals(WatchLine(false, null, null), line(watch.copy(connected = false)))
    }

    @Test
    fun lostMessages() {
        val lost = watch.copy(failed = ago(1), noAnswer = true)
        // the face keeps up by fetching every 5 min
        assertEquals(GarminStatus.Fetching(ago(3)), of(base.copy(watches = listOf(lost), fetched = ago(3))))
        assertEquals(WatchLine.Problem.Slow, line(lost, base.copy(watches = listOf(lost), fetched = ago(3))).problem)
        // nothing fetched lately either
        assertEquals(GarminStatus.Failing("Descent"), of(base.copy(watches = listOf(lost), fetched = ago(30))))
        assertEquals(WatchLine.Problem.NoAnswer, line(lost, base.copy(watches = listOf(lost), fetched = ago(30))).problem)
        assertEquals(WatchLine.Problem.Failed, line(watch.copy(failed = ago(1))).problem)
        // a delivery after the failure wins
        val back = lost.copy(delivered = now, reading = ago(1))
        assertEquals(GarminStatus.Sent("Descent", ago(1)), of(base.copy(watches = listOf(back))))
        assertEquals(WatchLine(true, ago(1), null), line(back))
        // Garmin Connect's service down but the face fetches: not "not answering"
        assertEquals(GarminStatus.Fetching(ago(2)), of(base.copy(answering = false, watches = listOf(lost), fetched = ago(2))))
    }

    @Test
    fun theFaceDidntTakeWhatTheWatchGot() {
        // #244: Garmin Connect delivered the reading of a minute ago, but the face's report since still has one of 6 min
        val w = watch.copy(delivered = ago(1), reading = ago(1))
        val report = LinkReport(now, emptyList(), drawn = ago(6), drawnSince = ago(3))
        val s = base.copy(watches = listOf(w), report = report)
        assertEquals(WatchLine(true, ago(6), WatchLine.Problem.NotTaking), line(w, s))
        // the row says what the face has, not what was delivered
        assertEquals(GarminStatus.Sent("Descent", ago(6)), of(s))
        // a report right after the delivery may not count it yet; a face one reading behind is fine
        assertEquals(WatchLine(true, ago(1), null), line(w, s.copy(report = report.copy(at = ago(1) + Duration.ofSeconds(10)))))
        assertEquals(null, line(w, s.copy(report = report.copy(drawn = ago(2) + Duration.ofSeconds(1)))).problem)
        // two watches with the face: the report doesn't say which one asked
        val other = watch.copy(id = 8, name = "Forerunner")
        assertEquals(null, line(w, s.copy(watches = listOf(w, other))).problem)
        // away: nothing to say
        assertEquals(null, line(w.copy(connected = false), s).problem)
    }

    @Test
    fun stuckMessages() {
        val fetching = { w: GarminWatch -> base.copy(watches = listOf(w), fetched = ago(3)) }
        // Garmin Connect ends its own stalls within minutes: still "loses messages"
        val failing = watch.copy(failed = ago(1), noAnswer = true, failingSince = ago(14))
        assertEquals(WatchLine.Problem.Slow, line(failing, fetching(failing)).problem)
        // nothing through for 15 min (#242): say so and what brings them back, whether or not the face fetches
        val stuck = failing.copy(failingSince = ago(15))
        assertEquals(WatchLine.Problem.Stuck, line(stuck, fetching(stuck)).problem)
        assertEquals(WatchLine.Problem.Stuck, line(stuck).problem)
        // a delivery ends it; away, there's nothing to say about messages
        assertEquals(null, line(stuck.copy(delivered = now, failed = null, failingSince = null)).problem)
        assertEquals(null, line(stuck.copy(connected = false)).problem)
    }

    @Test
    fun aWatchWithUnknownInstallStillCounts() {
        val w = watch.copy(installed = null, delivered = ago(2), reading = ago(2))
        assertEquals(GarminStatus.Sent("Descent", ago(2)), of(base.copy(watches = listOf(w))))
    }

    @Test
    fun theFacesReportCountsOnlyWhileOneWatchHasTheFace() {
        val report = LinkReport(ago(1), emptyList(), drawn = ago(1), drawnSince = ago(4))
        val w = watch.copy(delivered = ago(6), reading = ago(6))
        assertEquals(ago(1), line(w, base.copy(watches = listOf(w), report = report)).reading)
        // two watches with the face: the fetch doesn't say which one asked
        val other = watch.copy(id = 8, name = "Forerunner")
        assertEquals(ago(6), line(w, base.copy(watches = listOf(w, other), report = report)).reading)
        // a watch without the face says so, without a reading
        val noFace = watch.copy(installed = false)
        assertEquals(WatchLine(true, null, WatchLine.Problem.NoFace), line(noFace, base.copy(watches = listOf(noFace), report = report)))
    }

    @Test
    fun eachSukraraAppHasItsOwnRow() {
        val links =
            mapOf(
                GarminApp.Aura.id to AppLink(installed = false),
                GarminApp.Aura.beta to AppLink(installed = false),
                GarminApp.App.id to AppLink(installed = true, delivered = ago(1)),
                GarminApp.App.beta to AppLink(installed = false),
                GarminApp.Field.id to AppLink(installed = false),
                GarminApp.Field.beta to AppLink(installed = false),
            )
        val w = GarminWatch.of(7, "Descent", true, links)
        // the watch line counts any Sukrara app
        assertEquals(true, w.installed)
        assertEquals(ago(1), w.delivered)
        val s = base.copy(watches = listOf(w), fetchedBy = mapOf(WatchProfile.App to ago(2)))
        assertEquals(AppLine.NotInstalled, AppLine.of(GarminApp.Aura, s, now))
        assertEquals(AppLine.InUse(ago(2)), AppLine.of(GarminApp.App, s, now))
        assertEquals(AppLine.NotInstalled, AppLine.of(GarminApp.Field, s, now))
        assertEquals(AppLine.Idle, AppLine.of(GarminApp.App, s.copy(fetchedBy = emptyMap()), now))
        // the field's beta alone is the field
        val beta = GarminWatch.of(7, "Descent", true, links + (GarminApp.Field.beta to AppLink(installed = true)))
        assertEquals(true, beta.has(GarminApp.Field))
        assertEquals(AppLine.Idle, AppLine.of(GarminApp.Field, base.copy(watches = listOf(beta)), now))
        // no app gets messages for a while: the watch is stuck
        val stuck =
            GarminWatch.of(
                7,
                "Descent",
                true,
                mapOf(
                    GarminApp.Aura.id to AppLink(installed = true, failed = ago(1), failingSince = ago(20)),
                    GarminApp.App.id to AppLink(installed = true, failed = ago(1), failingSince = ago(16)),
                ),
            )
        assertTrue(stuck.stuck(now))
        assertEquals(WatchLine.Problem.Stuck, WatchLine.of(stuck, base.copy(watches = listOf(stuck)), now).problem)
    }

    @Test
    fun theFace() {
        val w = listOf(watch)
        assertEquals(AppLine.Unknown, AppLine.of(GarminApp.Aura, base, now))
        assertEquals(AppLine.NotInstalled, AppLine.of(GarminApp.Aura, base.copy(watches = listOf(watch.copy(installed = false))), now))
        assertEquals(
            AppLine.InUse(ago(3)),
            AppLine.of(
                GarminApp.Aura,
                base.copy(
                    watches = w,
                    fetched = ago(3),
                    fetchedBy =
                        mapOf(WatchProfile.Face to ago(3)),
                ),
                now,
            ),
        )
        assertEquals(
            AppLine.Idle,
            AppLine.of(
                GarminApp.Aura,
                base.copy(
                    watches = w,
                    fetched = ago(30),
                    fetchedBy =
                        mapOf(WatchProfile.Face to ago(30)),
                ),
                now,
            ),
        )
        assertEquals(AppLine.Unknown, AppLine.of(GarminApp.Aura, base.copy(watches = listOf(watch.copy(installed = null))), now))
        assertEquals(AppLine.PortBusy, AppLine.of(GarminApp.Aura, base.copy(watches = w, portBusy = true), now))
    }

    @Test
    fun eachWatchHasItsOwnRows() {
        fun links(app: AppLink) = mapOf(GarminApp.App.id to app, GarminApp.Aura.id to AppLink(installed = true, delivered = ago(4)))
        val descent = GarminWatch.of(7, "Descent", true, links(AppLink(installed = true, delivered = ago(1))))
        val venu = GarminWatch.of(8, "Venu 3", true, links(AppLink(installed = false)) + (GarminApp.App.beta to AppLink(installed = false)))
        val s = base.copy(watches = listOf(descent, venu), fetchedBy = mapOf(WatchProfile.App to ago(2), WatchProfile.Face to ago(3)))
        // the watch app only on the Descent: its fetch is the Descent's; none lately: what reached it
        assertEquals(AppLine.InUse(ago(2)), AppLine.on(GarminApp.App, descent, s, now))
        assertEquals(AppLine.Got(ago(1)), AppLine.on(GarminApp.App, descent, s.copy(fetchedBy = emptyMap()), now))
        // its fetch says which watch asked (w)
        assertEquals(
            AppLine.InUse(ago(5)),
            AppLine.on(
                GarminApp.App,
                descent,
                s.copy(
                    fetchedBy = emptyMap(),
                    appFetchedOn =
                        mapOf(7L to ago(5)),
                ),
                now,
            ),
        )
        assertEquals(AppLine.NotInstalled, AppLine.on(GarminApp.App, venu, s, now))
        // the face on both: its fetch can't tell them apart, each says what reached it
        assertEquals(AppLine.Got(ago(4)), AppLine.on(GarminApp.Aura, venu, s, now))
        // one watch: its fetch is that watch's
        val one = base.copy(watches = listOf(descent), fetchedBy = mapOf(WatchProfile.Face to ago(3)))
        assertEquals(AppLine.InUse(ago(3)), AppLine.on(GarminApp.Aura, descent, one, now))
        assertEquals(AppLine.Unknown, AppLine.on(GarminApp.Field, descent, one, now))
        assertEquals(AppLine.PortBusy, AppLine.on(GarminApp.App, descent, one.copy(portBusy = true), now))
    }

    @Test
    fun aReportIsJudgedAgainstTheDeliveryBeforeIt() {
        // pushes every minute, reports every 5: the newest delivery is usually after the report, the one before counts
        val face =
            AppLink(
                installed = true,
                delivered = ago(0),
                reading = ago(0),
                deliveries = (6 downTo 0).map { Delivery(ago(it.toLong()), ago(it.toLong())) },
            )
        val w = GarminWatch.of(7, "Descent", true, mapOf(GarminApp.Aura.id to face))
        // the report of 1 min ago still has the reading of 8 min: the delivery of 2 min ago (before it) carried a newer one
        val report = LinkReport(ago(1), emptyList(), drawn = ago(8), drawnSince = ago(3))
        val s = base.copy(watches = listOf(w), report = report)
        assertEquals(WatchLine(true, ago(8), WatchLine.Problem.NotTaking), line(w, s))
        assertEquals(GarminStatus.Sent("Descent", ago(8)), of(s))
        // the face has what was delivered before its report: fine
        assertEquals(null, line(w, s.copy(report = report.copy(drawn = ago(2)))).problem)
    }

    @Test
    fun anAppOfAnotherVersionNamesTheAppToUpdate() {
        // THE VERSION RULE: the face's fetch says it reads version 4, this phone builds 7: the face needs updating
        val runs = listOf(LinkRun("p", 1, 1, 1), LinkRun("f", 2, 2, 1))
        val w = watch.copy(delivered = ago(1), reading = ago(1))
        val face = LinkReport(now, runs, drawn = null, drawnSince = null, version = 4)
        val older = base.copy(watches = listOf(w), report = face, reports = mapOf(WatchProfile.Face to face))
        assertEquals(UpdateSide.Watch, older.report!!.update)
        assertEquals(WatchLine.Problem.Outdated, line(w, older).problem)
        assertEquals(GarminStatus.Outdated("Descent", GarminApp.Aura, UpdateSide.Watch), of(older))
        assertTrue(of(older).isProblem())
        // a face that reads version 8: this phone's Sukrara is the one to update
        val newer = older.copy(report = face.copy(version = 8), reports = mapOf(WatchProfile.Face to face.copy(version = 8)))
        assertEquals(WatchLine.Problem.PhoneOutdated, line(w, newer).problem)
        assertEquals(GarminStatus.Outdated("Descent", GarminApp.Aura, UpdateSide.Phone), of(newer))
        // the same version: nothing to update
        val same = face.copy(version = WatchPayload.VERSION)
        assertTrue(of(older.copy(report = same, reports = mapOf(WatchProfile.Face to same))) !is GarminStatus.Outdated)
        // the same rule for the app and the field (their own reports)
        val app = GarminWatch.of(7, "Descent", true, mapOf(GarminApp.App.id to AppLink(installed = true, delivered = ago(1))))
        val r = LinkReport(now, runs, drawn = null, drawnSince = null, version = 8)
        assertEquals(
            AppLine.Outdated(UpdateSide.Phone),
            AppLine.on(GarminApp.App, app, base.copy(watches = listOf(app), reports = mapOf(WatchProfile.App to r)), now),
        )
        assertEquals(AppLine.Got(ago(1)), AppLine.on(GarminApp.App, app, base.copy(watches = listOf(app)), now))
    }
}
