// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.source

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.startS
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.BleScanner
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.ble.GattConnection
import app.mauri.sukrara.sensor.ble.GattConnector
import app.mauri.sukrara.sensor.ble.GattEvent
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.ScanHit
import app.mauri.sukrara.sensor.ble.SensorScanner
import app.mauri.sukrara.sensor.brand.Advert
import app.mauri.sukrara.sensor.brand.ScanSpec
import app.mauri.sukrara.sensor.dexcom.Dexcom
import app.mauri.sukrara.sensor.juggluco.JugglucoSource
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.libre3.Libre3Security
import app.mauri.sukrara.sensor.pairing.Pairing
import app.mauri.sukrara.sensor.pairing.PairingLoad
import app.mauri.sukrara.sensor.pairing.PairingStore
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Executors

class SourceManagerTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val start = Instant.parse("2026-10-20T08:00:00Z")
    private val pairing =
        Pairing("3MH0001", "AA:BB:CC:DD:EE:FF", start.epochSecond, 0, 21_600, 60, pin = ByteArray(4), kAuth = ByteArray(149))

    private class FakeConnector : GattConnector {
        override var isBluetoothOn = true
        val opened = ArrayList<Int>()
        val closed = ArrayList<Int>()
        val addresses = ArrayList<String>()
        var onEvent: (GattEvent) -> Unit = {}

        override fun connect(address: String, generation: Int, onEvent: (GattEvent) -> Unit): GattConnection {
            opened += generation
            addresses += address
            this.onEvent = onEvent
            return object : GattConnection {
                override val isBonded = true

                override fun enableIndications(characteristic: UUID) = true

                override fun discoverServices() = true

                override fun enableNotifications(characteristic: UUID) = true

                override fun write(characteristic: UUID, value: ByteArray) = true

                override fun close() {
                    closed += generation
                }
            }
        }
    }

    private class FakeScanner : BleScanner {
        override var isBluetoothOn = true
        var onHit: (ScanHit) -> Unit = {}
        var scans = 0

        override fun start(filters: List<ScanSpec>, onHit: (ScanHit) -> Unit, onFailed: (Int) -> Unit): Boolean {
            scans++
            this.onHit = onHit
            return true
        }

        override fun stop() = Unit
    }

    private object NoSecurity : Libre3Security {
        override fun begin(kAuth: ByteArray?, securityVersion: Int) = 0L

        override fun setPatchCertificate(ctx: Long, cert140: ByteArray) = false

        override fun createEphemeralPublicKey(ctx: Long): ByteArray? = null

        override fun deriveAuthorizationRoot(ctx: Long, patchEphemeral65: ByteArray) = false

        override fun exportSavedAuthorization(ctx: Long): ByteArray? = null

        override fun encryptChallengeReply(ctx: Long, nonce7: ByteArray, plain36: ByteArray): ByteArray? = null

        override fun decryptChallengeResponse(ctx: Long, nonce7: ByteArray, cipher60: ByteArray): ByteArray? = null

        override fun free(ctx: Long) = Unit

        override fun ccmDecrypt(key16: ByteArray, nonce13: ByteArray, cipherAndTag: ByteArray): ByteArray? = null

        override fun ccmEncrypt(key16: ByteArray, nonce13: ByteArray, plain: ByteArray): ByteArray? = null
    }

    private inner class Rig(test: TestScope, security: Libre3Security? = NoSecurity) {
        /** The phone refuses to save a secret while true (full, its Keystore busy). */
        var refuses = false
        val secure = InMemorySecureStore()
        val store =
            PairingStore(
                object : SecureStore by secure {
                    override suspend fun write(
                        name: String,
                        secret: ByteArray,
                    ) = if (refuses) throw IOException("ENOSPC") else secure.write(name, secret)
                },
            )
        val connector = FakeConnector()
        val scanner = FakeScanner()
        val kind = MutableStateFlow(SensorSourceKind.Direct)
        val clock = FakeClock(start.plus(Duration.ofDays(2)))

        /** By how much the phone's clock was changed ([setClock]). */
        private var changed = Duration.ZERO

        /** The phone's clock is changed: its monotonic one goes on. */
        fun setClock(by: Duration) {
            clock.advance(by)
            changed += by
        }

        private val dispatcher = StandardTestDispatcher(test.testScheduler)
        val manager =
            SourceManager(
                kind,
                store,
                security,
                connector,
                scanner,
                juggluco = { JugglucoSource(OkHttpClient(), "http://127.0.0.1:1") { clock.zone } },
                clock = clock,
                dispatcher = dispatcher,
                io = dispatcher,
                log = { SentLog.line(it) },
                elapsed = { (clock.now() - changed).toEpochMilli() },
            )
    }

    /**
     * #357: the phone's clock set back or forward an hour: the next value is the live one, timed now, the sensor keeps its age,
     * and a link that goes silent then is restarted on time, not an hour later.
     */
    @Test
    fun aClockChangeHoldsNeitherTheNextValueNorTheWatchdogBack() {
        for (by in listOf(Duration.ofHours(-1), Duration.ofHours(1))) {
            runTest {
                val r = Rig(this)
                r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = 1L))
                val received = ArrayList<Reading>()
                backgroundScope.launch { r.manager.readings.collect { received += it } }
                r.manager.start()
                try {
                    runCurrent()
                    r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMWORN", bonded = true), null))
                    runCurrent()
                    g7Message(r, EGV_97)

                    r.setClock(by)
                    r.clock.advance(Duration.ofMinutes(5))
                    val now = r.clock.now().epochSecond
                    // the same sensor 5 min later: 300 s more, its next sequence
                    val next = EGV_97.copyOf()
                    val age = 2005 + 300
                    next[2] = age.toByte()
                    next[3] = (age shr 8).toByte()
                    next[6] = (next[6] + 1).toByte()
                    g7Message(r, next)
                    assertEquals("$by", now - 5, received.last().t.epochSecond)
                    assertEquals("$by", SourceStatus.Live(received.last().t), r.manager.status.value)
                    assertEquals("$by", now - age, (r.store.load() as PairingLoad.Ok).pairing.startEpoch)

                    r.setClock(by.negated())
                    val opened = r.connector.opened.size
                    r.clock.advance(Duration.ofMillis(SourceManager.WATCHDOG_MS - 60_000))
                    advanceTimeBy(61_000)
                    assertEquals("$by: not yet", opened, r.connector.opened.size)
                    r.clock.advance(Duration.ofMinutes(2))
                    advanceTimeBy(61_000)
                    assertTrue("$by: restarted", r.connector.opened.size > opened)
                } finally {
                    r.manager.stop() // its loops would keep a failed test running for ever
                    runCurrent()
                }
            }
        }
    }

    /**
     * A scanned family end to end (Dexcom G7 read along with the Dexcom app): scan → the bonded sensor → its address
     * saved → connected → the Dexcom app's session → one live value with the sensor's start. The same value again after
     * a restart is history, never a second live value.
     */
    @Test
    fun aScannedSensorIsFoundConnectedAndReadOnce() =
        runTest {
            val r = Rig(this)
            val g7 = Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = 1L)
            r.store.save(g7)
            val received = ArrayList<Reading>()
            backgroundScope.launch { r.manager.readings.collect { received += it } }
            r.manager.start()
            runCurrent()
            assertEquals(LinkStatus.Scanning, (r.manager.detail.value as SensorStatus.Direct).link)
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCM4A", bonded = false), null)) // not this phone's
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:02", "DXCM4B", bonded = true), null))
            runCurrent()
            assertEquals(listOf("aa:bb:cc:dd:ee:02"), r.connector.addresses)
            assertEquals("AA:BB:CC:DD:EE:02", (r.store.load() as PairingLoad.Ok).pairing.address)
            val now = r.clock.now().epochSecond

            fun g7Session() {
                r.connector.onEvent(GattEvent.ConnectionChanged(r.connector.opened.last(), true, 0))
                runCurrent()
                r.connector.onEvent(
                    GattEvent.ServicesDiscovered(
                        r.connector.opened.last(),
                        0,
                        setOf(Dexcom.AUTHENTICATION, Dexcom.CONTROL, Dexcom.BACKFILL),
                    ),
                )
                runCurrent()
                r.connector.onEvent(GattEvent.OperationDone(r.connector.opened.last(), Dexcom.AUTHENTICATION, 0))
                r.connector.onEvent(GattEvent.Notification(r.connector.opened.last(), Dexcom.AUTHENTICATION, byteArrayOf(5, 1, 1)))
                runCurrent()
                r.connector.onEvent(GattEvent.OperationDone(r.connector.opened.last(), Dexcom.CONTROL, 0))
                r.connector.onEvent(GattEvent.OperationDone(r.connector.opened.last(), Dexcom.BACKFILL, 0))
                r.connector.onEvent(GattEvent.Notification(r.connector.opened.last(), Dexcom.CONTROL, EGV_97))
                runCurrent()
            }
            g7Session()
            assertEquals(listOf(97), received.map { it.mgdl })
            assertEquals(SourceId.DexcomG7, received.single().source)
            assertEquals(now - 5, received.single().t.epochSecond) // measured 5 s before it was sent
            assertTrue(r.manager.status.value is SourceStatus.Live)
            assertEquals(
                now - 2005,
                r.manager.sensorInfo.value
                    ?.startEpoch,
            )
            assertEquals(now - 2005, (r.store.load() as PairingLoad.Ok).pairing.startEpoch)
            assertEquals(
                "DXCM4B",
                r.manager.sensorInfo.value
                    ?.serial,
            )

            r.manager.retry() // a restart: the next driver connects straight to the saved address, no scan
            runCurrent()
            assertEquals(1, r.scanner.scans)
            assertEquals("AA:BB:CC:DD:EE:02", r.connector.addresses.last())
            g7Session()
            assertEquals(2, received.size) // delivered again, but as history
            assertEquals(received[0].t, received[1].t)
            r.manager.stop()
            runCurrent()
        }

    /** The last connection's G7 session up to one EGV message ([egv]): connected, the Dexcom app's session, the value. */
    private fun TestScope.g7Message(
        r: Rig,
        egv: ByteArray,
    ) {
        val gen = r.connector.opened.last()
        r.connector.onEvent(GattEvent.ConnectionChanged(gen, true, 0))
        runCurrent()
        r.connector.onEvent(GattEvent.ServicesDiscovered(gen, 0, setOf(Dexcom.AUTHENTICATION, Dexcom.CONTROL, Dexcom.BACKFILL)))
        runCurrent()
        r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.AUTHENTICATION, 0))
        r.connector.onEvent(GattEvent.Notification(gen, Dexcom.AUTHENTICATION, byteArrayOf(5, 1, 1)))
        runCurrent()
        r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.CONTROL, 0))
        r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.BACKFILL, 0))
        r.connector.onEvent(GattEvent.Notification(gen, Dexcom.CONTROL, egv))
        runCurrent()
    }

    /**
     * #133: a G7 whose session started two days before a pairing made now (pulled early, still bonded) is asked about,
     * never adopted on its own: *Look for another sensor* skips it and scans on; *Use it* makes its start the pairing's,
     * and the next connection reads it.
     */
    @Test
    fun aG7StartedLongBeforeThePairingIsAskedAbout() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = r.clock.now().toEpochMilli()))
            val received = ArrayList<Reading>()
            backgroundScope.launch { r.manager.readings.collect { received += it } }
            r.manager.start()
            runCurrent()
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMPREV", bonded = true), null))
            runCurrent()
            g7Message(r, EGV_2D)
            val start = r.clock.now().epochSecond - 172_800
            assertEquals(LinkStatus.ConfirmSensor(start), (r.manager.detail.value as SensorStatus.Direct).link)
            assertTrue(received.isEmpty())

            r.manager.lookForAnother()
            runCurrent()
            assertEquals(listOf("AA:BB:CC:DD:EE:01"), (r.store.load() as PairingLoad.Ok).pairing.skipAddresses)
            assertEquals(2, r.scanner.scans) // scanning again, without it

            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:02", "DXCMWORN", bonded = true), null))
            runCurrent()
            g7Message(r, EGV_2D)
            assertEquals(LinkStatus.ConfirmSensor(start), (r.manager.detail.value as SensorStatus.Direct).link)
            r.manager.useFoundSensor(start)
            runCurrent()
            assertEquals(start, (r.store.load() as PairingLoad.Ok).pairing.startEpoch)
            g7Message(r, EGV_2D)
            assertEquals(listOf(97), received.map { it.mgdl })
            r.manager.stop()
            runCurrent()
        }

    /** The LibreView upload needs it; the warm-up's start doesn't (a Libre 3's is its own). */
    @Test
    fun aLibre3SaysWhenItWasScannedAndAfterItSaidItsStartToo() =
        runTest {
            val r = Rig(this)
            val scanned = r.clock.now().minusSeconds(600)
            val scan = pairing.copy(pairedAt = scanned.toEpochMilli())
            r.store.save(scan)
            r.manager.start()
            runCurrent()
            assertEquals(
                scanned.epochSecond,
                r.manager.sensorInfo.value
                    ?.scannedEpoch,
            )
            assertEquals(scanned.epochSecond, scan.infoFrom(start.epochSecond + 60).scannedEpoch)
            assertEquals("not known by the version before", 0L, pairing.info?.scannedEpoch)
            r.manager.stop()
            runCurrent()
        }

    /**
     * A new G7 put on while the last one still sends, and paired later (#343): the last one's newest reading, newer than the
     * new one's start, isn't the new one's, so it warms up.
     */
    @Test
    fun theLastSensorsReadingsNeverCountForANewPairing() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = 1L))
            r.manager.start()
            runCurrent()
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMLAST", bonded = true), null))
            runCurrent()
            g7Message(r, EGV_97)
            assertTrue(r.manager.sensor.value is SensorState.Active)

            // 5 min later the new one is paired; it began 20 min ago
            r.clock.advance(Duration.ofMinutes(5))
            val pairedAt = r.clock.now()
            val start = pairedAt.epochSecond - 20 * 60
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = pairedAt.toEpochMilli()).copy(startEpoch = start))
            r.manager.paired()
            runCurrent()
            val warming = r.manager.sensor.value as SensorState.WarmingUp
            assertEquals(Instant.ofEpochSecond(start + 30 * 60), warming.readyAt)
            assertEquals("the stored readings up to its pairing are the last one's", pairedAt, warming.from)
            r.manager.stop()
            runCurrent()
        }

    /**
     * A G7 paired first and put on later (#343): it warms up for 30 min, less than the default, so its real start is said too.
     * Else the last one's reading from just before it would end the warm-up.
     */
    @Test
    fun aSensorPutOnAfterItsPairingWarmsUpFromItsStart() =
        runTest {
            val r = Rig(this)
            val start = r.clock.now().epochSecond - 5 * 60
            val pairedAtMs = (start - 10 * 60) * 1000
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = pairedAtMs).copy(startEpoch = start))
            r.manager.start()
            runCurrent()
            val warming = r.manager.sensor.value as SensorState.WarmingUp
            // before the checks: a source left running never lets a failed test end
            r.manager.stop()
            runCurrent()
            assertEquals(Instant.ofEpochSecond(start), warming.from)
            assertEquals("the card and the alerts count from it", start, warming.startS(start + 30 * 60))
        }

    /**
     * An old G7 still bonded (past its 10 days: ended or in its grace period) found first: it is never adopted, its
     * address is kept out of every later scan, and the scan goes on to the new sensor.
     */
    @Test
    fun anOldBondedG7IsSkippedAndTheScanGoesOn() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = 1L))
            r.manager.start()
            runCurrent()
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMOLD", bonded = true), null))
            runCurrent()
            assertEquals(listOf("aa:bb:cc:dd:ee:01"), r.connector.addresses)
            val gen = r.connector.opened.last()
            r.connector.onEvent(GattEvent.ConnectionChanged(gen, true, 0))
            runCurrent()
            r.connector.onEvent(GattEvent.ServicesDiscovered(gen, 0, setOf(Dexcom.AUTHENTICATION, Dexcom.CONTROL, Dexcom.BACKFILL)))
            runCurrent()
            r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.AUTHENTICATION, 0))
            r.connector.onEvent(GattEvent.Notification(gen, Dexcom.AUTHENTICATION, byteArrayOf(5, 1, 1)))
            runCurrent()
            r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.CONTROL, 0))
            r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.BACKFILL, 0))
            r.connector.onEvent(GattEvent.Notification(gen, Dexcom.CONTROL, EGV_OLD))
            runCurrent()
            val saved = (r.store.load() as PairingLoad.Ok).pairing
            assertEquals(listOf("AA:BB:CC:DD:EE:01"), saved.skipAddresses)
            assertEquals("", saved.address)
            assertTrue(!saved.ended)
            assertEquals(2, r.scanner.scans) // scanning again
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMOLD", bonded = true), null))
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:02", "DXCMNEW", bonded = true), null))
            runCurrent()
            assertEquals("aa:bb:cc:dd:ee:02", r.connector.addresses.last())
            assertEquals(2, r.connector.addresses.size)
            r.manager.stop()
            runCurrent()
        }

    /**
     * A stranger's G6 found first (it advertises the same "Dexcom" + 2 characters) refuses the id: it is skipped and the
     * scan runs once more; with no other transmitter nearby the pairing then fails for good (the person checks the id).
     */
    @Test
    fun aStrangersTransmitterIsSkippedOnceThenThePairingFails() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG6, "8GABCD", pairedAtMs = 1L))
            r.manager.start()
            runCurrent()
            r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DexcomCD"), null))
            runCurrent()
            val gen = r.connector.opened.last()
            r.connector.onEvent(GattEvent.ConnectionChanged(gen, true, 0))
            runCurrent()
            r.connector.onEvent(GattEvent.ServicesDiscovered(gen, 0, setOf(Dexcom.AUTHENTICATION, Dexcom.CONTROL, Dexcom.BACKFILL)))
            runCurrent()
            r.connector.onEvent(GattEvent.OperationDone(gen, Dexcom.AUTHENTICATION, 0))
            r.connector.onEvent(GattEvent.Notification(gen, Dexcom.AUTHENTICATION, byteArrayOf(0x03) + ByteArray(16)))
            runCurrent()
            val skipped = (r.store.load() as PairingLoad.Ok).pairing
            assertEquals(listOf("AA:BB:CC:DD:EE:01"), skipped.strangers)
            assertEquals(null, skipped.failed)
            assertEquals(2, r.scanner.scans) // the one more scan
            advanceTimeBy(SensorScanner.WINDOW_MS + 1)
            runCurrent()
            assertEquals(LinkStatus.Failed(FailReason.WrongId), (r.manager.detail.value as SensorStatus.Direct).link)
            assertEquals(SensorState.ActionNeeded(SensorAction.PairAgain), r.manager.sensor.value)
            assertEquals(FailReason.WrongId, (r.store.load() as PairingLoad.Ok).pairing.failed)
            r.manager.stop()
            runCurrent()
        }

    /** A new pairing starts without the strangers: a corrected id may be for that very transmitter. */
    @Test
    fun aNewPairingForgetsTheStrangers() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG6, "8GABCD", pairedAtMs = 1L).copy(strangers = listOf("AA:01")))
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG6, "8GABCE", pairedAtMs = 2L))
            assertEquals(emptyList<String>(), (r.store.load() as PairingLoad.Ok).pairing.strangers)
        }

    /** A failure only the person can fix survives a restart: no scan, no connection, no PIN dialog in the background. */
    @Test
    fun aFailedPairingIsNotRetriedAfterARestart() =
        runTest {
            val r = Rig(this)
            r.store.save(Pairing.scanned(SensorProfile.SmartGuide, "", pairedAtMs = 1L).copy(failed = FailReason.BondFailed))
            r.manager.start()
            runCurrent()
            assertEquals(LinkStatus.Failed(FailReason.BondFailed), (r.manager.detail.value as SensorStatus.Direct).link)
            assertEquals(SensorState.ActionNeeded(SensorAction.PairAgain), r.manager.sensor.value)
            assertEquals(0, r.scanner.scans)
            assertTrue(r.connector.opened.isEmpty())
            r.manager.retry()
            runCurrent()
            assertEquals(0, r.scanner.scans)
            // a new pairing (the new-sensor flow) clears it and scans
            r.store.saveScanned(Pairing.scanned(SensorProfile.SmartGuide, "", pairedAtMs = 2L))
            r.manager.retry()
            runCurrent()
            assertEquals(1, r.scanner.scans)
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun noSensorYetIsNotMonitoringAndNeverInventsReadings() =
        runTest {
            val r = Rig(this)
            r.manager.start()
            runCurrent()
            assertEquals(SensorStatus.NoSensor, r.manager.detail.value)
            assertEquals(SensorState.None, r.manager.sensor.value)
            assertEquals(SourceStatus.NotStarted, r.manager.status.value)
            assertTrue(r.connector.opened.isEmpty())
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun aStoppedSourceIsNotRunningNeverNoSensor() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing.copy(ended = true))
            assertEquals("before the first start", SensorStatus.NotRunning, r.manager.detail.value)
            r.manager.start()
            runCurrent()
            assertEquals(SensorStatus.Ended, r.manager.detail.value)
            r.manager.stop()
            runCurrent()
            assertEquals("the pairing is still there", SensorStatus.NotRunning, r.manager.detail.value)
        }

    @Test
    fun aBuildWithoutTheNativeCoreSaysSo() =
        runTest {
            val r = Rig(this, security = null)
            r.store.save(pairing)
            r.manager.start()
            runCurrent()
            assertEquals(SensorState.CoreMissing, r.manager.sensor.value)
            assertTrue(r.connector.opened.isEmpty())
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun anUnreadablePairingAsksForAScan() =
        runTest {
            val r = Rig(this)
            r.secure.write(PairingStore.NAME, "garbage".encodeToByteArray())
            r.manager.start()
            runCurrent()
            assertEquals(SensorState.ActionNeeded(SensorAction.ScanSensor), r.manager.sensor.value)
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun anEndedSensorIsNotConnected() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing.copy(ended = true))
            r.manager.start()
            runCurrent()
            assertEquals(SensorState.Ended, r.manager.sensor.value)
            assertTrue(r.connector.opened.isEmpty())
            r.manager.stop()
            runCurrent()
        }

    /** #343: no reading yet in this run isn't "it ended": the hub has the stored readings and decides that. */
    @Test
    fun aSensorPastItsEndIsNeverSaidToHaveEndedBeforeItsFirstReading() =
        runTest {
            val r = Rig(this)
            val worn = pairing.copy(wearMin = 1440) // a day; it started two days ago
            r.store.save(worn)
            r.manager.start()
            runCurrent()
            val pastEnd = SensorState.PastEnd(Instant.ofEpochSecond(worn.info!!.endEpoch), worn.info!!.serial)
            assertEquals(pastEnd, r.manager.sensor.value)
            r.manager.retry()
            runCurrent()
            assertEquals("the link starts over", pastEnd, r.manager.sensor.value)
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun aRunningSensorConnectsAndTheWatchdogRestartsASilentLink() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing)
            r.manager.start()
            runCurrent()
            assertEquals(listOf(1), r.connector.opened)
            assertEquals(SensorState.Active(Instant.ofEpochSecond(pairing.info!!.endEpoch), pairing.info!!.serial), r.manager.sensor.value)
            advanceTimeBy(SourceManager.WATCHDOG_MS - 120_000)
            r.clock.advance(Duration.ofMillis(SourceManager.WATCHDOG_MS - 120_000))
            assertEquals(listOf(1), r.connector.opened)
            r.clock.advance(Duration.ofMinutes(3))
            advanceTimeBy(3 * 60_000L)
            runCurrent()
            assertEquals(listOf(1), r.connector.closed) // the old connection is closed before the new one opens
            assertEquals(2, r.connector.opened.size)
            r.manager.stop()
            runCurrent()
            assertEquals(r.connector.opened.size, r.connector.closed.size)
        }

    @Test
    fun bluetoothOffAndBackOn() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing)
            r.manager.start()
            runCurrent()
            r.connector.isBluetoothOn = false
            r.manager.onBluetoothOff()
            runCurrent()
            assertEquals(SensorState.BluetoothOff, r.manager.sensor.value)
            assertEquals(listOf(1), r.connector.closed)
            r.connector.isBluetoothOn = true
            r.manager.onBluetoothOn()
            runCurrent()
            assertEquals(2, r.connector.opened.size)
            assertTrue(r.manager.sensor.value is SensorState.Active)
            r.manager.stop()
            runCurrent()
        }

    @Test
    fun switchingToJugglucoClosesTheSensorLinkFirst() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing)
            r.manager.start()
            runCurrent()
            r.kind.value = SensorSourceKind.Juggluco
            runCurrent()
            assertEquals(listOf(1), r.connector.closed)
            assertTrue(r.manager.detail.value is SensorStatus.Juggluco)
            assertTrue((r.manager.detail.value as SensorStatus.Juggluco).status !is JugglucoStatus.Live)
            r.manager.stop()
            runCurrent()
        }

    /**
     * #300: from Sukrara's own reading to Juggluco, the hub attaches this same manager again before the link has closed. It says
     * by then that it doesn't run, so the old sensor isn't taken for the one Juggluco reads.
     */
    @Test
    fun aStopIsSaidBeforeTheLinkHasClosed() =
        runTest {
            val r = Rig(this)
            r.store.save(pairing)
            r.manager.start()
            runCurrent()
            assertEquals(SourceStatus.Connecting, r.manager.status.value)
            r.manager.stop()
            assertEquals("the link is still open", emptyList<Int>(), r.connector.closed)
            assertTrue("and the old sensor still said", r.manager.sensor.value is SensorState.Active)
            assertEquals(SourceStatus.NotStarted, r.manager.status.value)
            runCurrent()
            assertEquals(listOf(1), r.connector.closed)
            assertEquals(SensorState.None, r.manager.sensor.value)
            assertEquals(SourceStatus.NotStarted, r.manager.status.value)
        }

    /** A switch away from Juggluco must not wait for its open live stream (it never ends by itself). Real threads. */
    @Test
    fun switchingAwayFromAnOpenJugglucoStreamIsImmediate(): Unit =
        runBlocking {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

            fun respond(path: String, body: String, holdOpen: Boolean = false) =
                server.createContext(path) { ex ->
                    val out = body.encodeToByteArray()
                    ex.sendResponseHeaders(200, if (holdOpen) 0 else out.size.toLong())
                    ex.responseBody.write(out)
                    ex.responseBody.flush()
                    if (holdOpen) runCatching { Thread.sleep(60_000) }
                    ex.responseBody.close()
                }
            respond("/api/v1/entries.json", "[]")
            respond("/sgv.json", "[]")
            respond("/x/live", "event: glucose\ndata: {\"timestamp\":1760776860,\"glucoseMgDl\":121,\"sensorId\":1}\n\n", holdOpen = true)
            server.executor = Executors.newCachedThreadPool()
            server.start()
            val kind = MutableStateFlow(SensorSourceKind.Juggluco)
            val manager =
                SourceManager(
                    kind,
                    PairingStore(InMemorySecureStore()),
                    NoSecurity,
                    FakeConnector(),
                    FakeScanner(),
                    juggluco = { JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}") { ZoneOffset.UTC } },
                    clock = FakeClock(),
                    dispatcher = Dispatchers.Default.limitedParallelism(1),
                    io = Dispatchers.IO,
                    log = { SentLog.line(it) },
                )
            try {
                manager.start()
                withTimeout(10_000) { manager.status.first { it is SourceStatus.Live } }
                kind.value = SensorSourceKind.Direct
                withTimeout(5_000) { manager.detail.first { it == SensorStatus.NoSensor } }
            } finally {
                manager.stop()
                server.stop(0)
            }
        }

    /**
     * Juggluco's readings go to the LibreView upload with their sensor and life count (docs/41): the newest reading's
     * sensor only (Juggluco answers newest first; a history reaching into the sensor before never replaces it), oldest
     * first, a late collector still gets them; the live value as current.
     */
    @Test
    fun jugglucoReadingsReachTheUploadWithTheirSensorAndLifeCount(): Unit =
        runBlocking {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

            fun respond(path: String, body: String) =
                server.createContext(path) { ex ->
                    val out = body.encodeToByteArray()
                    ex.sendResponseHeaders(200, out.size.toLong())
                    ex.responseBody.use { it.write(out) }
                }
            respond(
                "/api/v1/entries.json",
                """[{"_id":"3MH01GFXNU8#61","date":1760776860000,"sgv":121},{"_id":"3MH01GFXNU8#60","date":1760776800000,"sgv":120},
                    {"_id":"0MH00OLDOLD#20000","date":1760770000000,"sgv":99}]""",
            )
            respond("/sgv.json", "[]")
            respond("/x/live", "event: glucose\ndata: {\"timestamp\":1760776920,\"sensorId\":1,\"recordId\":62,\"glucoseMgDl\":122}\n\n")
            server.start()
            val manager =
                SourceManager(
                    MutableStateFlow(SensorSourceKind.Juggluco),
                    PairingStore(InMemorySecureStore()),
                    NoSecurity,
                    FakeConnector(),
                    FakeScanner(),
                    juggluco = { JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}") { ZoneOffset.UTC } },
                    clock = FakeClock(),
                    dispatcher = Dispatchers.Default.limitedParallelism(1),
                    io = Dispatchers.IO,
                    log = { SentLog.line(it) },
                )
            try {
                manager.start()
                // no serial for the live value without a sensor status: only the history's batch
                val b = withTimeout(10_000) { manager.sensorGlucose.first() }
                assertEquals("3MH01GFXNU8", b.serial)
                assertTrue(b.everyMinute)
                assertEquals(listOf(60, 61), b.history.map { it.lifeCount })
                assertEquals(null, b.current)
            } finally {
                manager.stop()
                server.stop(0)
            }
        }

    /** Android's view of the sensor's link, set by the test. */
    private class FakeProbe : LinkProbe {
        var up: Boolean? = false
        val ups = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var asked = 0

        override fun connected(address: String): Boolean? {
            asked++
            return up
        }

        override fun linkUps(address: String) = ups
    }

    private inner class TwoAppsRig(
        val test: TestScope,
        reader: String? = null,
    ) {
        val probe = FakeProbe()
        val secure = InMemorySecureStore()
        val store = PairingStore(secure)
        val connector = FakeConnector()
        val clock = FakeClock(start.plus(Duration.ofDays(2)))
        val manager =
            SourceManager(
                MutableStateFlow(SensorSourceKind.Direct),
                store,
                NoSecurity,
                connector,
                FakeScanner(),
                juggluco = { JugglucoSource(OkHttpClient(), "http://127.0.0.1:1") { clock.zone } },
                clock = clock,
                dispatcher = StandardTestDispatcher(test.testScheduler),
                io = StandardTestDispatcher(test.testScheduler),
                probe = probe,
                readerApp = { reader },
                log = { SentLog.line(it) },
            )

        /** Time passes on both clocks, in probe-sized steps. */
        fun pass(ms: Long) {
            var left = ms
            while (left > 0) {
                val step = minOf(left, 1_000L)
                clock.advance(Duration.ofMillis(step))
                test.advanceTimeBy(step)
                left -= step
            }
            test.runCurrent()
        }

        /** One session the sensor drops before any reading (services missing: the driver drops it). */
        fun failedSession() {
            val gen = connector.opened.last()
            connector.onEvent(GattEvent.ConnectionChanged(gen, true, 0))
            test.runCurrent()
            connector.onEvent(GattEvent.ServicesDiscovered(gen, 0, emptySet()))
            test.runCurrent()
        }

        val detail get() = manager.detail.value
    }

    /**
     * Two apps on one sensor (the owner's phone, 2026-12-02): two sessions in a row end without a reading → Sukrara
     * closes its connection and probes; Android shows the link up anyway → another app holds it: Sukrara steps back and
     * says so, and stays off until the link has been down 3 minutes, then connects again.
     */
    @Test
    fun twoSessionsWithoutReadingsProbeAndStepBackWhileAnotherAppHoldsTheLink() =
        runTest {
            val r = TwoAppsRig(this)
            try {
                r.store.save(pairing)
                r.manager.start()
                runCurrent()
                assertEquals(listOf(1), r.connector.opened)
                r.failedSession()
                r.pass(1_000) // the backoff
                assertEquals(2, r.connector.opened.size)
                r.failedSession()
                assertEquals(2, r.connector.closed.size) // off the link for the probe
                r.probe.up = true
                r.pass(TwoAppsWatch.POLL_MS)
                assertEquals(SensorStatus.OwnedByAnotherApp(SensorStatus.OwnedByAnotherApp.Cause.Connected), r.detail)
                assertEquals(SensorState.ActionNeeded(SensorAction.TakeOver), r.manager.sensor.value)
                r.pass(10 * 60_000L) // held for long: never connects, the watchdog waits too
                assertEquals(2, r.connector.opened.size)
                r.probe.up = false
                r.pass(TwoAppsWatch.FREE_AFTER_MS - 20_000)
                assertEquals(2, r.connector.opened.size)
                r.pass(30_000)
                assertEquals(3, r.connector.opened.size) // the other app let go: connected again
                assertTrue(r.detail is SensorStatus.Direct)
            } finally {
                r.manager.stop()
                runCurrent()
            }
        }

    /** A probe that sees nothing (radio trouble, the other app on another phone): Sukrara reconnects as before. */
    @Test
    fun aProbeThatSeesNothingReconnectsAndWaitsBeforeTheNextOne() =
        runTest {
            val r = TwoAppsRig(this)
            try {
                r.store.save(pairing)
                r.manager.start()
                runCurrent()
                r.failedSession()
                r.pass(1_000)
                r.failedSession()
                r.probe.up = null // Android says nothing
                r.pass(TwoAppsWatch.PROBE_MS)
                assertEquals(3, r.connector.opened.size)
                assertTrue(r.detail is SensorStatus.Direct)
                // more failed sessions soon after: no new probe within the gap
                r.failedSession()
                r.pass(2_000)
                r.failedSession()
                r.pass(4_000)
                assertEquals(5, r.connector.opened.size)
            } finally {
                r.manager.stop()
                runCurrent()
            }
        }

    /** Monitoring starts while a reader app may run: probe first; *Keep it in Sukrara* connects at once. */
    @Test
    fun aStartProbeFindsTheOtherAppAndKeepItHereConnectsAtOnce() =
        runTest {
            val r = TwoAppsRig(this, reader = "com.freestylelibre3.app.es")
            try {
                r.store.save(pairing)
                r.manager.start()
                runCurrent()
                assertTrue(r.connector.opened.isEmpty())
                r.probe.ups.tryEmit(Unit) // the Libre app's link opens
                r.pass(TwoAppsWatch.POLL_MS)
                assertEquals(SensorStatus.OwnedByAnotherApp(SensorStatus.OwnedByAnotherApp.Cause.Connected), r.detail)
                r.probe.up = true
                r.manager.keepHere()
                runCurrent()
                assertEquals(1, r.connector.opened.size)
            } finally {
                r.manager.stop()
                runCurrent()
            }
        }

    /** A new pairing (the takeover's scan) drops the two-apps state: connected at once. */
    @Test
    fun aNewPairingEndsSteppingBack() =
        runTest {
            val r = TwoAppsRig(this, reader = "tk.glucodata")
            try {
                r.store.save(pairing)
                r.manager.start()
                runCurrent()
                r.probe.up = true
                r.pass(TwoAppsWatch.POLL_MS)
                assertTrue(r.detail is SensorStatus.OwnedByAnotherApp)
                r.manager.paired()
                runCurrent()
                assertEquals(1, r.connector.opened.size)
            } finally {
                r.manager.stop()
                runCurrent()
            }
        }

    @Test
    fun everyProblemHasItsAction() {
        assertEquals(SensorAction.TakeOver, SensorStatus.OwnedByAnotherApp(SensorStatus.OwnedByAnotherApp.Cause.Refused).action)
        assertEquals(SensorAction.GrantBluetooth, SensorStatus.BluetoothPermissionMissing.action)
    }

    private companion object {
        /** LoopKit G7SensorKit's test EGV: sensor time 2005 s, sequence 9, age 5 s, 97 mg/dL, state ok. */
        val EGV_97 = "4e00d507000009000001050061000601ffff0e".hexToByteArray()

        /** The same message from a sensor 900 000 s (10.4 days) into its session: an old one. */
        val EGV_OLD = "4e00a0bb0d0009000001050061000601ffff0e".hexToByteArray()

        /** The same message 172 800 s (2 days) into its session: within its wear, started long before a pairing made now. */
        val EGV_2D = "4e0000a3020009000001050061000601ffff0e".hexToByteArray()
    }

    /** #315: a step of the sensor's work that fails (its pairing can't be saved) starts the source over, by itself. */
    @Test
    fun aFailedStepStartsTheSourceOver() =
        runTest {
            val r = Rig(this)
            r.store.saveScanned(Pairing.scanned(SensorProfile.DexcomG7, "", pairedAtMs = r.clock.now().toEpochMilli()))
            r.manager.start()
            try {
                runCurrent()
                r.scanner.onHit(ScanHit(Advert("aa:bb:cc:dd:ee:01", "DXCMPREV", bonded = true), null))
                runCurrent()
                r.refuses = true
                r.manager.lookForAnother() // saving the skipped device fails before the new scan
                runCurrent()
                assertEquals(1, r.scanner.scans)
                val links = r.connector.opened.size
                r.refuses = false
                advanceTimeBy(SourceManager.RECOVERY_MS + 1)
                assertTrue("read again", r.connector.opened.size > links || r.scanner.scans > 1)
            } finally {
                // its watchdog never ends: without this a failing test would hang
                r.manager.stop()
                runCurrent()
            }
        }
}
